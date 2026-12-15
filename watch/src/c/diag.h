#pragma once
// Test build only (NOISE_DIAG=1 pebble build): logs spikes, button events and motion to study
// handling noise on a real watch. Logs levels and motion, never audio. See design/05 section 5.
// In a normal build all of this compiles to nothing and the button filter is always on.
#include <pebble.h>

#define DIAG_PRESS 1
#define DIAG_RELEASE 2
#define DIAG_WINDOW 4
#define DIAG_VIBE 8

#ifdef NOISE_DIAG
void diag_init(void);
void diag_deinit(void);
void diag_measure(const int16_t *samples, size_t count, uint32_t now);
void diag_stopped(void);
void diag_on_event(uint8_t flag);
void diag_on_ignored(void);
bool diag_filter_enabled(void);
void diag_toggle_filter(void);
#else
static inline void diag_init(void) {}
static inline void diag_deinit(void) {}
static inline void diag_measure(const int16_t *samples, size_t count, uint32_t now) {}
static inline void diag_stopped(void) {}
static inline void diag_on_event(uint8_t flag) {}
static inline void diag_on_ignored(void) {}
static inline bool diag_filter_enabled(void) { return true; }
#endif
