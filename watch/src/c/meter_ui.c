#include "meter_ui.h"

#include "level_calc.h"
#include "ui_common.h"

#ifdef NOISE_DIAG
#define APP_TITLE "Noise TEST"
#else
#define APP_TITLE "Noise"
#endif

#define BAR_SEGMENTS 18     // 30..120 dB, 5 dB each
#define BAR_MIN_X10 300
#define BAR_MAX_X10 1200
#define SEG_PITCH 10
#define SEG_W 8
#define BAR_Y 82
#define BAR_H 16
#define LABEL_Y 100
#define CARD_Y 122
#define CARD_H 54

// What is actually visible: redraw only when this changes.
typedef struct {
  MicState state;
  MicError error;
  int shown_db;
  int shown_peak;
  int lit;
  int peak_seg;
  int threshold_db;
  bool has_level;
  bool has_peak;
  bool loud;
  bool calibrated;
  bool alert_active;
} DisplayKey;

static Layer *s_layer;
static MeterModel s_model;
static DisplayKey s_key;
static bool s_key_valid;
static GPath *s_warn_path;

static const GPathInfo WARN_PATH_INFO = {
  .num_points = 3,
  .points = (GPoint[]){{11, 0}, {22, 19}, {0, 19}},
};

static int prv_clamp(int v, int lo, int hi) {
  return v < lo ? lo : (v > hi ? hi : v);
}

static int prv_lit_segments(int32_t level_x10) {
  // ceil((level - 30 dB) / 5 dB)
  const int32_t d = level_x10 - BAR_MIN_X10;
  if (d <= 0) {
    return 0;
  }
  return prv_clamp((int)((d + 49) / 50), 0, BAR_SEGMENTS);
}

static DisplayKey prv_key(const MeterModel *m) {
  DisplayKey k;
  memset(&k, 0, sizeof(k));
  k.state = m->state;
  k.error = m->error;
  k.has_level = m->has_level;
  k.has_peak = m->has_peak;
  k.shown_db = m->has_level ? lc_div_round(m->level_x10, 10) : 0;
  k.shown_peak = m->has_peak ? lc_div_round(m->peak_x10, 10) : 0;
  k.lit = m->has_level ? prv_lit_segments(m->level_x10) : 0;
  k.peak_seg = m->has_peak ? prv_clamp((int)((m->peak_x10 - BAR_MIN_X10) / 50), 0, BAR_SEGMENTS - 1)
                           : -1;
  k.threshold_db = lc_div_round(m->threshold_x10, 10);
  k.loud = m->loud;
  k.calibrated = m->calibrated;
  k.alert_active = m->alert_active;
  return k;
}

static void prv_draw_check(GContext *ctx, GPoint o) {
  graphics_context_set_stroke_color(ctx, GColorBlack);
  graphics_context_set_stroke_width(ctx, 3);
  graphics_draw_line(ctx, GPoint(o.x + 2, o.y + 10), GPoint(o.x + 8, o.y + 16));
  graphics_draw_line(ctx, GPoint(o.x + 8, o.y + 16), GPoint(o.x + 19, o.y + 3));
  graphics_context_set_stroke_width(ctx, 1);
}

static void prv_draw_warn(GContext *ctx, GPoint o, GColor card) {
  gpath_move_to(s_warn_path, o);
  graphics_context_set_fill_color(ctx, GColorBlack);
  gpath_draw_filled(ctx, s_warn_path);
  graphics_context_set_fill_color(ctx, card);
  graphics_fill_rect(ctx, GRect(o.x + 10, o.y + 6, 3, 7), 0, GCornerNone);
  graphics_fill_rect(ctx, GRect(o.x + 10, o.y + 15, 3, 2), 0, GCornerNone);
}

static void prv_draw_header(GContext *ctx, int w) {
  char time_buf[8];
  clock_copy_time_string(time_buf, sizeof(time_buf));
  ui_draw_text(ctx, APP_TITLE, fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD), GRect(8, 0, 100, 22),
               GTextAlignmentLeft, GColorWhite);
  ui_draw_text(ctx, time_buf, fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD),
               GRect(w - 108, 0, 100, 22), GTextAlignmentRight, GColorWhite);
}

static void prv_draw_number(GContext *ctx) {
  char num[8];
  GFont num_font;
  int y;
  if (s_key.has_level) {
    snprintf(num, sizeof(num), "%d", s_key.shown_db);
    num_font = fonts_get_system_font(FONT_KEY_LECO_42_NUMBERS);
    y = 26;
  } else {
    snprintf(num, sizeof(num), "--");
    num_font = fonts_get_system_font(FONT_KEY_GOTHIC_28_BOLD);
    y = 32;
  }
  const GSize sz = graphics_text_layout_get_content_size(num, num_font, GRect(0, 0, 150, 50),
                                                         GTextOverflowModeFill, GTextAlignmentLeft);
  ui_draw_text(ctx, num, num_font, GRect(8, y, sz.w + 4, 50), GTextAlignmentLeft, GColorWhite);
  ui_draw_text(ctx, "dB", fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD),
               GRect(8 + sz.w + 6, 44, 40, 30), GTextAlignmentLeft, GColorWhite);
}

