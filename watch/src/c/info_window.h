#pragma once
// Action menu > Info: scrollable info about levels, OK/Loud, safe exposure times, accuracy and privacy.
#include <pebble.h>

// Returns the window without pushing it; it destroys itself when closed.
Window *info_window_create(void);
