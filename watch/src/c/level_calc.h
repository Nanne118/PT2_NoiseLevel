#pragma once
// Level calculation: high-pass filter, frame power, integer dB, 0.5 s smoothing, peak hold,
// 1-second Leq.
// PURE C: no pebble.h, so it can be unit-tested on the host (watch/test/).
// All levels are dBFS x 10 (e.g. -235 = -23.5 dBFS). Calibration is applied by the caller.
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define LC_SAMPLE_RATE 16000
#define LC_DB_FLOOR_X10 (-1000)        // -100.0 dBFS: silence floor
#define LC_SMOOTH_ALPHA_Q16 2570       // 1 - exp(-20 ms / 500 ms): between "Fast" and "Slow"
#define LC_WARMUP_FRAMES 25           // plain average until this many frames; no peak before that
#define LC_PEAK_SLOTS 6                // 6 x 10 s: the peak covers the last 50 to 60 s
#define LC_PEAK_SLOT_S 10
#define LC_PEAK_EMPTY INT32_MIN
#define LC_DISPLAY_EVERY_N_FRAMES 25   // 25 x 20 ms = 500 ms -> 2 display updates per second
#define LC_HP_CUTOFF_HZ 150            // high-pass (see level_calc.c), documentation only
#define LC_MIN_SAMPLES_PER_SECOND 8000 // a second is logged only with >= 50 % coverage
#define LC_FULL_SCALE_LOG2_Q8 38       // log2(32768^2 * 256): full-scale power in Q8 units

typedef struct {
  // High-pass filter state (direct form I)
  bool hp_valid;
  int32_t hp_x1, hp_x2, hp_y1, hp_y2;
  // Smoothed power (Q8, sample^2 units) and its level
  uint64_t smooth_q8;
  bool smooth_valid;
  uint32_t smooth_n; // frames averaged so far, up to LC_WARMUP_FRAMES
  int32_t smooth_dbfs_x10;
  // Peak: max of the smoothed level over the last minute. Kept per 10 s; a slot that gets too old is
  // dropped, so a bump against the watch does not stay the peak for good.
  int32_t peak_slots[LC_PEAK_SLOTS]; // LC_PEAK_EMPTY = nothing measured
  uint32_t peak_slot;                // number of the newest slot: unix time / LC_PEAK_SLOT_S
  int32_t peak_dbfs_x10;
  bool peak_valid;
  uint32_t frames_since_display;
  // Set by the caller before lc_process: keep the filter running, but leave this frame out of the
  // level, the peak and the 1-second Leq.
  bool ignore;
  uint64_t frame_q8; // power of the last frame after the high-pass
  // Wall-clock-second energy accumulator
  uint32_t cur_sec;
  bool sec_valid;
  uint64_t sec_sumsq;
  uint32_t sec_n;
} LevelCalc;

typedef struct {
  bool display_tick;      // time to refresh the display (2 Hz)
  bool second_ready;      // a 1-second Leq was completed
  uint32_t sec_ts;        // unix seconds, start of that second
  int32_t sec_dbfs_x10;   // its Leq
  uint64_t sec_power_q8;  // its mean power (Q8), for energy averaging downstream
} LcResult;

void lc_init(LevelCalc *lc);

// Process one mic frame. `now` = current unix time in seconds.
void lc_process(LevelCalc *lc, const int16_t *samples, size_t count, uint32_t now, LcResult *out);

// Close the current (partial) second when capture stops. Also restarts smoothing and the filter.
void lc_flush(LevelCalc *lc, LcResult *out);

// Set the peak back to the current smoothed level.
void lc_reset_peak(LevelCalc *lc);

// 10*log10(power / full scale) x 10, for a mean power in Q8 sample^2 units. Floors at -100 dBFS.
int32_t lc_power_q8_to_dbfs_x10(uint64_t power_q8);

// Round-to-nearest integer division (symmetric for negative values).
int32_t lc_div_round(int64_t num, int64_t den);
