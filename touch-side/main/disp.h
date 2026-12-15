#pragma once
#include <stdbool.h>
#include <stdint.h>

#define DISP_TOUCHES 10

typedef struct {
    bool link_up;
    bool usb_mounted;
    bool usb_ios;
    bool app_active;
    bool edit_mode;
    bool game_mode;
    bool cursor_active;
    float cursor_x, cursor_y;
    uint8_t mods;
    uint8_t mouse_buttons;
    uint8_t keys[6];
    int32_t mouse_dx, mouse_dy;
    uint32_t touch_hz;
    struct {
        bool down;
        float x, y;
    } touch[DISP_TOUCHES];
    bool joy_on;
    float joy_x, joy_y, joy_r;
    bool look_on;
    float look_x, look_y, look_w, look_h;
} disp_stats_t;

typedef void (*disp_poll_fn)(disp_stats_t *out);

void disp_start(disp_poll_fn poll_cb);
