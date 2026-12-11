#pragma once
// Microphone state machine: start, stopped handler, restart on focus, error mapping.
// The stopped handler only records state; capture is restarted from did_focus(true),
// because the app has no focus while it is stopped (design/04 §4).
#include <pebble.h>

typedef enum {
  MicStateStarting,
  MicStateWaitFocus,
  MicStateRunning,
  MicStatePaused,
  MicStateError,
} MicState;

typedef enum {
  MicErrorNone,
  MicErrorPermission,
  MicErrorBusy,
  MicErrorUnavailable,
  MicErrorNoMemory,
  MicErrorInternal,
} MicError;

typedef struct {
  void (*on_frame)(const int16_t *samples, size_t count);
  void (*on_stopping)(void);  // capture is ending (stopped by the system or by the app)
  void (*on_state)(void);     // state or error changed
} MicCtlCallbacks;

void mic_ctl_init(MicCtlCallbacks callbacks);
void mic_ctl_deinit(void);
void mic_ctl_retry(void);
MicState mic_ctl_state(void);
MicError mic_ctl_error(void);
int mic_ctl_error_code(void); // raw MicCaptureStartResult for internal errors
