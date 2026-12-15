#include "history_window.h"

#include "level_calc.h"
#include "press_filter.h"
#include "settings.h"
#include "ui_common.h"

#define AXIS_MIN_X10 300
#define AXIS_MAX_X10 1200
#define PLOT_LEFT 28
#define PLOT_RIGHT_MARGIN 6
#define PLOT_TOP 46
#define PLOT_BOTTOM_MARGIN 20

static Window *s_window;
static Layer *s_layer;
static const History *s_hist;
static bool s_five_minutes = true;

static int prv_y(int32_t v_x10, int top, int h) {
  if (v_x10 < AXIS_MIN_X10) v_x10 = AXIS_MIN_X10;
  if (v_x10 > AXIS_MAX_X10) v_x10 = AXIS_MAX_X10;
  return top + (int)((AXIS_MAX_X10 - v_x10) * h / (AXIS_MAX_X10 - AXIS_MIN_X10));
}

static void prv_update_proc(Layer *layer, GContext *ctx) {
  const GRect full = layer_get_bounds(layer);
  const GRect ub = layer_get_unobstructed_bounds(layer);
  const Settings *s = settings_get();
  const int32_t off = s->cal_offset_x10;
  const uint32_t range = s_five_minutes ? HIST_LEN : 60;

  graphics_context_set_fill_color(ctx, GColorBlack);
  graphics_fill_rect(ctx, full, 0, GCornerNone);

  // Header: range and stats
  ui_draw_text(ctx, s_five_minutes ? "Last 5 min" : "Last 1 min",
               fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD), GRect(8, 0, 120, 22),
               GTextAlignmentLeft, GColorWhite);
  char stats[40];
  int32_t leq, max;
  if (s_hist && hist_range_stats(s_hist, range, &leq, &max)) {
    snprintf(stats, sizeof(stats), "Avg %d dB  Max %d dB", (int)lc_div_round(leq + off, 10),
             (int)lc_div_round(max + off, 10));
  } else {
    snprintf(stats, sizeof(stats), "No data yet");
  }
  ui_draw_text(ctx, stats, fonts_get_system_font(FONT_KEY_GOTHIC_18), GRect(8, 20, full.size.w - 16, 22),
               GTextAlignmentLeft, GColorLightGray);

  // Plot area
  const int left = PLOT_LEFT;
  const int right = full.size.w - PLOT_RIGHT_MARGIN;
  const int top = PLOT_TOP;
  const int bottom = ub.origin.y + ub.size.h - PLOT_BOTTOM_MARGIN;
  const int w = right - left;
  const int h = bottom - top;
  if (w <= 0 || h <= 20) {
    return;
  }

  // Axis labels and grid at 30 / 80 / 120
  const GFont f14 = fonts_get_system_font(FONT_KEY_GOTHIC_14);
  const int32_t grid[] = {1200, 800, 300};
  const char *grid_lbl[] = {"120", "80", "30"};
  for (int i = 0; i < 3; i++) {
    const int y = prv_y(grid[i], top, h);
    graphics_context_set_stroke_color(ctx, GColorDarkGray);
    graphics_draw_line(ctx, GPoint(left, y), GPoint(right, y));
    ui_draw_text(ctx, grid_lbl[i], f14, GRect(0, y - 9, left - 3, 16), GTextAlignmentRight,
                 GColorLightGray);
  }

  // Data: each pixel column shows min..max of the seconds it covers (right = now)
  if (s_hist) {
    for (int c = 0; c < w; c++) {
      // seconds-ago range for this column, column w-1 = newest
      const int col_from_right = w - 1 - c;
      uint32_t a0 = (uint32_t)(col_from_right * (int)range / w);
      uint32_t a1 = (uint32_t)((col_from_right + 1) * (int)range / w);
      if (a1 <= a0) a1 = a0 + 1;
      int32_t lo = INT32_MAX, hi = INT32_MIN;
      for (uint32_t a = a0; a < a1; a++) {
        const int16_t v = hist_get(s_hist, a);
        if (v == HIST_MISSING) continue;
        if (v < lo) lo = v;
        if (v > hi) hi = v;
      }
      if (hi == INT32_MIN) continue;
      const int y_hi = prv_y(hi + off, top, h);
      int y_lo = prv_y(lo + off, top, h);
      if (y_lo - y_hi < 2) y_lo = y_hi + 2;
      graphics_context_set_stroke_color(ctx, hi + off >= s->threshold_x10 ? UI_COLOR_LOUD
                                                                          : UI_COLOR_OK);
      graphics_draw_line(ctx, GPoint(left + c, y_hi), GPoint(left + c, y_lo));
    }
  }

  // Threshold line (dashed)
  const int ty = prv_y(s->threshold_x10, top, h);
  graphics_context_set_stroke_color(ctx, UI_COLOR_LOUD);
  for (int x = left; x < right; x += 6) {
    graphics_draw_line(ctx, GPoint(x, ty), GPoint(x + 2 < right ? x + 2 : right, ty));
  }

  // Footer: time axis
  ui_draw_text(ctx, s_five_minutes ? "-5 min" : "-60 s", f14, GRect(left, bottom + 1, 60, 16),
               GTextAlignmentLeft, GColorLightGray);
  ui_draw_text(ctx, "now", f14, GRect(right - 40, bottom + 1, 40, 16), GTextAlignmentRight,
               GColorLightGray);
}

static void prv_down_click(ClickRecognizerRef recognizer, void *context) {
  s_five_minutes = !s_five_minutes;
  layer_mark_dirty(s_layer);
}

static void prv_click_config(void *context) {
  window_single_click_subscribe(BUTTON_ID_DOWN, prv_down_click);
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

void history_window_push(const History *history) {
  if (s_window) {
    return;
  }
  s_hist = history;
  s_window = window_create();
  window_set_click_config_provider(s_window, prv_click_config);
  window_set_window_handlers(s_window, (WindowHandlers){
    .load = prv_load,
    .unload = prv_unload,
  });
  window_stack_push(s_window, true);
}

void history_window_refresh(void) {
  if (s_layer) {
    layer_mark_dirty(s_layer);
  }
}
