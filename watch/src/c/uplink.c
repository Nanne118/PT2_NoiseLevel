#include "uplink.h"

#include "settings.h"

#define INBOX_SIZE 64
#define OUTBOX_SIZE 64

typedef struct __attribute__((packed)) {
  uint32_t timestamp; // unix seconds UTC, start of the second
  int16_t db_x10;     // 1 s Leq, calibrated, dB x 10
} DbLogItem;

_Static_assert(sizeof(DbLogItem) == 6, "DataLogging item must be 6 bytes (docs/protocol.md)");

static DataLoggingSessionRef s_log;
static bool s_in_flight;
static uint32_t s_in_flight_settings; // SETTINGS_DIRTY_* bits in the message in flight
// The phone should hear which calibration offset is in use. Not a persisted "dirty" bit: it is
// reported at every start anyway.
static bool s_report_cal;
static bool s_in_flight_cal;
static uint32_t s_log_errors;

static int32_t prv_tuple_int(const Tuple *t) {
  if (t->type == TUPLE_INT) {
    switch (t->length) {
      case 1: return t->value->int8;
      case 2: return t->value->int16;
      default: return t->value->int32;
    }
  }
  if (t->type == TUPLE_UINT) {
    switch (t->length) {
      case 1: return t->value->uint8;
      case 2: return t->value->uint16;
      default: return (int32_t)t->value->uint32;
    }
  }
  return INT32_MIN;
}

static void prv_inbox_received(DictionaryIterator *iter, void *context) {
  Tuple *t = dict_find(iter, MESSAGE_KEY_THRESHOLD_X10);
  if (t) {
    settings_set_threshold(prv_tuple_int(t), SettingsOriginPhone);
  }
  t = dict_find(iter, MESSAGE_KEY_CAL_OFFSET_X10);
  if (t) {
    s_report_cal = true; // first, so the change below already sends the report
    settings_set_cal_offset(prv_tuple_int(t));
  }
  t = dict_find(iter, MESSAGE_KEY_CALIBRATED);
  if (t) {
    s_report_cal = true; // 1 only asks for the report
    if (prv_tuple_int(t) == 0) {
      settings_clear_cal_offset();
    }
  }
  t = dict_find(iter, MESSAGE_KEY_ALERT_ENABLED);
  if (t) {
    const int32_t v = prv_tuple_int(t);
    if (v == 0 || v == 1) {
      settings_set_alert(v == 1, SettingsOriginPhone);
    }
  }
  uplink_kick(); // also answers when an offset was out of range and nothing changed
}

static void prv_outbox_sent(DictionaryIterator *iter, void *context) {
  s_in_flight = false;
  s_in_flight_cal = false;
  if (s_in_flight_settings) {
    settings_clear_dirty(s_in_flight_settings);
    s_in_flight_settings = 0;
  }
}

static void prv_outbox_failed(DictionaryIterator *iter, AppMessageResult reason, void *context) {
  // Quiet by design: live values are best-effort, dirty settings stay dirty and are retried.
  s_in_flight = false;
  s_report_cal = s_report_cal || s_in_flight_cal;
  s_in_flight_cal = false;
  s_in_flight_settings = 0;
}

static bool prv_can_send(void) {
  return !s_in_flight && connection_service_peek_pebble_app_connection();
}

// Returns true if a settings message was started.
static bool prv_send_settings(void) {
  const Settings *s = settings_get();
  if ((!s->dirty && !s_report_cal) || !prv_can_send()) {
    return false;
  }
  DictionaryIterator *iter;
  if (app_message_outbox_begin(&iter) != APP_MSG_OK) {
    return false;
  }
  uint32_t bits = 0;
  if (s->dirty & SETTINGS_DIRTY_THRESHOLD) {
    dict_write_int16(iter, MESSAGE_KEY_THRESHOLD_X10, (int16_t)s->threshold_x10);
    bits |= SETTINGS_DIRTY_THRESHOLD;
  }
  if (s->dirty & SETTINGS_DIRTY_ALERT) {
    dict_write_uint8(iter, MESSAGE_KEY_ALERT_ENABLED, s->alert_enabled ? 1 : 0);
    bits |= SETTINGS_DIRTY_ALERT;
  }
  const bool cal = s_report_cal;
  if (cal) {
    dict_write_int16(iter, MESSAGE_KEY_CAL_OFFSET_X10, (int16_t)s->cal_offset_x10);
    dict_write_uint8(iter, MESSAGE_KEY_CALIBRATED, s->calibrated ? 1 : 0);
  }
  dict_write_end(iter);
  if (app_message_outbox_send() == APP_MSG_OK) {
    s_in_flight = true;
    s_in_flight_cal = cal;
    s_report_cal = false; // cleared now, not on the ack: a newer offset may arrive in between
    s_in_flight_settings = bits;
    return true;
  }
  return false;
}

static void prv_connection_handler(bool connected) {
  if (connected) {
    uplink_kick();
  }
}

void uplink_init(void) {
  s_log = data_logging_create(UPLINK_DATALOG_TAG, DATA_LOGGING_BYTE_ARRAY, sizeof(DbLogItem), true);

  app_message_register_inbox_received(prv_inbox_received);
  app_message_register_outbox_sent(prv_outbox_sent);
  app_message_register_outbox_failed(prv_outbox_failed);
  app_message_open(INBOX_SIZE, OUTBOX_SIZE);

  connection_service_subscribe((ConnectionHandlers){
    .pebble_app_connection_handler = prv_connection_handler,
  });
  s_report_cal = true;
  uplink_kick();
}

void uplink_deinit(void) {
  connection_service_unsubscribe();
  app_message_deregister_callbacks();
  if (s_log) {
    data_logging_finish(s_log);
    s_log = NULL;
  }
}

void uplink_kick(void) {
  prv_send_settings();
}

void uplink_second(uint32_t ts, int16_t db_x10, int16_t peak_x10) {
  // 1. Durable record
  if (s_log) {
    const DbLogItem item = {.timestamp = ts, .db_x10 = db_x10};
    const DataLoggingResult r = data_logging_log(s_log, &item, 1);
    if (r != DATA_LOGGING_SUCCESS) {
      s_log_errors++;
      APP_LOG(APP_LOG_LEVEL_WARNING, "datalog failed: %d (total %lu)", (int)r,
              (unsigned long)s_log_errors);
    }
  }

  // 2. Live view (best-effort); unsent watch settings take priority
  if (prv_send_settings() || !prv_can_send()) {
    return;
  }
  DictionaryIterator *iter;
  if (app_message_outbox_begin(&iter) != APP_MSG_OK) {
    return;
  }
  dict_write_int16(iter, MESSAGE_KEY_DB_X10, db_x10);
  dict_write_int16(iter, MESSAGE_KEY_PEAK_X10, peak_x10);
  dict_write_uint32(iter, MESSAGE_KEY_TS, ts);
  dict_write_end(iter);
  if (app_message_outbox_send() == APP_MSG_OK) {
    s_in_flight = true;
    s_in_flight_settings = 0;
  }
}

uint32_t uplink_log_errors(void) {
  return s_log_errors;
}
