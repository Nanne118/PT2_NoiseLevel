#pragma once
// Watch -> phone: DataLogging (durable record) and AppMessage (best-effort live view + settings).
// Phone -> watch: settings via the AppMessage inbox. See docs/protocol.md.
#include <pebble.h>

#define UPLINK_DATALOG_TAG 0xDB01

void uplink_init(void);
void uplink_deinit(void);

// One completed second: always logged; sent live if the phone is connected and the outbox is free.
void uplink_second(uint32_t ts, int16_t db_x10, int16_t peak_x10);

// Try to send settings changed on the watch (called on change and on reconnect).
void uplink_kick(void);

// Number of DataLogging items that could not be logged (for diagnostics).
uint32_t uplink_log_errors(void);
