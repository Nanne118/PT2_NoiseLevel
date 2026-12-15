#include "diag.h"

#ifdef NOISE_DIAG
#include "level_calc.h"
#include "settings.h"

// Log lines (levels are dB below full scale, so 0 = loudest; motion in milli-g):
//   dsec <unix s> ref <unfiltered Leq x10, calibrated> refmax <max smoothed x10> ign <frames>
//        mot <max> ms <duration of the last 50 frames, 1000 = no frames dropped>
//   ev <frame no> <all>,<150+>,<high>,<sample peak>,<motion>,<flags>  x4
//        flags: 1 press, 2 release, 4 window change, 8 vibration motor
#define RING 64
#define PRE_FRAMES 12           // logged before a trigger
#define POST_FRAMES 30          // logged after a trigger
#define PER_LINE 4
#define TRIGGER_X10 120         // spike: 12 dB above the background

typedef struct {
  uint8_t all, hp, high, peak;
  uint16_t motion;
  uint8_t flags;
} FrameInfo;

static bool s_filter_on = true;
static LevelCalc s_ref;         // same calculation without the button filter
static int32_t s_ref_max;
static uint32_t s_ignored;

static FrameInfo s_ring[RING];
static uint32_t s_frame;        // number of the next frame
static uint32_t s_log_next;
static uint32_t s_log_until;
static uint64_t s_bg_q8;        // slow background power
static int32_t s_lp_q8;         // low-pass state for the high band

static AccelData s_last_accel;
static bool s_accel_valid;
static uint16_t s_motion;
static uint16_t s_sec_motion;
static uint8_t s_flags;

static uint64_t prv_now_ms(void) {
  time_t s;
  uint16_t ms;
  time_ms(&s, &ms);
  return (uint64_t)s * 1000 + ms;
}

static uint8_t prv_below_fs(uint64_t power_q8) {
  return (uint8_t)(-lc_div_round(lc_power_q8_to_dbfs_x10(power_q8), 10));
}

static void prv_accel(AccelData *data, uint32_t n) {
  for (uint32_t i = 0; i < n; i++) {
    if (data[i].did_vibrate) {
      s_flags |= DIAG_VIBE;
    }
    if (s_accel_valid) {
      const int32_t d = abs(data[i].x - s_last_accel.x) + abs(data[i].y - s_last_accel.y) +
                        abs(data[i].z - s_last_accel.z);
      if (d > s_motion) {
        s_motion = d > 65535 ? 65535 : (uint16_t)d;
      }
    }
    s_last_accel = data[i];
    s_accel_valid = true;
  }
}

static void prv_trigger(void) {
  const uint32_t from = s_frame > PRE_FRAMES ? s_frame - PRE_FRAMES : 0;
  if (s_log_next < from) {
    s_log_next = from;
  }
  s_log_until = s_frame + POST_FRAMES;
}

// At most one line per mic frame, so a burst cannot flood the Bluetooth link.
static void prv_log_frames(void) {
  if (s_log_next >= s_log_until || s_log_next + PER_LINE > s_frame) {
    return;
  }
  char line[100];
  int len = 0;
  for (uint32_t i = 0; i < PER_LINE; i++) {
    const FrameInfo *f = &s_ring[(s_log_next + i) % RING];
    len += snprintf(line + len, sizeof(line) - len, " %d,%d,%d,%d,%d,%d", f->all, f->hp, f->high,
                    f->peak, f->motion, f->flags);
  }
  APP_LOG(APP_LOG_LEVEL_DEBUG, "ev %lu%s", (unsigned long)s_log_next, line);
  s_log_next += PER_LINE;
}

void diag_measure(const int16_t *samples, size_t count, uint32_t now) {
  if (count == 0 || samples == NULL) {
    return;
  }
  LcResult r;
  lc_process(&s_ref, samples, count, now, &r);

  int32_t sum = 0;
  uint64_t sq = 0, sq_high = 0;
  int32_t peak = 0;
  for (size_t i = 0; i < count; i++) {
    const int32_t x = samples[i];
    sum += x;
    sq += (uint64_t)((int64_t)x * x);
    if (abs(x) > peak) peak = abs(x);
    s_lp_q8 += (x * 256 - s_lp_q8) / 2; // one-pole low-pass, ~1.8 kHz
    const int64_t h = x - s_lp_q8 / 256;
    sq_high += (uint64_t)(h * h);
  }
  const uint64_t dc = (uint64_t)((int64_t)sum * sum) / count;
  if (s_motion > s_sec_motion) s_sec_motion = s_motion;
  s_ring[s_frame % RING] = (FrameInfo){
    .all = prv_below_fs(((sq - dc) << 8) / count),
    .hp = prv_below_fs(s_ref.frame_q8),
    .high = prv_below_fs((sq_high << 8) / count),
    .peak = prv_below_fs(((uint64_t)peak * peak) << 8),
    .motion = s_motion,
    .flags = s_flags,
  };

  if (s_frame == 0) s_bg_q8 = s_ref.frame_q8;
  const bool spike = lc_power_q8_to_dbfs_x10(s_ref.frame_q8) >=
                     lc_power_q8_to_dbfs_x10(s_bg_q8) + TRIGGER_X10;
  if (spike || (s_flags & (DIAG_PRESS | DIAG_RELEASE | DIAG_WINDOW))) {
    prv_trigger();
  }
  s_bg_q8 = (uint64_t)((int64_t)s_bg_q8 + ((int64_t)s_ref.frame_q8 - (int64_t)s_bg_q8) / 64);
  s_motion = 0;
  s_flags = 0;
  s_frame++;

  static uint64_t s_t50;
  static uint32_t s_ms50;
  if (s_frame % 50 == 0) {
    const uint64_t t = prv_now_ms();
    s_ms50 = s_t50 ? (uint32_t)(t - s_t50) : 0;
    s_t50 = t;
  }
  if (s_ref.smooth_dbfs_x10 > s_ref_max) s_ref_max = s_ref.smooth_dbfs_x10;
  if (r.second_ready) {
    const int32_t off = settings_get()->cal_offset_x10;
    APP_LOG(APP_LOG_LEVEL_DEBUG, "dsec %lu ref %d refmax %d ign %lu mot %d ms %lu",
            (unsigned long)r.sec_ts, (int)(r.sec_dbfs_x10 + off), (int)(s_ref_max + off),
            (unsigned long)s_ignored, (int)s_sec_motion, (unsigned long)s_ms50);
    s_ref_max = s_ref.smooth_dbfs_x10;
    s_ignored = 0;
    s_sec_motion = 0;
  }
  prv_log_frames();
}

void diag_stopped(void) {
  LcResult r;
  lc_flush(&s_ref, &r);
}

void diag_on_event(uint8_t flag) {
  s_flags |= flag;
}

void diag_on_ignored(void) {
  s_ignored++;
}

bool diag_filter_enabled(void) {
  return s_filter_on;
}

void diag_toggle_filter(void) {
  s_filter_on = !s_filter_on;
  APP_LOG(APP_LOG_LEVEL_INFO, "diag button filter %s", s_filter_on ? "on" : "off");
}

void diag_init(void) {
  lc_init(&s_ref);
  s_ref_max = LC_DB_FLOOR_X10;
  accel_data_service_subscribe(2, prv_accel);
  accel_service_set_sampling_rate(ACCEL_SAMPLING_100HZ);
  APP_LOG(APP_LOG_LEVEL_INFO, "diag build: cal %d limit %d", (int)settings_get()->cal_offset_x10,
          (int)settings_get()->threshold_x10);
}

void diag_deinit(void) {
  accel_data_service_unsubscribe();
}
#endif
