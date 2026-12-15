#include "press_filter.h"

#include "diag.h"
#include "press_gate.h"

static PressGate s_gate;

void press_filter_init(void) {
  pg_init(&s_gate);
}

static bool prv_feed(LevelCalc *lc, const PgFrame *f, LcResult *out) {
  if (!f) {
    return false;
  }
  lc->ignore = f->ignore && diag_filter_enabled();
  if (lc->ignore) {
    diag_on_ignored();
  }
  lc_process(lc, f->samples, f->count, f->now, out);
  return true;
}

bool press_filter_process(LevelCalc *lc, const int16_t *samples, size_t count, uint32_t now,
                          LcResult *out) {
  if (count == 0 || samples == NULL) {
    return false;
  }
  return prv_feed(lc, pg_push(&s_gate, samples, count, now), out);
}

bool press_filter_drain(LevelCalc *lc, LcResult *out) {
  return prv_feed(lc, pg_pop(&s_gate), out);
}

static void prv_down(ClickRecognizerRef recognizer, void *context) {
  pg_event(&s_gate);
  diag_on_event(DIAG_PRESS);
}

static void prv_up(ClickRecognizerRef recognizer, void *context) {
  pg_event(&s_gate);
  diag_on_event(DIAG_RELEASE);
}

void press_filter_subscribe(void) {
  window_raw_click_subscribe(BUTTON_ID_UP, prv_down, prv_up, NULL);
  window_raw_click_subscribe(BUTTON_ID_SELECT, prv_down, prv_up, NULL);
  window_raw_click_subscribe(BUTTON_ID_DOWN, prv_down, prv_up, NULL);
}

void press_filter_window_changed(void) {
  pg_event(&s_gate);
  diag_on_event(DIAG_WINDOW);
}
