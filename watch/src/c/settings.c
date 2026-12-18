#include "settings.h"

// persist keys (docs/protocol.md §4)
#define PKEY_THRESHOLD 1
#define PKEY_CAL_OFFSET 2
#define PKEY_SCHEMA 3
#define PKEY_ALERT 4
#define PKEY_DIRTY 5
#define SCHEMA_VERSION 1

static Settings s_settings;
static SettingsChangedHandler s_on_changed;

static void prv_changed(void) {
  if (s_on_changed) {
    s_on_changed();
  }
}

void settings_load(SettingsChangedHandler on_changed) {
  s_on_changed = on_changed;
  s_settings.threshold_x10 = SETTINGS_THRESHOLD_DEFAULT_X10;
  s_settings.cal_offset_x10 = SETTINGS_CAL_OFFSET_DEFAULT_X10;
  s_settings.calibrated = false;
  s_settings.alert_enabled = true;
  s_settings.dirty = 0;

  if (persist_exists(PKEY_THRESHOLD)) {
    const int32_t v = persist_read_int(PKEY_THRESHOLD);
    if (v >= SETTINGS_THRESHOLD_MIN_X10 && v <= SETTINGS_THRESHOLD_MAX_X10) {
      s_settings.threshold_x10 = v;
    }
  }
  if (persist_exists(PKEY_CAL_OFFSET)) {
    const int32_t v = persist_read_int(PKEY_CAL_OFFSET);
    if (v >= SETTINGS_CAL_OFFSET_MIN_X10 && v <= SETTINGS_CAL_OFFSET_MAX_X10) {
      s_settings.cal_offset_x10 = v;
      s_settings.calibrated = true;
    }
  }
  if (persist_exists(PKEY_ALERT)) {
    s_settings.alert_enabled = persist_read_bool(PKEY_ALERT);
  }
  if (persist_exists(PKEY_DIRTY)) {
    s_settings.dirty = (uint32_t)persist_read_int(PKEY_DIRTY);
  }
  persist_write_int(PKEY_SCHEMA, SCHEMA_VERSION);
}

const Settings *settings_get(void) {
  return &s_settings;
}

static void prv_mark_dirty(uint32_t bits) {
  s_settings.dirty |= bits;
  persist_write_int(PKEY_DIRTY, (int32_t)s_settings.dirty);
}

void settings_clear_dirty(uint32_t bits) {
  if (s_settings.dirty & bits) {
    s_settings.dirty &= ~bits;
    persist_write_int(PKEY_DIRTY, (int32_t)s_settings.dirty);
  }
}

bool settings_set_threshold(int32_t threshold_x10, SettingsOrigin origin) {
  if (threshold_x10 < SETTINGS_THRESHOLD_MIN_X10 || threshold_x10 > SETTINGS_THRESHOLD_MAX_X10) {
    return false;
  }
  s_settings.threshold_x10 = threshold_x10;
  persist_write_int(PKEY_THRESHOLD, threshold_x10);
  if (origin == SettingsOriginWatch) {
    prv_mark_dirty(SETTINGS_DIRTY_THRESHOLD);
  } else {
    settings_clear_dirty(SETTINGS_DIRTY_THRESHOLD); // the phone's value wins (last write)
  }
  prv_changed();
  return true;
}

bool settings_set_cal_offset(int32_t cal_offset_x10) {
  if (cal_offset_x10 < SETTINGS_CAL_OFFSET_MIN_X10 || cal_offset_x10 > SETTINGS_CAL_OFFSET_MAX_X10) {
    return false;
  }
  s_settings.cal_offset_x10 = cal_offset_x10;
  s_settings.calibrated = true;
  persist_write_int(PKEY_CAL_OFFSET, cal_offset_x10);
  prv_changed();
  return true;
}

void settings_clear_cal_offset(void) {
  s_settings.cal_offset_x10 = SETTINGS_CAL_OFFSET_DEFAULT_X10;
  s_settings.calibrated = false;
  persist_delete(PKEY_CAL_OFFSET); // its absence means "uncalibrated" (docs/protocol.md)
  prv_changed();
}

void settings_set_alert(bool enabled, SettingsOrigin origin) {
  s_settings.alert_enabled = enabled;
  persist_write_bool(PKEY_ALERT, enabled);
  if (origin == SettingsOriginWatch) {
    prv_mark_dirty(SETTINGS_DIRTY_ALERT);
  } else {
    settings_clear_dirty(SETTINGS_DIRTY_ALERT);
  }
  prv_changed();
}
