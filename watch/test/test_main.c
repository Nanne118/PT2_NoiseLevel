// Host unit tests for the pure-C parts of the watch app (level_calc, history).
// Build and run: make -C watch/test   (gcc, no Pebble SDK needed)
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "../src/c/history.h"
#include "../src/c/level_calc.h"
#include "../src/c/press_gate.h"

static int s_failures = 0;
static int s_checks = 0;

#define CHECK(cond, ...)                                    \
  do {                                                      \
    s_checks++;                                             \
    if (!(cond)) {                                          \
      s_failures++;                                         \
      printf("FAIL %s:%d: ", __FILE__, __LINE__);           \
      printf(__VA_ARGS__);                                  \
      printf("\n");                                         \
    }                                                       \
  } while (0)

#define FRAME 320

static void make_sine(int16_t *buf, int n, double amplitude, double freq, int *phase) {
  for (int i = 0; i < n; i++) {
    double v = amplitude * sin(2.0 * M_PI * freq * (*phase + i) / LC_SAMPLE_RATE);
    buf[i] = (int16_t)lrint(v);
  }
  *phase += n;
}

// Feed `seconds` seconds of a sine (amplitude 0 = silence) starting at unix time t0.
static void feed(LevelCalc *lc, double amplitude, uint32_t t0, double seconds, int *phase,
                 LcResult *last_second, int *seconds_emitted) {
  int16_t buf[FRAME];
  int frames = (int)(seconds * LC_SAMPLE_RATE / FRAME);
  for (int f = 0; f < frames; f++) {
    uint32_t now = t0 + (uint32_t)((f * FRAME) / LC_SAMPLE_RATE);
    make_sine(buf, FRAME, amplitude, 1000.0, phase);
    LcResult r;
    lc_process(lc, buf, FRAME, now, &r);
    if (r.second_ready) {
      if (last_second) *last_second = r;
      if (seconds_emitted) (*seconds_emitted)++;
    }
  }
}

static double amp_for_dbfs(double dbfs) {
  // sine RMS = A / sqrt(2); dBFS = 20 log10(RMS / 32768)
  return 32768.0 * sqrt(2.0) * pow(10.0, dbfs / 20.0);
}

static void test_log_accuracy(void) {
  double max_err = 0;
  for (double e = 0; e < 52; e += 0.37) {
    uint64_t x = (uint64_t)pow(2.0, e);
    if (x == 0) continue;
    double ref = 10.0 * log10((double)x / pow(2.0, LC_FULL_SCALE_LOG2_Q8)) * 10.0;
    if (ref < LC_DB_FLOOR_X10) continue;
    double got = lc_power_q8_to_dbfs_x10(x);
    double err = fabs(got - ref);
    if (err > max_err) max_err = err;
  }
  CHECK(max_err <= 0.6, "integer log max error %.3f (x10 units) should be < 0.06 dB", max_err);
  CHECK(lc_power_q8_to_dbfs_x10(0) == LC_DB_FLOOR_X10, "zero power -> floor");
  CHECK(lc_power_q8_to_dbfs_x10(1ULL << 38) == 0, "full scale -> 0 dBFS, got %d",
        lc_power_q8_to_dbfs_x10(1ULL << 38));
}

static void test_silence(void) {
  LevelCalc lc;
  lc_init(&lc);
  int phase = 0, n = 0;
  LcResult last;
  feed(&lc, 0, 1000, 2.5, &phase, &last, &n);
  CHECK(n >= 1, "silence: seconds emitted %d", n);
  CHECK(last.sec_dbfs_x10 == LC_DB_FLOOR_X10, "silence -> -100 dBFS, got %d", last.sec_dbfs_x10);
  CHECK(lc.smooth_dbfs_x10 == LC_DB_FLOOR_X10, "silence smooth -> floor, got %d", lc.smooth_dbfs_x10);
}

