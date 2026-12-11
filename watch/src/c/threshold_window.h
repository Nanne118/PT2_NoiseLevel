#pragma once
// Custom threshold picker: UP/DOWN +-1 dB (30-130), SELECT saves, BACK cancels.
#include <pebble.h>

// Creates the window (not pushed). It destroys itself when unloaded.
Window *threshold_window_create(void);
