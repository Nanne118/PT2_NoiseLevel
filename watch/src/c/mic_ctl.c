#include "mic_ctl.h"

#if defined(PBL_MICROPHONE) && !defined(PBL_SDK_FROZEN)
#define HAS_MIC_CAPTURE 1
#else
#define HAS_MIC_CAPTURE 0
#endif

static MicCtlCallbacks s_cb;
static MicState s_state = MicStateStarting;
static MicError s_error = MicErrorNone;
static int s_error_code;

static void prv_set(MicState state, MicError error, int code) {
  s_state = state;
  s_error = error;
  s_error_code = code;
  APP_LOG(APP_LOG_LEVEL_INFO, "mic state %d error %d code %d", (int)state, (int)error, code);
  if (s_cb.on_state) {
    s_cb.on_state();
  }
}

#if HAS_MIC_CAPTURE
static void prv_data_handler(const int16_t *samples, size_t sample_count, void *context) {
  if (s_cb.on_frame) {
    s_cb.on_frame(samples, sample_count);
  }
}

static void prv_stopped_handler(MicCaptureStopReason reason, void *context) {
  if (s_cb.on_stopping) {
    s_cb.on_stopping();
  }
  switch (reason) {
    case MicCaptureStopReasonPermissionRevoked:
      prv_set(MicStateError, MicErrorPermission, (int)reason);
      break;
    case MicCaptureStopReasonFocusLost:
    case MicCaptureStopReasonInterrupted:
    default:
      prv_set(MicStatePaused, MicErrorNone, (int)reason);
      break;
  }
}
#endif

static void prv_try_start(void) {
#if HAS_MIC_CAPTURE
  const MicCaptureStartResult r = mic_capture_start((MicCaptureHandlers){
    .data = prv_data_handler,
    .stopped = prv_stopped_handler,
  }, NULL);
  switch (r) {
    case MicCaptureStartOk:
      prv_set(MicStateRunning, MicErrorNone, 0);
      break;
    case MicCaptureStartErrNotForeground:
      prv_set(MicStateWaitFocus, MicErrorNone, (int)r);
      break;
    case MicCaptureStartErrPermissionDenied:
      prv_set(MicStateError, MicErrorPermission, (int)r);
      break;
    case MicCaptureStartErrBusy:
      prv_set(MicStateError, MicErrorBusy, (int)r);
      break;
    case MicCaptureStartErrUnavailable:
      prv_set(MicStateError, MicErrorUnavailable, (int)r);
      break;
    case MicCaptureStartErrNoMemory:
      prv_set(MicStateError, MicErrorNoMemory, (int)r);
      break;
    case MicCaptureStartErrWatchface:
    case MicCaptureStartErrInvalidArgs:
    default:
      prv_set(MicStateError, MicErrorInternal, (int)r);
      break;
  }
#else
  prv_set(MicStateError, MicErrorUnavailable, -1);
#endif
}

static bool prv_retryable(void) {
  switch (s_state) {
    case MicStateRunning:
      return false;
    case MicStateError:
      return s_error != MicErrorUnavailable && s_error != MicErrorInternal;
    default:
      return true;
  }
}

static void prv_will_focus(bool in_focus) {
}

static void prv_did_focus(bool in_focus) {
  if (in_focus && prv_retryable()) {
    prv_try_start();
  }
}

void mic_ctl_init(MicCtlCallbacks callbacks) {
  s_cb = callbacks;
  app_focus_service_subscribe_handlers((AppFocusHandlers){
    .will_focus = prv_will_focus,
    .did_focus = prv_did_focus,
  });
  prv_set(MicStateStarting, MicErrorNone, 0);
  prv_try_start();
}

void mic_ctl_deinit(void) {
  app_focus_service_unsubscribe();
#if HAS_MIC_CAPTURE
  if (mic_capture_is_active()) {
    mic_capture_stop(); // does not call the stopped handler
    if (s_cb.on_stopping) {
      s_cb.on_stopping();
    }
  }
#endif
}

void mic_ctl_retry(void) {
  if (prv_retryable()) {
    prv_try_start();
  }
}

MicState mic_ctl_state(void) {
  return s_state;
}

MicError mic_ctl_error(void) {
  return s_error;
}

int mic_ctl_error_code(void) {
  return s_error_code;
}
