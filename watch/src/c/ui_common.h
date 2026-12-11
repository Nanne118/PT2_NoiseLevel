#pragma once
// Shared colours and drawing helpers.
#include <pebble.h>

#define UI_COLOR_OK GColorGreen
#define UI_COLOR_LOUD GColorYellow
#define UI_COLOR_ERROR GColorDarkCandyAppleRed

static inline void ui_draw_text(GContext *ctx, const char *text, GFont font, GRect box,
                                GTextAlignment align, GColor color) {
  graphics_context_set_text_color(ctx, color);
  graphics_draw_text(ctx, text, font, box, GTextOverflowModeWordWrap, align, NULL);
}
