#include "info_window.h"

#include "level_calc.h"
#include "press_filter.h"
#include "settings.h"

#define MARGIN 8

static Window *s_window;
static Layer *s_clip;  // clips the scroll layer to the text area
static ScrollLayer *s_scroll;
static TextLayer *s_text;
static char s_buf[1000];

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
           "No audio is recorded or stored, only levels.\n\n"
           "Version\n"
           NOISE_VERSION,
           (int)lc_div_round(s->threshold_x10, 10), cal);
}

// Area for the text: the unobstructed area, minus the Listening indicator's strip while the mic
// runs (the strip stays obstructed after the bar shrinks; see layer_get_mic_accessory_bounds).
static GRect prv_text_area(Layer *root) {
  GRect bounds = layer_get_unobstructed_bounds(root);
#if defined(PBL_MICROPHONE) && !defined(PBL_SDK_FROZEN)
  GRect acc;
  const bool has_acc = layer_get_mic_accessory_bounds(root, &acc);
  if (has_acc && acc.size.h > 0 && acc.origin.y < bounds.origin.y + bounds.size.h) {
    bounds.size.h = acc.origin.y - bounds.origin.y;
  }
#endif
  return bounds;
}

static void prv_apply_area(Window *window) {
  const GRect area = prv_text_area(window_get_root_layer(window));
  layer_set_frame(s_clip, area);
  layer_set_frame(scroll_layer_get_layer(s_scroll), GRect(0, 0, area.size.w, area.size.h));
}

static void prv_extra_clicks(void *context) {
  press_filter_subscribe();
}

static void prv_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  const GRect bounds = layer_get_bounds(root);
  window_set_background_color(window, GColorBlack);

  s_clip = layer_create(bounds);
  layer_set_clips(s_clip, true);
  layer_add_child(root, s_clip);
  s_scroll = scroll_layer_create(bounds);
  scroll_layer_set_callbacks(s_scroll, (ScrollLayerCallbacks){
    .click_config_provider = prv_extra_clicks,
  });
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
  layer_add_child(s_clip, scroll_layer_get_layer(s_scroll));
  prv_apply_area(window);
}

// The accessory area is only known once the window is on screen.
static void prv_appear(Window *window) {
  prv_apply_area(window);
}

static void prv_unload(Window *window) {
  text_layer_destroy(s_text);
  scroll_layer_destroy(s_scroll);
  layer_destroy(s_clip);
  window_destroy(s_window);
  s_window = NULL;
}

Window *info_window_create(void) {
  if (s_window) {
    return s_window;
  }
  s_window = window_create();
  window_set_window_handlers(s_window, (WindowHandlers){
    .load = prv_load,
    .appear = prv_appear,
    .unload = prv_unload,
  });
  return s_window;
}
