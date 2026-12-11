#pragma once
// Main meter screen: big number, segmented bar (30-120 dB) with peak marker and threshold tick,
// OK/Loud card, peak readout in the mic accessory strip. Error view replaces the meter.
#include <pebble.h>

#include "mic_ctl.h"

typedef struct {
  MicState state;
  MicError error;
  int error_code;
  bool has_level;
  int32_t level_x10;      // calibrated, Slow-smoothed (1 s)
  bool has_peak;
  int32_t peak_x10;       // calibrated
  int32_t threshold_x10;
  bool loud;              // with hysteresis
  bool calibrated;
  bool alert_active;      // "Loud for 3 min"
} MeterModel;

void meter_ui_create(Window *window);
void meter_ui_destroy(void);
// Stores the model; redraws only if something visible changed.
void meter_ui_update(const MeterModel *model);
// Force a redraw (clock tick, layout change).
void meter_ui_mark_dirty(void);
