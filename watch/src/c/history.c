#include "history.h"

#include <string.h>

#include "level_calc.h"

static inline uint32_t prv_slot(uint32_t ts) {
  return ts % HIST_LEN;
}

void hist_init(History *h) {
  memset(h, 0, sizeof(*h));
  for (int i = 0; i < HIST_LEN; i++) {
    h->dbfs_x10[i] = HIST_MISSING;
  }
}

static void prv_set_slot(History *h, uint32_t ts, int16_t dbfs_x10, uint64_t power_q8) {
  // The second leaving the rolling window
  if (ts >= HIST_ROLL_LEN) {
    const uint32_t leave = prv_slot(ts - HIST_ROLL_LEN);
    if (h->dbfs_x10[leave] != HIST_MISSING) {
      h->roll_sum -= h->power_q8[leave];
      h->roll_count--;
    }
  }
  const uint32_t s = prv_slot(ts);
  h->dbfs_x10[s] = dbfs_x10;
  h->power_q8[s] = power_q8;
  if (dbfs_x10 != HIST_MISSING) {
    h->roll_sum += power_q8;
    h->roll_count++;
  }
}

void hist_add(History *h, uint32_t ts, int32_t dbfs_x10, uint64_t power_q8) {
  if (h->has_data) {
    if (ts == h->last_ts) {
      return; // duplicate
    }
    if (ts < h->last_ts || ts - h->last_ts > HIST_LEN) {
      hist_init(h); // clock went backwards, or the gap is longer than the whole history
    } else {
      for (uint32_t t = h->last_ts + 1; t < ts; t++) {
        prv_set_slot(h, t, HIST_MISSING, 0);
      }
    }
  }
  if (dbfs_x10 < -32767) {
    dbfs_x10 = -32767;
  }
  if (dbfs_x10 > 32767) {
    dbfs_x10 = 32767;
  }
  prv_set_slot(h, ts, (int16_t)dbfs_x10, power_q8);
  h->last_ts = ts;
  h->has_data = true;
}

int16_t hist_get(const History *h, uint32_t ago) {
  if (!h->has_data || ago >= HIST_LEN || ago > h->last_ts) {
    return HIST_MISSING;
  }
  return h->dbfs_x10[prv_slot(h->last_ts - ago)];
}

bool hist_rolling_dbfs_x10(const History *h, int32_t *out_dbfs_x10) {
  if (h->roll_count < HIST_ROLL_MIN_PRESENT) {
    return false;
  }
  *out_dbfs_x10 = lc_power_q8_to_dbfs_x10(h->roll_sum / h->roll_count);
  return true;
}

bool hist_range_stats(const History *h, uint32_t seconds, int32_t *out_leq_dbfs_x10,
                      int32_t *out_max_dbfs_x10) {
  uint64_t sum = 0;
  uint32_t n = 0;
  int32_t max = LC_DB_FLOOR_X10;
  if (seconds > HIST_LEN) {
    seconds = HIST_LEN;
  }
  for (uint32_t ago = 0; ago < seconds; ago++) {
    if (ago > h->last_ts || !h->has_data) {
      break;
    }
    const uint32_t s = prv_slot(h->last_ts - ago);
    if (h->dbfs_x10[s] == HIST_MISSING) {
      continue;
    }
    sum += h->power_q8[s];
    n++;
    if (h->dbfs_x10[s] > max) {
      max = h->dbfs_x10[s];
    }
  }
  if (n == 0) {
    return false;
  }
  *out_leq_dbfs_x10 = lc_power_q8_to_dbfs_x10(sum / n);
  *out_max_dbfs_x10 = max;
  return true;
}

void hist_alert_init(AlertState *a) {
  a->armed = true;
}

bool hist_alert_eval(AlertState *a, bool enabled, bool valid, int32_t level_x10,
                     int32_t threshold_x10) {
  if (!valid) {
    return false;
  }
  if (a->armed) {
    if (enabled && level_x10 >= threshold_x10) {
      a->armed = false;
      return true;
    }
  } else if (level_x10 < threshold_x10 - ALERT_REARM_X10) {
    a->armed = true;
  }
  return false;
}
