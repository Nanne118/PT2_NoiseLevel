#include "press_gate.h"

#include <string.h>

#define SLOTS (PG_BEFORE_FRAMES + 1)

void pg_init(PressGate *g) {
  memset(g, 0, sizeof(*g));
  g->after = PG_START_FRAMES;
}

void pg_event(PressGate *g) {
  for (uint32_t i = 0; i < g->queued; i++) {
    g->slots[(g->head + i) % SLOTS].ignore = true;
  }
  if (g->after < PG_AFTER_FRAMES) { // never shorten the start-up period
    g->after = PG_AFTER_FRAMES;
  }
}

const PgFrame *pg_pop(PressGate *g) {
  if (g->queued == 0) {
    return NULL;
  }
  const PgFrame *f = &g->slots[g->head];
  g->head = (g->head + 1) % SLOTS;
  g->queued--;
  return f;
}

const PgFrame *pg_push(PressGate *g, const int16_t *samples, size_t count, uint32_t now) {
  if (count > PG_MAX_SAMPLES) {
    count = PG_MAX_SAMPLES;
  }
  PgFrame *f = &g->slots[(g->head + g->queued) % SLOTS];
  memcpy(f->samples, samples, count * sizeof(samples[0]));
  f->count = count;
  f->now = now;
  f->ignore = g->after > 0;
  if (g->after > 0) {
    g->after--;
  }
  g->queued++;
  return g->queued > PG_BEFORE_FRAMES ? pg_pop(g) : NULL;
}
