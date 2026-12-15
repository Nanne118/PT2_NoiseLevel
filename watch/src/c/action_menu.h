#pragma once
// SELECT: action menu with Reset peak, Vibration alert on/off and Limit 80 / 85 / Custom
// and Info.
// New items go here (design/08-roadmap.md).
#include <pebble.h>

typedef struct {
  void (*reset_peak)(void);
} NoiseActionMenuCallbacks;

void noise_action_menu_open(NoiseActionMenuCallbacks callbacks);