static void test_sine_levels(void) {
  const double levels[] = {-3.0103, -20.0, -40.0, -60.0};
  for (unsigned i = 0; i < sizeof(levels) / sizeof(levels[0]); i++) {
    LevelCalc lc;
    lc_init(&lc);
    int phase = 0, n = 0;
    LcResult last;
    double amp = levels[i] < -3.0 ? amp_for_dbfs(levels[i]) : 32767.0;
    feed(&lc, amp, 2000, 3.0, &phase, &last, &n);
    double expect = levels[i] * 10.0;
    CHECK(abs(last.sec_dbfs_x10 - (int)lrint(expect)) <= 1, "sine %.1f dBFS: Leq got %d",
          levels[i], last.sec_dbfs_x10);
    CHECK(abs(lc.smooth_dbfs_x10 - (int)lrint(expect)) <= 2, "sine %.1f dBFS: smooth got %d",
          levels[i], lc.smooth_dbfs_x10);
  }
}

static void test_energy_average(void) {
  // Half a second at -20 dBFS, half silent, within one wall-clock second -> -23.0 dBFS
  LevelCalc lc;
  lc_init(&lc);
  int16_t loud[FRAME], quiet[FRAME];
  memset(quiet, 0, sizeof(quiet));
  int phase = 0;
  LcResult r, got = {0};
  for (int f = 0; f < 50; f++) { // second 5000
    make_sine(loud, FRAME, amp_for_dbfs(-20.0), 1000.0, &phase);
    lc_process(&lc, f < 25 ? loud : quiet, FRAME, 5000, &r);
  }
  lc_process(&lc, quiet, FRAME, 5001, &got); // closes second 5000
  CHECK(got.second_ready, "energy avg: second emitted");
  CHECK(got.sec_ts == 5000, "energy avg: ts %u", got.sec_ts);
  CHECK(abs(got.sec_dbfs_x10 - (-230)) <= 1, "energy avg -> -23.0 dBFS (not -60), got %d",
        got.sec_dbfs_x10);
}

static void test_smooth_step(void) {
  // Step from silence to -20 dBFS: smoothed power should reach ~63 % after ~0.5 s (24-26 frames)
  LevelCalc lc;
  lc_init(&lc);
  int16_t quiet[FRAME], loud[FRAME];
  memset(quiet, 0, sizeof(quiet));
  int phase = 0;
  LcResult r;
  for (int f = 0; f < 50; f++) lc_process(&lc, quiet, FRAME, 1, &r);
  uint64_t target = 0;
  int frames_to_63 = -1;
  for (int f = 1; f <= 100; f++) {
    make_sine(loud, FRAME, amp_for_dbfs(-20.0), 1000.0, &phase);
    lc_process(&lc, loud, FRAME, 1, &r);
    if (f == 1) {
      // steady-state power of the step = power of one loud frame
      uint64_t s = 0;
      for (int i = 0; i < FRAME; i++) s += (uint64_t)((int32_t)loud[i] * loud[i]);
      target = (s << 8) / FRAME;
    }
    if (frames_to_63 < 0 && lc.smooth_q8 >= (uint64_t)(0.632 * (double)target)) frames_to_63 = f;
  }
  CHECK(frames_to_63 >= 24 && frames_to_63 <= 26, "63 %% after %d frames (expect 24-26)",
        frames_to_63);
}

static void test_peak(void) {
  LevelCalc lc;
  lc_init(&lc);
  int phase = 0;
  feed(&lc, amp_for_dbfs(-10.0), 100, 1.0, &phase, NULL, NULL);
  // 0.5 s smoothing decays ~8.7 dB/s; 12 s is ample to settle at -40
  feed(&lc, amp_for_dbfs(-40.0), 101, 12.0, &phase, NULL, NULL);
  CHECK(abs(lc.peak_dbfs_x10 - (-100)) <= 2, "peak holds -10 dBFS, got %d", lc.peak_dbfs_x10);
  lc_reset_peak(&lc);
  CHECK(abs(lc.peak_dbfs_x10 - (-400)) <= 2, "peak reset -> current -40, got %d",
        lc.peak_dbfs_x10);
}