static int prv_x_for_x10(int x0, int32_t v_x10) {
  const int span = BAR_SEGMENTS * SEG_PITCH;
  return x0 + (int)((prv_clamp((int)v_x10, BAR_MIN_X10, BAR_MAX_X10) - BAR_MIN_X10) * span /
                    (BAR_MAX_X10 - BAR_MIN_X10));
}

static void prv_draw_bar(GContext *ctx, int w) {
  const int x0 = (w - BAR_SEGMENTS * SEG_PITCH + (SEG_PITCH - SEG_W)) / 2;
  const GColor on = s_key.loud ? UI_COLOR_LOUD : UI_COLOR_OK;
  for (int i = 0; i < BAR_SEGMENTS; i++) {
    const GRect r = GRect(x0 + i * SEG_PITCH, BAR_Y, SEG_W, BAR_H);
    graphics_context_set_fill_color(ctx, i < s_key.lit ? on : GColorDarkGray);
    graphics_fill_rect(ctx, r, 1, GCornersAll);
  }
  if (s_key.peak_seg >= 0) {
    graphics_context_set_fill_color(ctx, GColorWhite);
    graphics_fill_rect(ctx, GRect(x0 + s_key.peak_seg * SEG_PITCH, BAR_Y - 4, SEG_W, BAR_H + 8), 1,
                       GCornersAll);
  }
  // Threshold tick under the bar
  const int tx = prv_x_for_x10(x0, s_model.threshold_x10);
  graphics_context_set_fill_color(ctx, UI_COLOR_LOUD);
  graphics_fill_rect(ctx, GRect(tx - 1, BAR_Y + BAR_H + 2, 2, 4), 0, GCornerNone);

  // Scale labels 30 / 80 / 120
  const GFont f = fonts_get_system_font(FONT_KEY_GOTHIC_14);
  ui_draw_text(ctx, "30", f, GRect(x0, LABEL_Y, 30, 16), GTextAlignmentLeft, GColorLightGray);
  const int x80 = prv_x_for_x10(x0, 800);
  ui_draw_text(ctx, "80", f, GRect(x80 - 15, LABEL_Y, 30, 16), GTextAlignmentCenter,
               GColorLightGray);
  const int x120 = x0 + BAR_SEGMENTS * SEG_PITCH - (SEG_PITCH - SEG_W);
  ui_draw_text(ctx, "120", f, GRect(x120 - 30, LABEL_Y, 30, 16), GTextAlignmentRight,
               GColorLightGray);
}

static void prv_draw_card(GContext *ctx, int w) {
  const GRect card = GRect(6, CARD_Y, w - 12, CARD_H);
  GColor bg = GColorDarkGray;
  GColor fg = GColorWhite;
  const char *title = "";
  char sub[40] = "";
  bool icon_ok = false, icon_warn = false;

  switch (s_key.state) {
    case MicStateStarting:
    case MicStateWaitFocus:
      title = "Starting...";
      snprintf(sub, sizeof(sub), "Opening the microphone");
      break;
    case MicStatePaused:
      title = "Paused";
      snprintf(sub, sizeof(sub), "Resumes when back in focus");
      break;
    case MicStateRunning:
    default:
      fg = GColorBlack;
      if (s_key.loud) {
        bg = UI_COLOR_LOUD;
        title = "Loud";
        icon_warn = true;
      } else {
        bg = UI_COLOR_OK;
        title = "OK";
        icon_ok = true;
      }
      if (s_key.alert_active) {
        snprintf(sub, sizeof(sub), "3-min average over limit");
      } else if (!s_key.calibrated) {
        snprintf(sub, sizeof(sub), "Uncalibrated, limit %d dB", s_key.threshold_db);
      } else {
        snprintf(sub, sizeof(sub), "Limit %d dB", s_key.threshold_db);
      }
      break;
  }

  graphics_context_set_fill_color(ctx, bg);
  graphics_fill_rect(ctx, card, 8, GCornersAll);
  int title_x = card.origin.x + 10;
  if (icon_ok) {
    prv_draw_check(ctx, GPoint(card.origin.x + 10, card.origin.y + 7));
    title_x += 28;
  } else if (icon_warn) {
    prv_draw_warn(ctx, GPoint(card.origin.x + 10, card.origin.y + 6), bg);
    title_x += 28;
  }
  ui_draw_text(ctx, title, fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD),
               GRect(title_x, card.origin.y - 2, card.size.w - (title_x - card.origin.x), 28),
               GTextAlignmentLeft, fg);
  ui_draw_text(ctx, sub, fonts_get_system_font(FONT_KEY_GOTHIC_18),
               GRect(card.origin.x + 10, card.origin.y + 26, card.size.w - 16, 22),
               GTextAlignmentLeft, fg);
}

