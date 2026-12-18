# Watch↔phone protocol

Single source of truth for the protocol between the watch app (`watch/`, project `noise_pt2`) and the Android app (`android/`, `io.github.nanne118.noise_android`). Change this file first, then both apps.

Protocol version: **1**

Watch app UUID: `4f73ee5b-0f05-400a-9426-d441cfb43a85` (in `watch/package.json`; the phone needs it to receive messages and data logs).


## 1. Units and conventions
- `*_X10` values are decibels × 10, signed. Example: `725` = 72.5 dB, `-15` = −1.5 dB.
- Watch levels are **relative dB**: dBFS + calibration offset. They are Z-weighted (unweighted) and **not** A-weighted.
- `TS` is unix time in seconds, UTC (`time()` on the watch), and marks the **start** of the 1-second interval.
- Byte order is little-endian (ARM).

## 2. AppMessage keys

Numeric IDs are fixed explicitly in `watch/package.json` (`pebble.messageKeys` as an object). The Android app has no other way to know them (SDK-assigned keys start at 10000 and are not visible to Android).

| Key | ID | Direction | Type on the wire | Meaning |
|-----|----|-----------|------------------|---------|
| `DB_X10` | 1 | watch → phone | int16 | 1 s Leq for interval `TS`, calibrated (dB × 10) |
| `PEAK_X10` | 2 | watch → phone | int16 | Peak: max smoothed level (0.5 s) over about the last minute, or since a reset in that time (dB × 10). Until watch build 26: since the last reset |
| `TS` | 3 | watch → phone | uint32 | Interval start, unix seconds UTC |
| `THRESHOLD_X10` | 10 | **both ways** | int16 | "Loud" threshold (dB × 10). Default 800. Can be changed on the watch (action menu) or the phone |
| `CAL_OFFSET_X10` | 11 | **both ways** | int16 | Offset added to dBFS (dB × 10). Default 1200. From the watch: the offset it uses now |
| `ALERT_ENABLED` | 12 | **both ways** | uint8 | Watch vibration alert, 0 = off, 1 = on. Default 1 |
| `ALERT_MINUTES` | 13 | reserved | uint8 | Alert averaging duration (roadmap R15). The watch uses a fixed 3 min for now |
| `CALIBRATED` | 14 | **both ways** | uint8 | From the watch, always with `CAL_OFFSET_X10`: 1 = an offset was received, 0 = the default is in use. From the phone: 0 = forget the calibration and go back to the default, 1 = change nothing, only report (the phone asks this when its screen opens, as it may have missed the report at start) |

Rules:
- Watch → phone: one message per second with `DB_X10`, `PEAK_X10` and `TS` together, sent **only when** `connection_service_peek_pebble_app_connection()` is true and no message is in flight. If the outbox is busy or the send fails, that value is dropped (latest wins). The DataLog copy is the record.
- Watch → phone settings: when the user changes `THRESHOLD_X10` or `ALERT_ENABLED` on the watch, the watch sends a message with only those keys (no `TS`). Send is retried on outbox free or reconnect until it is acked. The phone stores the value as its own setting.
- Conflicts: last write wins. When the watch app opens, the phone pushes its settings (Phase 3, `onAppOpened`), unless the watch has an unsent change, which it sends first.
- Calibration: only the phone changes it, and the watch confirms. The watch sends `CAL_OFFSET_X10` + `CALIBRATED` when its app opens and after every message that holds either key, also when it ignored an out-of-range value. The phone shows what the watch reports, never what it sent. Like settings, the report is retried until acked, but it is not kept after the app closes (it is sent at the next start anyway).
- Phone → watch: a message may hold any subset of the setting keys. The watch checks ranges (threshold 30.0–130.0 dB, offset 0.0–200.0 dB), saves with `persist_write_int`, and applies the change immediately. Out-of-range values are ignored.
- Ack: the phone acks every watch message (PebbleKit Android 2: return `ReceiveResult.Ack` from `onMessageReceived`).
- Width note: PebbleKit Android 2 can send every integer width. Everything it receives arrives as `Int32` or `UInt32`, whatever the watch wrote, so the phone must accept both (checked in the 1.3.2 source, 2026-12-18).

## 3. DataLogging

| Field | Value |
|---|---|
| Tag | `0xDB01` |
| Item type | `DATA_LOGGING_BYTE_ARRAY` |
| Item length | 6 bytes |
| Session | created at app start with `resume = true` and finished at app exit, so every app launch normally starts a new session (resume only matters after a crash) |
| Rate | 1 item per second while measuring. No items while the mic is stopped (gaps are real gaps) |

Item layout (packed, little-endian):

```c
typedef struct __attribute__((packed)) {
  uint32_t timestamp;   // unix seconds UTC, interval start
  int16_t  db_x10;      // 1 s Leq, calibrated, dB × 10
} DbLogItem;            // sizeof == 6
```

Phone handling: parse `data.size / 6` items and insert each as `(source='watch', timestamp, db_x10)` with `INSERT OR IGNORE`. Live messages are stored the same way, so the graph does not have to wait for the log; both copies of a second have the same timestamp and value, so one is dropped. Return `Ack` only after the DB transaction commits, and `Nack` if it fails.

Calibration semantics: `db_x10` uses the offset that was **active on the watch at that time**. If the offset changes later, old values are not changed.

## 4. Persistent storage keys (watch)

| persist key | Content |
|---|---|
| 1 | `THRESHOLD_X10` (int32) |
| 2 | `CAL_OFFSET_X10` (int32). Its **absence** means "uncalibrated" |
| 3 | storage schema version (int32, = 1) |
| 4 | `ALERT_ENABLED` (bool) |
| 5 | dirty-for-phone flags (int32 bitmask: bit0 threshold, bit1 alert), so an unsent change survives an app restart |

## 5. Capacity notes
- DataLogging spool: about 640 KB shared by all apps. Our app writes 6 B/s, about 21.6 KB per hour of measuring.
- AppMessage buffers: inbox 64 B and outbox 64 B are enough (3 int tuples ≈ 1 + 3×7 + 2+2+4 = 30 B; all settings together 35 B).