static void test_peak_forgets(void) {
  LevelCalc lc;
  lc_init(&lc);
  int phase = 0;
  feed(&lc, amp_for_dbfs(-10.0), 1000, 1.0, &phase, NULL, NULL); // a bump
  feed(&lc, amp_for_dbfs(-40.0), 1001, 48.0, &phase, NULL, NULL);
  CHECK(abs(lc.peak_dbfs_x10 - (-100)) <= 2, "peak kept for 49 s, got %d", lc.peak_dbfs_x10);
  feed(&lc, amp_for_dbfs(-40.0), 1049, 12.0, &phase, NULL, NULL);
  CHECK(abs(lc.peak_dbfs_x10 - (-400)) <= 2, "peak gone after 60 s, got %d", lc.peak_dbfs_x10);

  feed(&lc, amp_for_dbfs(-10.0), 1061, 1.0, &phase, NULL, NULL);
  feed(&lc, amp_for_dbfs(-40.0), 5000, 12.0, &phase, NULL, NULL); // after a long pause
  // the smoothed level still falls from -10 in the first slot, so look one window later
  feed(&lc, amp_for_dbfs(-40.0), 5012, 60.0, &phase, NULL, NULL);
  CHECK(abs(lc.peak_dbfs_x10 - (-400)) <= 2, "peak after a pause, got %d", lc.peak_dbfs_x10);

  LcResult r;
  lc_flush(&lc, &r);
  feed(&lc, amp_for_dbfs(-60.0), 2000, 2.0, &phase, NULL, NULL); // the clock went backwards
  CHECK(abs(lc.peak_dbfs_x10 - (-600)) <= 5, "peak after clock change, got %d", lc.peak_dbfs_x10);
}

static void test_coverage(void) {
  // A second with < 50 % of samples must not be emitted
  LevelCalc lc;
  lc_init(&lc);
  int16_t buf[FRAME];
  int phase = 0;
  LcResult r;
  for (int f = 0; f < 20; f++) { // 0.4 s in second 700
    make_sine(buf, FRAME, 1000, 1000.0, &phase);
    lc_process(&lc, buf, FRAME, 700, &r);
  }
  lc_process(&lc, buf, FRAME, 701, &r);
  CHECK(!r.second_ready, "partial second (40 %%) not emitted");
  // flush with < 50 %
  lc_flush(&lc, &r);
  CHECK(!r.second_ready, "flush of tiny partial second not emitted");
  // flush with >= 50 %
  for (int f = 0; f < 30; f++) lc_process(&lc, buf, FRAME, 800, &r);
  lc_flush(&lc, &r);
  CHECK(r.second_ready && r.sec_ts == 800, "flush of 60 %% second emitted");
  CHECK(!lc.smooth_valid && !lc.hp_valid, "flush restarts smoothing and filter");
}

// Steady-state level of a sine at `freq` through the filter (1-s Leq of the 3rd second)
static int32_t sine_leq_at(double freq, double dbfs) {
  LevelCalc lc;
  lc_init(&lc);
  int16_t buf[FRAME];
  int phase = 0;
  LcResult r, last = {0};
  for (int s = 0; s < 4; s++) {
    for (int f = 0; f < 50; f++) {
      make_sine(buf, FRAME, amp_for_dbfs(dbfs), freq, &phase);
      lc_process(&lc, buf, FRAME, 300 + s, &r);
      if (r.second_ready) last = r;
    }
  }
  return last.sec_dbfs_x10;
}

static void test_highpass(void) {
  // Expected attenuation of the 150 Hz 2nd-order Butterworth high-pass
  const int32_t l1k = sine_leq_at(1000.0, -20.0);
  const int32_t l100 = sine_leq_at(100.0, -20.0);
  const int32_t l50 = sine_leq_at(50.0, -20.0);
  const int32_t l20 = sine_leq_at(20.0, -20.0);
  CHECK(abs(l1k - (-200)) <= 2, "HP: 1 kHz passes (-20.0), got %d", l1k);
  CHECK(abs(l100 - (-278)) <= 5, "HP: 100 Hz -7.8 dB (-27.8), got %d", l100);
  CHECK(abs(l50 - (-391)) <= 5, "HP: 50 Hz -19.1 dB (-39.1), got %d", l50);
  CHECK(l20 < -500, "HP: 20 Hz rumble strongly cut, got %d", l20);
  // A constant DC offset (no sound) must read as silence
  LevelCalc lc;
  lc_init(&lc);
  int16_t dc[FRAME];
  for (int i = 0; i < FRAME; i++) dc[i] = 3000;
  LcResult r;
  for (int f = 0; f < 60; f++) lc_process(&lc, dc, FRAME, 400 + f / 50, &r);
  CHECK(lc.smooth_dbfs_x10 <= LC_DB_FLOOR_X10 + 50, "HP: DC offset reads as silence, got %d",
        lc.smooth_dbfs_x10);
}

