# 00: Doc verification

Checked on 2026-12-11 against:

- https://developer.repebble.com/docs/c/User_Interface/Microphone/ (reference)
- https://developer.repebble.com/guides/events-and-services/microphone/ (guide)
- https://developer.repebble.com/docs/c/Foundation/DataLogging/ and /guides/communication/datalogging/
- https://developer.repebble.com/docs/c/Foundation/AppMessage/, /Dictionary/, /Storage/
- https://developer.repebble.com/docs/c/Foundation/Event_Service/AppFocusService/ and /ConnectionService/
- https://developer.repebble.com/docs/c/User_Interface/UnobstructedArea/
- https://developer.repebble.com/guides/communication/using-pebblekit-android/
- https://github.com/pebble-dev/PebbleKitAndroid2 (README, releases, client/build.gradle.kts)

Legend: ✅ matches the brief · ⚠️ differs from the brief or adds something · ❓ not confirmed by the docs

## 1. Discrepancies and additions (action needed)

| # | Topic | Brief says | Docs say | Decision |
|---|-------|-----------|----------|----------|
| D1 | Mic SDK version | SDK 4.44+ / firmware 4.44.3+ | The guide says SDK 4.44 and firmware 4.44.3. The reference page says "SDK 4.9+". | Follow the guide (4.44 / 4.44.3), which matches the brief. The reference page looks stale. |
| D2 | Mic permission | not mentioned | `"WatchMicrophone"` must be in `pebble.usesPermissions` in `package.json`. This needs `manifestVersion` 2, the default since SDK 4.44. Never set `manifestVersion: 1`: the phone never grants the mic to v1 apps. The user may have to approve the permission in the Pebble phone app, and a start is refused while approval is pending. | Add the permission to `package.json`. Show a "permission" screen for both the pending and the denied case. |
| D3 | Start errors | ErrPermissionDenied, ErrUnavailable, ErrBusy | `MicCaptureStartResult` has `MicCaptureStartOk`, `…ErrBusy`, `…ErrNotForeground`, `…ErrInvalidArgs`, `…ErrWatchface`, `…ErrUnavailable`, `…ErrPermissionDenied`, `…ErrNoMemory`. Note the full `MicCaptureStartErr…` prefix. | Handle all of them (see 04 §6). `ErrNotForeground` matters most: it can happen at launch, and the app then waits for focus. |
| D4 | Stop reasons | "stops on focus loss" | `MicCaptureStopReason` = `FocusLost`, `Interrupted` (e.g. dictation), `PermissionRevoked`. `stopped` is called only when the app did not request the stop. | Restart after `FocusLost` and `Interrupted` when focus returns. Show the permission screen after `PermissionRevoked`. |
| D5 | Restart on focus | "in the stopped handler, restart capture when the app regains focus" | Focus is reported by `app_focus_service_subscribe_handlers(AppFocusHandlers)`, which has `will_focus` and `did_focus` (`void (*)(bool in_focus)`). Capture cannot be restarted from inside `stopped`, because at that point the app has no focus. | `stopped` only records "restart wanted". `did_focus(true)` calls `mic_capture_start`. |
| D6 | "Listening" banner | use `layer_get_mic_accessory_bounds` / unobstructed area | On emery a "Listening..." bar slides up from the bottom and shrinks after 3 s into a square in the bottom-left corner. It stays until the mic stops, and the app cannot cover it. The space is reserved through the unobstructed area (`layer_get_unobstructed_bounds`, `unobstructed_area_service_subscribe`). `bool layer_get_mic_accessory_bounds(const Layer*, GRect*)` gives the strip beside the square, about 160×38 px on emery. | Lay out from the unobstructed bounds. Draw the **peak readout** in the accessory strip when it is available. |
| D7 | AppMessage key IDs | names only (DB_X10, …) | SDK `messageKeys` get numbers at build time (`MESSAGE_KEY_*`). The PebbleKit Android guide says an Android app cannot know those numbers, so they must be **fixed explicitly** in `package.json` (object form `{ "NAME": n }`). | Fix numeric IDs in the protocol (03 §2). |
| D8 | PebbleKit Android 2 dictionary types | int / uint32 values | The README documents only `PebbleDictionaryItem` `Text` and `UInt8` as examples. Int16/Int32/UInt32 support is **not confirmed**. | ❓ Check the library source before Phase 3. Fallback: send all values as int32 or as a byte array. This does not affect Phase 1. |
| D9 | PebbleKit Android 2 ack | "ack every message" | `BasePebbleListenerService.onMessageReceived(...)` is `suspend` and **returns** `ReceiveResult`. Acking is done by the return value; there is no separate ack call (the old `PebbleKit.sendAckToPebble` is PebbleKit 1). DataLogging uses `onDataLogReceived(...)` → `ReceiveResult.Ack` / `Nack`. **Batches may be resent**, so storage must be idempotent. | Return `Ack` after storing. Make `samples` unique on (source, timestamp) and insert with IGNORE. |
| D10 | PebbleKit Android 2 compatibility | "confirm it works with the current Core Pebble app" | The README lists the "Pebble / Core app" (coredevices/mobileapp) **from 1.0.7.7** and microPebble from 1.0.0-alpha35. DataLogging was added in library 1.3.0. Latest release is 1.3.2. Coordinates: `io.rebble.pebblekit2:client:1.3.2`. | ✅ Compatible. Requires Core app ≥ 1.0.7.7 on the phone. The watch `package.json` must list the companion package under `pebble.companionApp.android.apps[]`. minSdk ❓ was not found; check it against our minSdk 29. |
| D11 | DataLogging capacity | "survives disconnects" | Roughly 640 KB is shared by **all** watchapps. When the spool is full, an app overwrites **its own oldest** data. | At 6 B/s, one hour is about 21.6 KB and 24 h about 518 KB. The mic is foreground-only, so real sessions are minutes to hours, which is fine. Recorded as a known limit (04 §8). |
| D12 | Docs path | "Microphone API" | The reference is under **User_Interface/Microphone**. `/Foundation/Microphone/` returns 404. | Note only. |
| D13 | Monorepo name | `pt2-decibel-meter/` | The existing repo is `PT2_NoiseLevel`. | Use the repo root as the monorepo (`watch/`, `android/`, `docs/`, `design/`). **Decided** (option A). |
| D14 | Exposure guidance | NIOSH 85 dBA / 8 h, 3 dB exchange rate | The Apple reference (input_docs) uses WHO-style limits: about 5.5 h at 80 dB, 1 h 45 min at 85 dB. NIOSH allows 8 h at 85 dBA. | Keep NIOSH as specified, and state in the UI which standard is used. Phase 2 item. |
| D15 | Threshold alert duration | "configurable duration" | Apple's default is a 3-minute average above the threshold. | Default to 3 min. Phase 2 item. |

