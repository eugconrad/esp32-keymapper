#pragma once
#include <stdbool.h>
#include <stdint.h>

typedef struct {
    bool usb_mounted;
    bool usb_ios;
    bool app_active;
    int8_t active_src;
    uint8_t flags;
    uint32_t rx_bytes;
    uint32_t rx_frames;
    uint32_t crc_errors;
    uint32_t touch_hz;
    uint8_t last_rx[5];
} disp_stats_t;

typedef void (*disp_poll_fn)(disp_stats_t *out);

void disp_start(disp_poll_fn poll_cb);