static void test_calibration_offset(void) {
  // The offset is applied by the caller; check the arithmetic used in main.c
  int32_t dbfs = -523;
  CHECK(dbfs + 1200 == 677, "offset applied on output");
  CHECK(lc_div_round(677, 10) == 68 && lc_div_round(-15, 10) == -2 && lc_div_round(-14, 10) == -1,
        "div_round");
}

static uint64_t power_for_dbfs_x10(int32_t dbfs_x10) {
  return (uint64_t)llround(pow(2.0, 38) * pow(10.0, dbfs_x10 / 100.0));
}

static void test_history_ring(void) {
  static History h;
  hist_init(&h);
  for (uint32_t t = 10000; t < 10000 + 700; t++) {
    hist_add(&h, t, -(int32_t)(t % 1000), power_for_dbfs_x10(-(int32_t)(t % 1000)));
  }
  CHECK(hist_get(&h, 0) == -(10699 % 1000), "newest value");
  CHECK(hist_get(&h, HIST_LEN - 1) == -((10699 - (HIST_LEN - 1)) % 1000), "oldest value");
  CHECK(hist_get(&h, HIST_LEN) == HIST_MISSING, "beyond ring");
  // gap of 5 seconds
  hist_add(&h, 10705, -200, power_for_dbfs_x10(-200));
  CHECK(hist_get(&h, 0) == -200, "after gap newest");
  for (uint32_t a = 1; a <= 5; a++) CHECK(hist_get(&h, a) == HIST_MISSING, "gap ago %u", a);
  CHECK(hist_get(&h, 6) == -(10699 % 1000), "before gap");
  // duplicate ignored
  hist_add(&h, 10705, -100, power_for_dbfs_x10(-100));
  CHECK(hist_get(&h, 0) == -200, "duplicate ignored");
  // backwards clears
  hist_add(&h, 50, -300, power_for_dbfs_x10(-300));
  CHECK(hist_get(&h, 0) == -300 && hist_get(&h, 1) == HIST_MISSING, "backwards resets");
}

static void test_history_rolling(void) {
  static History h;
  hist_init(&h);
  // 120 s at -20 dBFS then 60 s at -40 dBFS: energy avg = 10log10((2*0.01 + 1*0.0001)/3)
  uint32_t t = 20000;
  for (int i = 0; i < 120; i++, t++) hist_add(&h, t, -200, power_for_dbfs_x10(-200));
  int32_t roll;
  CHECK(!hist_rolling_dbfs_x10(&h, &roll), "rolling invalid with 120 s");
  for (int i = 0; i < 60; i++, t++) hist_add(&h, t, -400, power_for_dbfs_x10(-400));
  CHECK(hist_rolling_dbfs_x10(&h, &roll), "rolling valid with 180 s");
  double expect = 100.0 * log10((2 * 0.01 + 0.0001) / 3.0);
  CHECK(abs(roll - (int)lrint(expect)) <= 1, "rolling energy avg %d, expect %.1f", roll, expect);
  // After 180 more seconds at -40, the -20 part has left the window
  for (int i = 0; i < 180; i++, t++) hist_add(&h, t, -400, power_for_dbfs_x10(-400));
  hist_rolling_dbfs_x10(&h, &roll);
  CHECK(abs(roll - (-400)) <= 1, "rolling after window slides %d", roll);
  // Gap of 40 s -> only 140 present -> invalid
  t += 40;
  hist_add(&h, t, -400, power_for_dbfs_x10(-400));
  CHECK(!hist_rolling_dbfs_x10(&h, &roll), "rolling invalid with < 150 present after gap");
  // Range stats over last 60 s
  int32_t leq, max;
  CHECK(hist_range_stats(&h, 60, &leq, &max), "range stats present");
  CHECK(abs(leq - (-400)) <= 1 && max == -400, "range stats leq %d max %d", leq, max);
}