static void prv_draw_error(GContext *ctx, GRect area) {
  const char *title = "Error";
  const char *body = "";
  const char *hint = "SELECT: retry";
  char code_buf[40];
  switch (s_key.error) {
    case MicErrorPermission:
      title = "Mic not allowed";
      body = "Allow the microphone for Noise in the Pebble app on your phone.";
      break;
    case MicErrorBusy:
      title = "Mic busy";
      body = "Another feature is using the microphone.";
      break;
    case MicErrorUnavailable:
      title = "No microphone";
      body = "This watch can't capture audio.";
      hint = "";
      break;
    case MicErrorNoMemory:
      title = "Out of memory";
      body = "Close and reopen the app.";
      break;
    case MicErrorInternal:
    default:
      title = "Internal error";
      snprintf(code_buf, sizeof(code_buf), "Mic start code %d.", s_model.error_code);
      body = code_buf;
      hint = "";
      break;
  }
  const GRect card = GRect(area.origin.x + 6, area.origin.y, area.size.w - 12, area.size.h - 4);
  graphics_context_set_fill_color(ctx, UI_COLOR_ERROR);
  graphics_fill_rect(ctx, card, 8, GCornersAll);
  ui_draw_text(ctx, title, fonts_get_system_font(FONT_KEY_GOTHIC_24_BOLD),
               GRect(card.origin.x + 10, card.origin.y + 2, card.size.w - 20, 28),
               GTextAlignmentLeft, GColorWhite);
  ui_draw_text(ctx, body, fonts_get_system_font(FONT_KEY_GOTHIC_18),
               GRect(card.origin.x + 10, card.origin.y + 32, card.size.w - 20, card.size.h - 56),
               GTextAlignmentLeft, GColorWhite);
  ui_draw_text(ctx, hint, fonts_get_system_font(FONT_KEY_GOTHIC_14_BOLD),
               GRect(card.origin.x + 10, card.origin.y + card.size.h - 22, card.size.w - 20, 18),
               GTextAlignmentLeft, GColorWhite);
}

static void prv_draw_peak(GContext *ctx, Layer *layer, GRect unobstructed) {
  char buf[20];
  if (s_key.has_peak) {
    snprintf(buf, sizeof(buf), "Peak %d dB", s_key.shown_peak);
  } else {
    snprintf(buf, sizeof(buf), "Peak --");
  }
  const GFont f = fonts_get_system_font(FONT_KEY_GOTHIC_18_BOLD);
#if defined(PBL_MICROPHONE) && !defined(PBL_SDK_FROZEN)
  GRect acc;
  if (layer_get_mic_accessory_bounds(layer, &acc) && acc.size.h > 0) {
    const int y = acc.origin.y + (acc.size.h - 22) / 2;
    ui_draw_text(ctx, buf, f, GRect(acc.origin.x, y, acc.size.w, 22), GTextAlignmentCenter,
                 GColorWhite);
    return;
  }
#endif
  const int y = CARD_Y + CARD_H + 4;
  if (unobstructed.origin.y + unobstructed.size.h >= y + 22) {
    ui_draw_text(ctx, buf, f, GRect(0, y, unobstructed.size.w, 22), GTextAlignmentCenter,
                 GColorWhite);
  }
}

static void prv_update_proc(Layer *layer, GContext *ctx) {
  const GRect full = layer_get_bounds(layer);
  const GRect ub = layer_get_unobstructed_bounds(layer);
  graphics_context_set_fill_color(ctx, GColorBlack);
  graphics_fill_rect(ctx, full, 0, GCornerNone);

  prv_draw_header(ctx, full.size.w);
  if (s_key.state == MicStateError) {
    const int top = 26;
    prv_draw_error(ctx, GRect(0, top, full.size.w, ub.origin.y + ub.size.h - top));
    return;
  }
  prv_draw_number(ctx);
  prv_draw_bar(ctx, full.size.w);
  prv_draw_card(ctx, full.size.w);
  prv_draw_peak(ctx, layer, ub);
}

static void prv_unobstructed_change(AnimationProgress progress, void *context) {
  meter_ui_mark_dirty();
}

static void prv_unobstructed_did_change(void *context) {
  meter_ui_mark_dirty();
}

void meter_ui_create(Window *window) {
  Layer *root = window_get_root_layer(window);
  s_layer = layer_create(layer_get_bounds(root));
  layer_set_update_proc(s_layer, prv_update_proc);
  layer_add_child(root, s_layer);
  s_warn_path = gpath_create(&WARN_PATH_INFO);
  unobstructed_area_service_subscribe((UnobstructedAreaHandlers){
    .change = prv_unobstructed_change,
    .did_change = prv_unobstructed_did_change,
  }, NULL);
}

void meter_ui_destroy(void) {
  unobstructed_area_service_unsubscribe();
  if (s_warn_path) {
    gpath_destroy(s_warn_path);
    s_warn_path = NULL;
  }
  if (s_layer) {
    layer_destroy(s_layer);
    s_layer = NULL;
  }
}

void meter_ui_update(const MeterModel *model) {
  s_model = *model;
  const DisplayKey k = prv_key(model);
  if (!s_key_valid || memcmp(&k, &s_key, sizeof(k)) != 0) {
    s_key = k;
    s_key_valid = true;
    meter_ui_mark_dirty();
  }
}

void meter_ui_mark_dirty(void) {
  if (s_layer) {
    layer_mark_dirty(s_layer);
  }
}
