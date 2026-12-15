#pragma once
// Keeps button-press noise and the mic's start-up transient out of the measured level.
// Presses are loud in the mic (85-109 dB uncalibrated on a real watch), so frames around a press
// or release are ignored. Adds 100 ms of latency. Pebble side of press_gate.
#include <pebble.h>

#include "level_calc.h"

void press_filter_init(void);

// Run a mic frame through the filter into `lc`. Returns false if no frame was due yet.
bool press_filter_process(LevelCalc *lc, const int16_t *samples, size_t count, uint32_t now,
                          LcResult *out);

// Capture stopped: push the delayed frames through. Call until it returns false, then call
// press_filter_init() so that the next start is filtered again.
bool press_filter_drain(LevelCalc *lc, LcResult *out);

// Call inside every ClickConfigProvider. Back cannot be hooked; see press_filter_window_changed.
void press_filter_subscribe(void);

// The main window was uncovered: the closest signal there is to a Back press.
void press_filter_window_changed(void);