static void test_alert(void) {
  AlertState a;
  hist_alert_init(&a);
  CHECK(!hist_alert_eval(&a, true, false, 900, 800), "invalid -> no fire");
  CHECK(!hist_alert_eval(&a, false, true, 900, 800), "disabled -> no fire");
  CHECK(hist_alert_eval(&a, true, true, 800, 800), "fires at threshold");
  CHECK(!hist_alert_eval(&a, true, true, 900, 800), "fires once per episode");
  CHECK(!hist_alert_eval(&a, true, true, 775, 800), "no re-arm at threshold - 2.5 dB");
  CHECK(!hist_alert_eval(&a, true, true, 810, 800), "still not re-armed");
  CHECK(!hist_alert_eval(&a, true, true, 769, 800), "re-arm below threshold - 3 dB");
  CHECK(hist_alert_eval(&a, true, true, 805, 800), "fires again after re-arm");
}

static void test_press_gate(void) {
  static PressGate g;
  pg_init(&g);
  int16_t buf[FRAME] = {0};
  // Start-up: frames 1-25 ignored, also with a press at frame 5. Press after frame 50: frames
  // 46-50 (queued) and 51-60 ignored. All in order, none lost.
  int out = 0;
  for (int f = 1; f <= 80; f++) {
    buf[0] = (int16_t)f;
    const PgFrame *p = pg_push(&g, buf, FRAME, (uint32_t)f);
    CHECK((p != NULL) == (f > PG_BEFORE_FRAMES), "gate: delay at frame %d", f);
    if (p) {
      out++;
      CHECK(p->samples[0] == out && p->now == (uint32_t)out, "gate: order at %d", out);
      CHECK(p->ignore == (out <= 25 || (out >= 46 && out <= 60)), "gate: ignore flag of frame %d", out);
    }
    if (f == 5 || f == 50) pg_event(&g);
  }
  while (pg_pop(&g)) out++;
  CHECK(out == 80, "gate: all frames come out, got %d", out);
}

static void test_ignore(void) {
  // A loud burst in ignored frames must not reach the level, the peak or the second. The ignored
  // span outlasts the burst, as with the press gate, so the high-pass tail has died out by then
  LevelCalc lc;
  lc_init(&lc);
  int16_t buf[FRAME];
  int phase = 0;
  LcResult r, got = {0};
  for (int f = 0; f < 101; f++) {
    lc.ignore = f >= 60 && f < 75;
    make_sine(buf, FRAME, amp_for_dbfs(f >= 60 && f < 70 ? -5.0 : -50.0), 1000.0, &phase);
    lc_process(&lc, buf, FRAME, 900 + f / 50, &r);
    if (r.second_ready) got = r;
  }
  CHECK(got.sec_ts == 901 && abs(got.sec_dbfs_x10 - (-500)) <= 5, "ignore: Leq got %d",
        got.sec_dbfs_x10);
  CHECK(abs(lc.peak_dbfs_x10 - (-500)) <= 5, "ignore: peak got %d", lc.peak_dbfs_x10);
}

static void test_warmup(void) {
  // One loud 20 ms frame right after start: averaged over 0.5 s (-14 dB), not taken in full
  LevelCalc lc;
  lc_init(&lc);
  int16_t buf[FRAME];
  int phase = 0;
  LcResult r;
  for (int f = 0; f < 60; f++) {
    make_sine(buf, FRAME, amp_for_dbfs(f == 0 ? -20.0 : -80.0), 1000.0, &phase);
    lc_process(&lc, buf, FRAME, 1, &r);
    if (f < LC_WARMUP_FRAMES - 1) CHECK(!lc.peak_valid, "warm-up: no peak at frame %d", f);
  }
  CHECK(abs(lc.peak_dbfs_x10 - (-340)) <= 3, "warm-up: peak -34.0, got %d", lc.peak_dbfs_x10);
}

int main(void) {
  test_log_accuracy();
  test_silence();
  test_sine_levels();
  test_energy_average();
  test_smooth_step();
  test_highpass();
  test_peak();
  test_peak_forgets();
  test_coverage();
  test_calibration_offset();
  test_history_ring();
  test_history_rolling();
  test_alert();
  test_press_gate();
  test_ignore();
  test_warmup();
  printf("%d checks, %d failures\n", s_checks, s_failures);
  return s_failures == 0 ? 0 : 1;
}
