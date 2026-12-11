#include "alert.h"

static AlertState s_alert;

void alert_init(void) {
  hist_alert_init(&s_alert);
}

bool alert_on_second(const History *h, const Settings *s) {
  int32_t roll_dbfs_x10 = 0;
  const bool valid = hist_rolling_dbfs_x10(h, &roll_dbfs_x10);
  const bool fire = hist_alert_eval(&s_alert, s->alert_enabled, valid,
                                    roll_dbfs_x10 + s->cal_offset_x10, s->threshold_x10);
  if (fire) {
    APP_LOG(APP_LOG_LEVEL_INFO, "alert: rolling %d >= limit %d, vibrate",
            (int)(roll_dbfs_x10 + s->cal_offset_x10), (int)s->threshold_x10);
    vibes_double_pulse();
  }
  return fire;
}

bool alert_is_active(const Settings *s) {
  return s->alert_enabled && !s_alert.armed;
}
