#pragma once
// Vibration alert: fires once when the 3-minute rolling level reaches the threshold,
// re-arms when it drops 3 dB below (logic in history.c, tested on the host).
#include <pebble.h>

#include "history.h"
#include "settings.h"

void alert_init(void);
// Evaluate after each new second; vibrates when the alert fires. Returns true if it fired.
bool alert_on_second(const History *h, const Settings *s);
// True from firing until re-armed (and only while the alert is enabled).
bool alert_is_active(const Settings *s);
