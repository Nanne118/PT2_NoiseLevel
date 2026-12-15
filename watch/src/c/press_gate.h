#pragma once
// Holds mic frames back for a moment so that frames around a button press can be marked "ignore",
// including those captured just before the press event arrived. Also ignores the first frames after
// the mic starts, which hold a loud false transient (seen at 97 dB in a 41 dB room).
// PURE C: no pebble.h, so it can be unit-tested on the host (watch/test/).
#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#define PG_MAX_SAMPLES 320   // one mic frame (20 ms at 16 kHz)
#define PG_BEFORE_FRAMES 5   // 100 ms ignored before an event; also the added latency
#define PG_AFTER_FRAMES 10   // 200 ms ignored after an event
#define PG_START_FRAMES 25   // 500 ms ignored after the mic starts

typedef struct {
  int16_t samples[PG_MAX_SAMPLES];
  size_t count;
  uint32_t now;
  bool ignore;
} PgFrame;

typedef struct {
  PgFrame slots[PG_BEFORE_FRAMES + 1]; // one spare: a popped frame stays valid until the next push
  uint32_t head;                       // oldest queued slot
  uint32_t queued;
  uint32_t after;                      // upcoming frames still to ignore
} PressGate;

// Empty the gate. Call before every mic start.
void pg_init(PressGate *g);

// A button went down or up: ignore the queued frames and the next PG_AFTER_FRAMES.
void pg_event(PressGate *g);

// Queue a frame. Returns the frame that is now due, or NULL while the delay fills up.
const PgFrame *pg_push(PressGate *g, const int16_t *samples, size_t count, uint32_t now);

// Take the oldest queued frame without waiting (used when capture stops). NULL when empty.
const PgFrame *pg_pop(PressGate *g);
