#include "level_calc.h"

#include <string.h>

// log2(1 + i/64) in Q16, i = 0..64 (linear interpolation in between: error < 0.002 dB)
static const uint32_t LOG2_TABLE_Q16[65] = {
  0, 1466, 2909, 4331, 5732, 7112, 8473, 9814,
  11136, 12440, 13727, 14996, 16248, 17484, 18704, 19909,
  21098, 22272, 23433, 24579, 25711, 26830, 27936, 29029,
  30109, 31178, 32234, 33279, 34312, 35334, 36346, 37346,
  38336, 39316, 40286, 41246, 42196, 43137, 44068, 44990,
  45904, 46809, 47705, 48593, 49472, 50344, 51207, 52063,
  52911, 53751, 54584, 55410, 56229, 57040, 57845, 58643,
  59434, 60219, 60997, 61769, 62534, 63294, 64047, 64794,
  65536,
};

// 2nd-order Butterworth high-pass, 150 Hz at 16 kHz (RBJ biquad), coefficients Q28.
// Removes handling/rubbing rumble and DC. Deliberately gentler than A-weighting at every
// frequency (50 Hz: -19 dB vs A -30 dB; 100 Hz: -8 vs -19; >= 500 Hz: ~0), so levels err high.
#define HP_SHIFT 28
#define HP_YFRAC 8
static const int64_t HP_B0 = 257484135;
static const int64_t HP_B1 = -514968270;
static const int64_t HP_B2 = 257484135;
static const int64_t HP_A1 = -514521304;
static const int64_t HP_A2 = 246979779;

int32_t lc_div_round(int64_t num, int64_t den) {
  if ((num < 0) != (den < 0)) {
    return (int32_t)((num - den / 2) / den);
  }
  return (int32_t)((num + den / 2) / den);
}

// log2(x) in Q16 for x > 0
static int64_t prv_log2_q16(uint64_t x) {
  const int msb = 63 - __builtin_clzll(x);
  uint32_t frac16;
  if (msb >= 16) {
    frac16 = (uint32_t)((x >> (msb - 16)) & 0xFFFF);
  } else {
    frac16 = (uint32_t)((x << (16 - msb)) & 0xFFFF);
  }
  const uint32_t idx = frac16 >> 10;   // 0..63
  const uint32_t rem = frac16 & 0x3FF; // 10 bits
  const uint32_t a = LOG2_TABLE_Q16[idx];
  const uint32_t b = LOG2_TABLE_Q16[idx + 1];
  const uint32_t f = a + (((b - a) * rem + 512) >> 10);
  return ((int64_t)msb << 16) + f;
}

int32_t lc_power_q8_to_dbfs_x10(uint64_t power_q8) {
  if (power_q8 == 0) {
    return LC_DB_FLOOR_X10;
  }
  const int64_t l = prv_log2_q16(power_q8) - ((int64_t)LC_FULL_SCALE_LOG2_Q8 << 16);
  // dB x 10 = 100 * log10(2) * log2(x) = 30.1030 * log2(x)
  const int32_t db = lc_div_round(l * 301030, (int64_t)65536 * 10000);
  return db < LC_DB_FLOOR_X10 ? LC_DB_FLOOR_X10 : db;
}

static void prv_clear_peak(LevelCalc *lc) {
  for (int i = 0; i < LC_PEAK_SLOTS; i++) {
    lc->peak_slots[i] = LC_PEAK_EMPTY;
  }
}

static void prv_update_peak(LevelCalc *lc) {
  int32_t peak = LC_PEAK_EMPTY;
  for (int i = 0; i < LC_PEAK_SLOTS; i++) {
    if (lc->peak_slots[i] > peak) peak = lc->peak_slots[i];
  }
  lc->peak_valid = peak != LC_PEAK_EMPTY;
  lc->peak_dbfs_x10 = lc->peak_valid ? peak : LC_DB_FLOOR_X10;
}

// Drops the slots that are over a minute old at time `now`.
static void prv_age_peak(LevelCalc *lc, uint32_t now) {
  const uint32_t slot = now / LC_PEAK_SLOT_S;
  if (slot < lc->peak_slot || slot - lc->peak_slot >= LC_PEAK_SLOTS) {
    prv_clear_peak(lc); // all too old, or the clock went backwards
  } else {
    for (uint32_t s = lc->peak_slot + 1; s <= slot; s++) {
      lc->peak_slots[s % LC_PEAK_SLOTS] = LC_PEAK_EMPTY;
    }
  }
  lc->peak_slot = slot;
}

void lc_init(LevelCalc *lc) {
  memset(lc, 0, sizeof(*lc));
  lc->smooth_dbfs_x10 = LC_DB_FLOOR_X10;
  prv_clear_peak(lc);
  prv_update_peak(lc);
}

static void prv_close_second(LevelCalc *lc, LcResult *out) {
  if (lc->sec_n >= LC_MIN_SAMPLES_PER_SECOND) {
    const uint64_t p = (lc->sec_sumsq << 8) / lc->sec_n;
    out->second_ready = true;
    out->sec_ts = lc->cur_sec;
    out->sec_power_q8 = p;
    out->sec_dbfs_x10 = lc_power_q8_to_dbfs_x10(p);
  }
  lc->sec_sumsq = 0;
  lc->sec_n = 0;
}

