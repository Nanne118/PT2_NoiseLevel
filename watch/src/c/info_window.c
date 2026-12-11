#include "info_window.h"

#include "level_calc.h"
#include "settings.h"

#define MARGIN 8

static Window *s_window;
static ScrollLayer *s_scroll;
static TextLayer *s_text;
static char s_buf[900];

static void prv_compose(void) {
  const Settings *s = settings_get();
  char cal[48];
  if (s->calibrated) {
    snprintf(cal, sizeof(cal), "Calibrated (offset %+d dB).", (int)lc_div_round(s->cal_offset_x10, 10));
  } else {
    snprintf(cal, sizeof(cal), "Not calibrated yet.");
  }
  snprintf(s_buf, sizeof(s_buf),
           "About Noise\n\n"
           "Typical levels\n"
           "30 dB  whisper\n"
           "60 dB  conversation\n"
           "80 dB  busy traffic\n"
           "100 dB  concert\n"
           "120 dB  pain\n\n"
           "OK / Loud\n"
           "Loud means at or above your limit (now %d dB). With the alert on, the watch vibrates "
           "once when the 3-minute average reaches the limit.\n\n"
           "Safe time per day (NIOSH)\n"
           "85 dB  8 h\n"
           "88 dB  4 h\n"
           "91 dB  2 h\n"
           "94 dB  1 h\n"
           "97 dB  30 min\n"
           "100 dB  15 min\n\n"
           "Accuracy\n"
           "Approximate and not A-weighted. %s\n\n"
           "Measuring\n"
           "Only while this app is open.\n\n"
           "Privacy\n"
           "No audio is recorded or stored, only levels.",
           (int)lc_div_round(s->threshold_x10, 10), cal);
}

static void prv_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  GRect bounds = layer_get_unobstructed_bounds(root);
#if defined(PBL_MICROPHONE) && !defined(PBL_SDK_FROZEN)
  // While the mic runs, keep the text above the Listening indicator's strip.
  // The accessory area is not known yet while the window loads, so fall back to the
  // documented strip height (~38 px on emery).
  GRect acc;
  if (layer_get_mic_accessory_bounds(root, &acc) && acc.origin.y > 0 &&
      acc.origin.y < bounds.origin.y + bounds.size.h) {
    bounds.size.h = acc.origin.y - bounds.origin.y;
  } else if (mic_capture_is_active() && bounds.size.h == layer_get_bounds(root).size.h) {
    bounds.size.h -= 38;
  }
#endif
  window_set_background_color(window, GColorBlack);

  s_scroll = scroll_layer_create(bounds);
  scroll_layer_set_click_config_onto_window(s_scroll, window);
  scroll_layer_set_shadow_hidden(s_scroll, true);

  prv_compose();
  const GRect text_frame = GRect(MARGIN, 4, bounds.size.w - 2 * MARGIN, 2000);
  s_text = text_layer_create(text_frame);
  text_layer_set_text(s_text, s_buf);
  text_layer_set_font(s_text, fonts_get_system_font(FONT_KEY_GOTHIC_18));
  text_layer_set_text_color(s_text, GColorWhite);
  text_layer_set_background_color(s_text, GColorClear);
  const GSize content = text_layer_get_content_size(s_text);
  text_layer_set_size(s_text, GSize(text_frame.size.w, content.h + 8));
  scroll_layer_set_content_size(s_scroll, GSize(bounds.size.w, content.h + 20));
  scroll_layer_add_child(s_scroll, text_layer_get_layer(s_text));
  layer_add_child(root, scroll_layer_get_layer(s_scroll));
}

static void prv_unload(Window *window) {
  text_layer_destroy(s_text);
  scroll_layer_destroy(s_scroll);
  window_destroy(s_window);
  s_window = NULL;
}

void info_window_push(void) {
  if (s_window) {
    return;
  }
  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers){
    .load = prv_load,
    .unload = prv_unload,
  });
  window_stack_push(s_window, true);
}
