#pragma once
// History of 1-second levels: a 5-minute ring for the mini graph and a 3-minute rolling
// energy average for the vibration alert. Also the alert fire/re-arm logic.
// PURE C: no pebble.h, so it can be unit-tested on the host (watch/test/).
#include <stdbool.h>
#include <stdint.h>

#define HIST_LEN 300            // seconds kept (5 min); must exceed HIST_ROLL_LEN
#define HIST_ROLL_LEN 180       // rolling window for the alert (3 min)
#define HIST_ROLL_MIN_PRESENT 150
#define HIST_MISSING INT16_MIN  // marks a second without data (mic paused)
#define ALERT_REARM_X10 30      // re-arm once the rolling level is 3 dB below the threshold

typedef struct {
  uint64_t power_q8[HIST_LEN];
  int16_t dbfs_x10[HIST_LEN];
  uint32_t last_ts;
  bool has_data;
  uint64_t roll_sum;
  uint16_t roll_count;
} History;

void hist_init(History *h);

// Add the value for second `ts`. Missing seconds since the previous value are recorded as gaps.
// A duplicate ts is ignored; a ts going backwards (clock change) clears the history.
void hist_add(History *h, uint32_t ts, int32_t dbfs_x10, uint64_t power_q8);

// Value `ago` seconds before the newest one (0 = newest), or HIST_MISSING.
int16_t hist_get(const History *h, uint32_t ago);

// Energy average over the last HIST_ROLL_LEN seconds. False if too few seconds are present.
bool hist_rolling_dbfs_x10(const History *h, int32_t *out_dbfs_x10);

// Energy average and max over the last `seconds` seconds. False if none present.
bool hist_range_stats(const History *h, uint32_t seconds, int32_t *out_leq_dbfs_x10,
                      int32_t *out_max_dbfs_x10);

typedef struct {
  bool armed;
} AlertState;

void hist_alert_init(AlertState *a);

// Evaluate once per second. Returns true when the alert should fire (once per loud episode).
bool hist_alert_eval(AlertState *a, bool enabled, bool valid, int32_t level_x10,
                     int32_t threshold_x10);
