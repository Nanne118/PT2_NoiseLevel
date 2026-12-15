// Noise (noise_pt2): decibel meter for the Pebble Time 2 (emery).
// Design: design/04-watch-app-design.md. Protocol: docs/protocol.md.
#include <pebble.h>

#include "action_menu.h"
#include "alert.h"
#include "diag.h"
#include "history.h"
#include "history_window.h"
#include "level_calc.h"
#include "meter_ui.h"
#include "mic_ctl.h"
#include "press_filter.h"
#include "settings.h"
#include "uplink.h"

#define LOUD_HYSTERESIS_X10 10 // back to OK only 1 dB below the threshold
#define LIGHT_MS 10000         // UP: backlight on for this long

static Window *s_main_window;
static LevelCalc s_lc;
static History s_hist;
static bool s_loud;
static AppTimer *s_light_timer;

static int16_t prv_clamp16(int32_t v) {
  return (int16_t)(v < -32767 ? -32767 : (v > 32767 ? 32767 : v));
}

static void prv_refresh_ui(void) {
  const Settings *s = settings_get();
  const MicState state = mic_ctl_state();
  const bool running = state == MicStateRunning;

  MeterModel m = {
    .state = state,
    .error = mic_ctl_error(),
    .error_code = mic_ctl_error_code(),
    .has_level = running && s_lc.smooth_valid,
    .level_x10 = s_lc.smooth_dbfs_x10 + s->cal_offset_x10,
    .has_peak = s_lc.peak_valid,
    .peak_x10 = s_lc.peak_dbfs_x10 + s->cal_offset_x10,
    .threshold_x10 = s->threshold_x10,
    .calibrated = s->calibrated,
    .alert_active = alert_is_active(s),
  };
  if (m.has_level) {
    if (!s_loud && m.level_x10 >= s->threshold_x10) {
      s_loud = true;
    } else if (s_loud && m.level_x10 < s->threshold_x10 - LOUD_HYSTERESIS_X10) {
      s_loud = false;
    }
  } else {
    s_loud = false;
  }
  m.loud = s_loud;
  meter_ui_update(&m);
}

static void prv_on_second(const LcResult *r) {
  const Settings *s = settings_get();
  const int16_t db_x10 = prv_clamp16(r->sec_dbfs_x10 + s->cal_offset_x10);
  const int16_t peak_x10 = prv_clamp16(s_lc.peak_dbfs_x10 + s->cal_offset_x10);
  APP_LOG(APP_LOG_LEVEL_DEBUG, "sec %lu leq %d peak %d", (unsigned long)r->sec_ts, db_x10,
          peak_x10);
  uplink_second(r->sec_ts, db_x10, peak_x10);
  hist_add(&s_hist, r->sec_ts, r->sec_dbfs_x10, r->sec_power_q8);
  alert_on_second(&s_hist, s);
  history_window_refresh();
}

// --- mic callbacks ---------------------------------------------------------------------------

static void prv_on_frame(const int16_t *samples, size_t count) {
  LcResult r;
  const uint32_t now = (uint32_t)time(NULL);
  diag_measure(samples, count, now);
  if (!press_filter_process(&s_lc, samples, count, now, &r)) {
    return;
  }
  if (r.second_ready) {
    prv_on_second(&r);
  }
  if (r.display_tick || r.second_ready) {
    prv_refresh_ui();
  }
}

static void prv_on_stopping(void) {
  LcResult r;
  while (press_filter_drain(&s_lc, &r)) {
    if (r.second_ready) {
      prv_on_second(&r);
    }
  }
  press_filter_init();
  diag_stopped();
  lc_flush(&s_lc, &r);
  if (r.second_ready) {
    prv_on_second(&r);
  }
}

static void prv_on_mic_state(void) {
  prv_refresh_ui();
}

// --- settings / actions ----------------------------------------------------------------------

static void prv_on_settings_changed(void) {
  uplink_kick();
  prv_refresh_ui();
}

static void prv_reset_peak(void) {
  lc_reset_peak(&s_lc);
  prv_refresh_ui();
}

// --- buttons ---------------------------------------------------------------------------------

static void prv_light_off(void *context) {
  s_light_timer = NULL;
  light_enable(false); // back to the system's automatic control
}

static void prv_up_click(ClickRecognizerRef recognizer, void *context) {
  light_enable(true);
  if (!s_light_timer || !app_timer_reschedule(s_light_timer, LIGHT_MS)) {
    s_light_timer = app_timer_register(LIGHT_MS, prv_light_off, NULL);
  }
}

static void prv_down_click(ClickRecognizerRef recognizer, void *context) {
  history_window_push(&s_hist);
}

static void prv_select_click(ClickRecognizerRef recognizer, void *context) {
  if (mic_ctl_state() == MicStateError) {
    mic_ctl_retry();
    return;
  }
  noise_action_menu_open((NoiseActionMenuCallbacks){.reset_peak = prv_reset_peak});
}

static void prv_select_long_click(ClickRecognizerRef recognizer, void *context) {
  prv_reset_peak();
  vibes_short_pulse();
}

static void prv_click_config(void *context) {
  window_single_click_subscribe(BUTTON_ID_UP, prv_up_click);
  window_single_click_subscribe(BUTTON_ID_DOWN, prv_down_click);
  window_single_click_subscribe(BUTTON_ID_SELECT, prv_select_click);
  window_long_click_subscribe(BUTTON_ID_SELECT, 700, prv_select_long_click, NULL);
  press_filter_subscribe();
}

// --- clock -----------------------------------------------------------------------------------

static void prv_tick(struct tm *tick_time, TimeUnits units_changed) {
  meter_ui_mark_dirty();
}

// --- lifecycle -------------------------------------------------------------------------------

static void prv_main_load(Window *window) {
  window_set_background_color(window, GColorBlack);
  meter_ui_create(window);
}

static void prv_main_appear(Window *window) {
  press_filter_window_changed(); // back from a sub-window or the action menu
}

static void prv_main_unload(Window *window) {
  meter_ui_destroy();
}

static void prv_init(void) {
  lc_init(&s_lc);
  hist_init(&s_hist);
  alert_init();
  settings_load(prv_on_settings_changed);
  press_filter_init();
  diag_init();

  s_main_window = window_create();
  window_set_click_config_provider(s_main_window, prv_click_config);
  window_set_window_handlers(s_main_window, (WindowHandlers){
    .load = prv_main_load,
    .appear = prv_main_appear,
    .unload = prv_main_unload,
  });
  window_stack_push(s_main_window, true);

  uplink_init();
  tick_timer_service_subscribe(MINUTE_UNIT, prv_tick);
  mic_ctl_init((MicCtlCallbacks){
    .on_frame = prv_on_frame,
    .on_stopping = prv_on_stopping,
    .on_state = prv_on_mic_state,
  });
  prv_refresh_ui();
}

static void prv_deinit(void) {
  mic_ctl_deinit();       // closes the last (partial) second through prv_on_stopping
  diag_deinit();
  if (s_light_timer) {
    app_timer_cancel(s_light_timer);
    prv_light_off(NULL);
  }
  tick_timer_service_unsubscribe();
  uplink_deinit();        // finishes the DataLogging session
  window_destroy(s_main_window);
}

int main(void) {
  prv_init();
  app_event_loop();
  prv_deinit();
}
