#include "threshold_window.h"

#include "level_calc.h"
#include "press_filter.h"
#include "settings.h"
#include "ui_common.h"

static Window *s_window;
static Layer *s_layer;
static int s_value_db;

static void prv_update_proc(Layer *layer, GContext *ctx) {
  const GRect b = layer_get_unobstructed_bounds(layer);
  graphics_context_set_fill_color(ctx, GColorBlack);
  graphics_fill_rect(ctx, layer_get_bounds(layer), 0, GCornerNone);

  ui_draw_text(ctx, "Limit", fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD), GRect(0, 4, b.size.w, 28),
               GTextAlignmentCenter, GColorWhite);

  const int cy = b.size.h / 2;
  // Up / down arrows
  graphics_context_set_stroke_color(ctx, GColorLightGray);
  const int ax = b.size.w / 2 - 15;
  for (int i = 0; i < 8; i++) {
    graphics_draw_line(ctx, GPoint(ax - i, cy - 38 + i), GPoint(ax + i, cy - 38 + i));
    graphics_draw_line(ctx, GPoint(ax - i, cy + 44 - i), GPoint(ax + i, cy + 44 - i));
  }
  char num[8];
  snprintf(num, sizeof(num), "%d", s_value_db);
  ui_draw_text(ctx, num, fonts_get_system_font(FONT_KEY_LECO_42_NUMBERS),
               GRect(0, cy - 26, b.size.w - 30, 50), GTextAlignmentCenter, GColorWhite);
  ui_draw_text(ctx, "dB", fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD),
               GRect(b.size.w / 2 + 34, cy - 6, 40, 30), GTextAlignmentLeft, GColorWhite);

  ui_draw_text(ctx, "SELECT: save", fonts_get_system_font(FONT_KEY_GOTHIC_14),
               GRect(0, b.size.h - 22, b.size.w, 18), GTextAlignmentCenter, GColorLightGray);
}

static void prv_change(int delta) {
  const int lo = SETTINGS_THRESHOLD_MIN_X10 / 10;
  const int hi = SETTINGS_THRESHOLD_MAX_X10 / 10;
  s_value_db += delta;
  if (s_value_db < lo) s_value_db = lo;
  if (s_value_db > hi) s_value_db = hi;
  layer_mark_dirty(s_layer);
}

static void prv_up(ClickRecognizerRef r, void *c) {
  prv_change(+1);
}

static void prv_down(ClickRecognizerRef r, void *c) {
  prv_change(-1);
}

static void prv_select(ClickRecognizerRef r, void *c) {
  settings_set_threshold(s_value_db * 10, SettingsOriginWatch);
  window_stack_remove(s_window, true);
}

static void prv_click_config(void *context) {
  window_single_repeating_click_subscribe(BUTTON_ID_UP, 100, prv_up);
  window_single_repeating_click_subscribe(BUTTON_ID_DOWN, 100, prv_down);
  window_single_click_subscribe(BUTTON_ID_SELECT, prv_select);
  press_filter_subscribe();
}

static void prv_load(Window *window) {
  Layer *root = window_get_root_layer(window);
  s_layer = layer_create(layer_get_bounds(root));
  layer_set_update_proc(s_layer, prv_update_proc);
  layer_add_child(root, s_layer);
}

static void prv_unload(Window *window) {
  layer_destroy(s_layer);
  s_layer = NULL;
  window_destroy(s_window);
  s_window = NULL;
}

Window *threshold_window_create(void) {
  if (s_window) {
    return s_window;
  }
  s_value_db = lc_div_round(settings_get()->threshold_x10, 10);
  s_window = window_create();
  window_set_click_config_provider(s_window, prv_click_config);
  window_set_window_handlers(s_window, (WindowHandlers){
    .load = prv_load,
    .unload = prv_unload,
  });
  return s_window;
}
