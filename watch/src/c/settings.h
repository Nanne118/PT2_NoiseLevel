#pragma once
// Threshold, calibration offset and vibration-alert setting, kept with persist_*.
// Threshold and alert can be changed on the watch and the phone (last write wins); a change made
// on the watch is marked "dirty" until the phone has acked it (see docs/protocol.md).
#include <pebble.h>

#define SETTINGS_THRESHOLD_DEFAULT_X10 800
#define SETTINGS_CAL_OFFSET_DEFAULT_X10 1200
#define SETTINGS_THRESHOLD_MIN_X10 300
#define SETTINGS_THRESHOLD_MAX_X10 1300
#define SETTINGS_CAL_OFFSET_MIN_X10 0
#define SETTINGS_CAL_OFFSET_MAX_X10 2000

#define SETTINGS_DIRTY_THRESHOLD (1u << 0)
#define SETTINGS_DIRTY_ALERT (1u << 1)

typedef enum {
  SettingsOriginWatch,
  SettingsOriginPhone,
} SettingsOrigin;

typedef struct {
  int32_t threshold_x10;
  int32_t cal_offset_x10;
  bool calibrated;     // true once an offset has been received from the phone
  bool alert_enabled;
  uint32_t dirty;      // SETTINGS_DIRTY_* bits not yet acked by the phone
} Settings;

typedef void (*SettingsChangedHandler)(void);

void settings_load(SettingsChangedHandler on_changed);
const Settings *settings_get(void);

// Each returns false (and changes nothing) for out-of-range values.
bool settings_set_threshold(int32_t threshold_x10, SettingsOrigin origin);
bool settings_set_cal_offset(int32_t cal_offset_x10);
void settings_clear_cal_offset(void); // back to the default, "uncalibrated"
void settings_set_alert(bool enabled, SettingsOrigin origin);
void settings_clear_dirty(uint32_t bits);
