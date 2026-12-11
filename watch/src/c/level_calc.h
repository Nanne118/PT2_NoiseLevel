#pragma once
// Level calculation: frame power, integer dB, Fast smoothing, peak hold, 1-second Leq.
// PURE C: no pebble.h, so it can be unit-tested on the host (watch/test/).
// All levels are dBFS x 10 (e.g. -235 = -23.5 dBFS). Calibration is applied by the caller.
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define LC_SAMPLE_RATE 16000
#define LC_DB_FLOOR_X10 (-1000)        // -100.0 dBFS: silence floor
#define LC_FAST_ALPHA_Q16 9690         // 1 - exp(-20 ms / 125 ms): "Fast" time weighting per frame
#define LC_DISPLAY_EVERY_N_FRAMES 6    // 6 x 20 ms = 120 ms -> ~8.3 display updates per second
#define LC_MIN_SAMPLES_PER_SECOND 8000 // a second is logged only with >= 50 % coverage
#define LC_FULL_SCALE_LOG2_Q8 38       // log2(32768^2 * 256): full-scale power in Q8 units

typedef struct {
  // Fast-weighted power (Q8, sample^2 units) and its level
  uint64_t fast_q8;
  bool fast_valid;
  int32_t fast_dbfs_x10;
  // Peak hold: max of the Fast level since the last reset
  int32_t peak_dbfs_x10;
  bool peak_valid;
  uint32_t frames_since_display;
  // Wall-clock-second energy accumulator
  uint32_t cur_sec;
  bool sec_valid;
  uint64_t sec_sumsq;
  uint32_t sec_n;
} LevelCalc;

typedef struct {
  bool display_tick;      // time to refresh the display (~8 Hz)
  bool second_ready;      // a 1-second Leq was completed
  uint32_t sec_ts;        // unix seconds, start of that second
  int32_t sec_dbfs_x10;   // its Leq
  uint64_t sec_power_q8;  // its mean power (Q8), for energy averaging downstream
} LcResult;

void lc_init(LevelCalc *lc);

// Process one mic frame. `now` = current unix time in seconds.
void lc_process(LevelCalc *lc, const int16_t *samples, size_t count, uint32_t now, LcResult *out);

// Close the current (partial) second when capture stops. Also restarts Fast smoothing.
void lc_flush(LevelCalc *lc, LcResult *out);

// Set the peak back to the current Fast level.
void lc_reset_peak(LevelCalc *lc);

// 10*log10(power / full scale) x 10, for a mean power in Q8 sample^2 units. Floors at -100 dBFS.
int32_t lc_power_q8_to_dbfs_x10(uint64_t power_q8);

// Round-to-nearest integer division (symmetric for negative values).
int32_t lc_div_round(int64_t num, int64_t den);