## 2. Confirmed API names (✅)

**Microphone** (`User_Interface/Microphone`)
- `MicCaptureStartResult mic_capture_start(MicCaptureHandlers handlers, void *context)`. Both handlers are required.
- `void mic_capture_stop(void)`. Does not call `stopped`, and is safe to call when idle. `bool mic_capture_is_active(void)`.
- `struct MicCaptureHandlers { MicCaptureDataHandler data; MicCaptureStoppedHandler stopped; }`
- `typedef void (*MicCaptureDataHandler)(const int16_t *samples, size_t sample_count, void *context)`
- `typedef void (*MicCaptureStoppedHandler)(MicCaptureStopReason reason, void *context)`
- `MIC_CAPTURE_SAMPLE_RATE` = 16000. Mono int16, **320 samples (20 ms) per callback**, valid only during the callback. Runs on the app task, and slow consumers drop frames.
- Only foreground watchapps can capture. Watchfaces get `ErrWatchface`, and background workers cannot use the mic. Only one mic user at a time.
- Compile guard: `#if defined(PBL_MICROPHONE) && !defined(PBL_SDK_FROZEN)`. Supported on emery, flint and gabbro.
- `bool layer_get_mic_accessory_bounds(const Layer *layer, GRect *bounds_out)`
- Emulator: `pebble emu-mic` (tone, noise, file or live) and `pebble emu-permission WatchMicrophone --deny|--grant|--reset`. Requires pebble-tool ≥ 5.1.0.

**DataLogging**
- `DataLoggingSessionRef data_logging_create(uint32_t tag, DataLoggingItemType item_type, uint16_t item_length, bool resume)`
- `DATA_LOGGING_BYTE_ARRAY` with `item_length = 6` ✅
- `DataLoggingResult data_logging_log(ref, const void *data, uint32_t num_items)` returns `DATA_LOGGING_SUCCESS / BUSY / FULL / NOT_FOUND / CLOSED / INVALID_PARAMS / INTERNAL_ERR`
- `void data_logging_finish(ref)`. Data already logged is still delivered.

**AppMessage / Dictionary**
- `app_message_open(in, out)`, `app_message_register_inbox_received / inbox_dropped / outbox_sent / outbox_failed`, `app_message_outbox_begin`, `app_message_outbox_send`
- `dict_write_int(iter, key, const void*, width, is_signed)`, `dict_write_int16`, `dict_write_int32`, `dict_write_uint32`, `dict_find`
- `APP_MSG_OK` from send only means processing started. The result arrives in the sent or failed callback.

**Storage**: `persist_exists`, `persist_read_int` (returns 0 if unset), `persist_write_int`. Values are at most 256 B.

**Connection**: `bool connection_service_peek_pebble_app_connection(void)` ✅

**Unobstructed area**: `unobstructed_area_service_subscribe(UnobstructedAreaHandlers{will_change, change, did_change}, ctx)`, `layer_get_unobstructed_bounds`.

## 3. Not found in the docs (❓, checked from memory, to confirm)

- Emery hardware specs: these pages do not give them. Working assumption: **200×228 px, rectangular, 64-colour**, with four buttons (Back, Up, Select, Down). The layout scales from `layer_get_unobstructed_bounds` and does not hard-code sizes.
- Whether `log10f` / libm links in the Pebble SDK. The design avoids libm with an integer log (04 §4).
- Whether the Pebble SDK runs natively on **Windows**. It has historically been Linux/macOS only, so expect to use **WSL2** on this machine. Check during Phase 1 setup.
- How often DataLogging flushes to the phone. The docs do not say ("at the earliest convenience").
