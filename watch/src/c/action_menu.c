#include "action_menu.h"

#include "diag.h"
#include "info_window.h"
#include "level_calc.h"
#include "settings.h"
#include "threshold_window.h"

typedef enum {
  ActResetPeak = 1,
  ActToggleAlert,
  ActLimit80,
  ActLimit85,
  ActLimitCustom,
  ActInfo,
  ActToggleFilter, // test build only
} ActId;

static NoiseActionMenuCallbacks s_cb;
static ActionMenuLevel *s_root;
static char s_alert_label[28];
static char s_80_label[20];
static char s_85_label[20];
static char s_custom_label[28];

static void prv_perform(ActionMenu *menu, const ActionMenuItem *item, void *context) {
  const ActId id = (ActId)(uintptr_t)action_menu_item_get_action_data(item);
  switch (id) {
    case ActResetPeak:
      if (s_cb.reset_peak) {
        s_cb.reset_peak();
      }
      break;
    case ActToggleAlert:
      settings_set_alert(!settings_get()->alert_enabled, SettingsOriginWatch);
      break;
    case ActLimit80:
      settings_set_threshold(800, SettingsOriginWatch);
      break;
    case ActLimit85:
      settings_set_threshold(850, SettingsOriginWatch);
      break;
    case ActLimitCustom:
      action_menu_set_result_window(menu, threshold_window_create());
      break;
    case ActInfo:
      action_menu_set_result_window(menu, info_window_create());
      break;
    case ActToggleFilter:
#ifdef NOISE_DIAG
      diag_toggle_filter();
#endif
      break;
  }
}

static void prv_did_close(ActionMenu *menu, const ActionMenuItem *performed, void *context) {
  action_menu_hierarchy_destroy(s_root, NULL, NULL);
  s_root = NULL;
}

void noise_action_menu_open(NoiseActionMenuCallbacks callbacks) {
  if (s_root) {
    return;
  }
  s_cb = callbacks;
  const Settings *s = settings_get();
  const int thr = lc_div_round(s->threshold_x10, 10);

  snprintf(s_alert_label, sizeof(s_alert_label), "Vibration alert: %s",
           s->alert_enabled ? "on" : "off");
  snprintf(s_80_label, sizeof(s_80_label), thr == 80 ? "80 dB (current)" : "80 dB");
  snprintf(s_85_label, sizeof(s_85_label), thr == 85 ? "85 dB (current)" : "85 dB");
  if (thr != 80 && thr != 85) {
    snprintf(s_custom_label, sizeof(s_custom_label), "Custom (%d dB)", thr);
  } else {
    snprintf(s_custom_label, sizeof(s_custom_label), "Custom...");
  }

  ActionMenuLevel *limit = action_menu_level_create(3);
  action_menu_level_add_action(limit, s_80_label, prv_perform, (void *)(uintptr_t)ActLimit80);
  action_menu_level_add_action(limit, s_85_label, prv_perform, (void *)(uintptr_t)ActLimit85);
  action_menu_level_add_action(limit, s_custom_label, prv_perform,
                               (void *)(uintptr_t)ActLimitCustom);

  s_root = action_menu_level_create(5);
  action_menu_level_add_action(s_root, "Reset peak", prv_perform, (void *)(uintptr_t)ActResetPeak);
  action_menu_level_add_action(s_root, s_alert_label, prv_perform,
                               (void *)(uintptr_t)ActToggleAlert);
  action_menu_level_add_child(s_root, limit, "Limit");
  action_menu_level_add_action(s_root, "Info", prv_perform, (void *)(uintptr_t)ActInfo);
#ifdef NOISE_DIAG
  action_menu_level_add_action(s_root,
                               diag_filter_enabled() ? "Button filter: on" : "Button filter: off",
                               prv_perform, (void *)(uintptr_t)ActToggleFilter);
#endif

  ActionMenuConfig config = {
    .root_level = s_root,
    .colors = {
      .background = GColorJaegerGreen,
      .foreground = GColorBlack,
    },
    .did_close = prv_did_close,
    .align = ActionMenuAlignCenter,
  };
  action_menu_open(&config);
}