void lc_process(LevelCalc *lc, const int16_t *samples, size_t count, uint32_t now, LcResult *out) {
  memset(out, 0, sizeof(*out));
  if (count == 0 || samples == NULL) {
    return;
  }

  if (!lc->hp_valid) { // start from the first sample: no step transient from a DC offset
    lc->hp_x1 = lc->hp_x2 = samples[0];
    lc->hp_y1 = lc->hp_y2 = 0; // Q(HP_YFRAC)
    lc->hp_valid = true;
  }
  // Output state y1/y2 keeps HP_YFRAC extra fractional bits: rounding y to whole samples in the
  // feedback path would be amplified ~50 dB near DC (poles close to z = 1) and mask the cut.
  uint64_t sumsq = 0;
  int32_t x1 = lc->hp_x1, x2 = lc->hp_x2, y1 = lc->hp_y1, y2 = lc->hp_y2;
  for (size_t i = 0; i < count; i++) {
    const int32_t x = samples[i];
    const int64_t acc = ((HP_B0 * x + HP_B1 * x1 + HP_B2 * x2) << HP_YFRAC)
                        - HP_A1 * y1 - HP_A2 * y2;
    int64_t yq = (acc + ((int64_t)1 << (HP_SHIFT - 1))) >> HP_SHIFT; // Q(HP_YFRAC)
    const int64_t lim = (int64_t)65535 << HP_YFRAC; // cannot trigger for a stable filter
    if (yq > lim) yq = lim;
    if (yq < -lim) yq = -lim;
    x2 = x1; x1 = x;
    y2 = y1; y1 = (int32_t)yq;
    const int64_t y = (yq + (1 << (HP_YFRAC - 1))) >> HP_YFRAC;
    sumsq += (uint64_t)(y * y);
  }
  lc->hp_x1 = x1; lc->hp_x2 = x2; lc->hp_y1 = y1; lc->hp_y2 = y2;
  const uint64_t p = (sumsq << 8) / count;

  lc->frame_q8 = p;

  // Exponential smoothing (0.5 s) on power (not on dB)
  if (lc->ignore) {
    // keep the previous level
  } else if (!lc->smooth_valid) {
    lc->smooth_q8 = p;
    lc->smooth_valid = true;
    lc->smooth_n = 1;
  } else {
    // Warm-up: plain average, so that one loud first frame does not set the level on its own
    int64_t alpha = LC_SMOOTH_ALPHA_Q16;
    if (lc->smooth_n < LC_WARMUP_FRAMES) {
      lc->smooth_n++;
      alpha = 65536 / lc->smooth_n;
    }
    const int64_t d = (int64_t)p - (int64_t)lc->smooth_q8;
    lc->smooth_q8 = (uint64_t)((int64_t)lc->smooth_q8 + (d * alpha) / 65536);
  }
  lc->smooth_dbfs_x10 = lc_power_q8_to_dbfs_x10(lc->smooth_q8);

  prv_age_peak(lc, now);
  int32_t *slot = &lc->peak_slots[lc->peak_slot % LC_PEAK_SLOTS];
  if (lc->smooth_valid && lc->smooth_n >= LC_WARMUP_FRAMES && lc->smooth_dbfs_x10 > *slot) {
    *slot = lc->smooth_dbfs_x10;
  }
  prv_update_peak(lc);

  // 1-second energy average on the wall-clock second grid
  if (!lc->sec_valid) {
    lc->sec_valid = true;
    lc->cur_sec = now;
    lc->sec_sumsq = 0;
    lc->sec_n = 0;
  } else if (now != lc->cur_sec) {
    prv_close_second(lc, out);
    lc->cur_sec = now;
  }
  if (!lc->ignore) {
    lc->sec_sumsq += sumsq;
    lc->sec_n += (uint32_t)count;
  }
  if (lc->sec_n > 4 * LC_SAMPLE_RATE) { // clock stuck: drop rather than overflow
    lc->sec_sumsq = 0;
    lc->sec_n = 0;
  }

  if (++lc->frames_since_display >= LC_DISPLAY_EVERY_N_FRAMES) {
    lc->frames_since_display = 0;
    out->display_tick = true;
  }
}

void lc_flush(LevelCalc *lc, LcResult *out) {
  memset(out, 0, sizeof(*out));
  if (lc->sec_valid) {
    prv_close_second(lc, out);
  }
  lc->sec_valid = false;
  lc->smooth_valid = false;
  lc->hp_valid = false;
  lc->frames_since_display = 0;
}

void lc_reset_peak(LevelCalc *lc) {
  prv_clear_peak(lc);
  if (lc->smooth_valid) {
    lc->peak_slots[lc->peak_slot % LC_PEAK_SLOTS] = lc->smooth_dbfs_x10;
  }
  prv_update_peak(lc);
}
