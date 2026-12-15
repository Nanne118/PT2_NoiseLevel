#pragma once
// DOWN: mini history graph of the last 5 min (default) or 1 min; DOWN again toggles the range.
#include <pebble.h>

#include "history.h"

void history_window_push(const History *history);
// Call after each new second; redraws only while the window is shown.
void history_window_refresh(void);
