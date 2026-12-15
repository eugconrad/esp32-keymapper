#include "disp.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "driver/gpio.h"
#include "driver/spi_master.h"
#include "esp_heap_caps.h"
#include "esp_lcd_panel_io.h"
#include "esp_lcd_panel_ops.h"
#include "esp_lcd_panel_vendor.h"
#include "esp_log.h"

#define LCD_W       240
#define LCD_H       135
#define STRIP_H     45
#define LCD_HOST    SPI2_HOST
#define PIN_MOSI    35
#define PIN_SCLK    36
#define PIN_CS      37
#define PIN_DC      34
#define PIN_RST     33
#define PIN_BL      38

static const char *TAG = "disp";

// RGB565 big-endian for SPI ST7789
#define RGB565_BE(r, g, b) ((uint16_t)(((((r) & 0xF8) | ((g) >> 5)) & 0xFF) | (((((g) & 0x1C) << 3) | ((b) >> 3)) << 8)))

#define C_BG        RGB565_BE(10, 12, 16)
#define C_CARD      RGB565_BE(20, 24, 33)
#define C_SCREEN    RGB565_BE(12, 15, 22)
#define C_BORDER    RGB565_BE(42, 52, 68)
#define C_KEY_BG    RGB565_BE(28, 34, 46)
#define C_KEY_EDGE  RGB565_BE(58, 70, 92)
#define C_FG        RGB565_BE(236, 242, 250)
#define C_DIM       RGB565_BE(118, 130, 150)
#define C_DARK_TXT  RGB565_BE(10, 14, 18)
#define C_CYAN      RGB565_BE(56, 200, 255)
#define C_GREEN     RGB565_BE(64, 225, 130)
#define C_GREEN_DIM RGB565_BE(26, 72, 48)
#define C_AMBER     RGB565_BE(255, 190, 55)
#define C_PURPLE    RGB565_BE(182, 115, 255)
#define C_RED       RGB565_BE(255, 85, 95)

// Minimal 5x7 ASCII font (0x20..0x5F)
static const uint8_t FONT5X7[64][5] = {
    {0x00,0x00,0x00,0x00,0x00}, // ' '
    {0x00,0x00,0x5F,0x00,0x00}, // '!'
    {0x00,0x07,0x00,0x07,0x00}, // '"'
    {0x14,0x7F,0x14,0x7F,0x14}, // '#'
    {0x24,0x2A,0x7F,0x2A,0x12}, // '$'
    {0x23,0x13,0x08,0x64,0x62}, // '%'
    {0x36,0x49,0x55,0x22,0x50}, // '&'
    {0x00,0x05,0x03,0x00,0x00}, // '''
    {0x00,0x1C,0x22,0x41,0x00}, // '('
    {0x00,0x41,0x22,0x1C,0x00}, // ')'
    {0x14,0x08,0x3E,0x08,0x14}, // '*'
    {0x08,0x08,0x3E,0x08,0x08}, // '+'
    {0x00,0x50,0x30,0x00,0x00}, // ','
    {0x08,0x08,0x08,0x08,0x08}, // '-'
    {0x00,0x60,0x60,0x00,0x00}, // '.'
    {0x20,0x10,0x08,0x04,0x02}, // '/'
    {0x3E,0x51,0x49,0x45,0x3E}, // '0'
    {0x00,0x42,0x7F,0x40,0x00}, // '1'
    {0x42,0x61,0x51,0x49,0x46}, // '2'
    {0x21,0x41,0x45,0x4B,0x31}, // '3'
    {0x18,0x14,0x12,0x7F,0x10}, // '4'
    {0x27,0x45,0x45,0x45,0x39}, // '5'
    {0x3C,0x4A,0x49,0x49,0x30}, // '6'
    {0x01,0x71,0x09,0x05,0x03}, // '7'
    {0x36,0x49,0x49,0x49,0x36}, // '8'
    {0x06,0x49,0x49,0x29,0x1E}, // '9'
    {0x00,0x36,0x36,0x00,0x00}, // ':'
    {0x00,0x56,0x36,0x00,0x00}, // ';'
    {0x08,0x14,0x22,0x41,0x00}, // '<'
    {0x14,0x14,0x14,0x14,0x14}, // '='
    {0x00,0x41,0x22,0x14,0x08}, // '>'
    {0x02,0x01,0x51,0x09,0x06}, // '?'
    {0x32,0x49,0x79,0x41,0x3E}, // '@'
    {0x7E,0x11,0x11,0x11,0x7E}, // 'A'
    {0x7F,0x49,0x49,0x49,0x36}, // 'B'
    {0x3E,0x41,0x41,0x41,0x22}, // 'C'
    {0x7F,0x41,0x41,0x22,0x1C}, // 'D'
    {0x7F,0x49,0x49,0x49,0x41}, // 'E'
    {0x7F,0x09,0x09,0x09,0x01}, // 'F'
    {0x3E,0x41,0x49,0x49,0x7A}, // 'G'
    {0x7F,0x08,0x08,0x08,0x7F}, // 'H'
    {0x00,0x41,0x7F,0x41,0x00}, // 'I'
    {0x20,0x40,0x41,0x3F,0x01}, // 'J'
    {0x7F,0x08,0x14,0x22,0x41}, // 'K'
    {0x7F,0x40,0x40,0x40,0x40}, // 'L'
    {0x7F,0x02,0x0C,0x02,0x7F}, // 'M'
    {0x7F,0x04,0x08,0x10,0x7F}, // 'N'
    {0x3E,0x41,0x41,0x41,0x3E}, // 'O'
    {0x7F,0x09,0x09,0x09,0x06}, // 'P'
    {0x3E,0x41,0x51,0x21,0x5E}, // 'Q'
    {0x7F,0x09,0x19,0x29,0x46}, // 'R'
    {0x46,0x49,0x49,0x49,0x31}, // 'S'
    {0x01,0x01,0x7F,0x01,0x01}, // 'T'
    {0x3F,0x40,0x40,0x40,0x3F}, // 'U'
    {0x1F,0x20,0x40,0x20,0x1F}, // 'V'
    {0x3F,0x40,0x38,0x40,0x3F}, // 'W'
    {0x63,0x14,0x08,0x14,0x63}, // 'X'
    {0x07,0x08,0x70,0x08,0x07}, // 'Y'
    {0x61,0x51,0x49,0x45,0x43}, // 'Z'
    {0x00,0x7F,0x41,0x41,0x00}, // '['
    {0x02,0x04,0x08,0x10,0x20}, // '\'
    {0x00,0x41,0x41,0x7F,0x00}, // ']'
    {0x04,0x02,0x01,0x02,0x04}, // '^'
    {0x40,0x40,0x40,0x40,0x40}, // '_'
};

static esp_lcd_panel_handle_t panel;
static uint16_t *fb;
static disp_poll_fn poll_stats;

static inline void px(int x, int y, uint16_t c)
{
    if ((unsigned)x < LCD_W && (unsigned)y < LCD_H) fb[y * LCD_W + x] = c;
}

static void fill_rect(int x, int y, int w, int h, uint16_t c)
{
    int x0 = x < 0 ? 0 : x, y0 = y < 0 ? 0 : y;
    int x1 = x + w > LCD_W ? LCD_W : x + w;
    int y1 = y + h > LCD_H ? LCD_H : y + h;
    for (int yy = y0; yy < y1; yy++) {
        uint16_t *row = &fb[yy * LCD_W];
        for (int xx = x0; xx < x1; xx++) row[xx] = c;
    }
}

static void draw_rect(int x, int y, int w, int h, uint16_t c)
{
    fill_rect(x, y, w, 1, c);
    fill_rect(x, y + h - 1, w, 1, c);
    fill_rect(x, y, 1, h, c);
    fill_rect(x + w - 1, y, 1, h, c);
}

static void fill_rrect(int x, int y, int w, int h, uint16_t c)
{
    if (w < 4 || h < 4) { fill_rect(x, y, w, h, c); return; }
    fill_rect(x + 1, y, w - 2, 1, c);
    fill_rect(x, y + 1, w, h - 2, c);
    fill_rect(x + 1, y + h - 1, w - 2, 1, c);
}

static void draw_rrect(int x, int y, int w, int h, uint16_t c)
{
    if (w < 4 || h < 4) { draw_rect(x, y, w, h, c); return; }
    fill_rect(x + 1, y, w - 2, 1, c);
    fill_rect(x + 1, y + h - 1, w - 2, 1, c);
    fill_rect(x, y + 1, 1, h - 2, c);
    fill_rect(x + w - 1, y + 1, 1, h - 2, c);
}

static void fill_circle(int cx, int cy, int r, uint16_t c)
{
    for (int dy = -r; dy <= r; dy++) {
        for (int dx = -r; dx <= r; dx++) {
            if (dx * dx + dy * dy <= r * r) px(cx + dx, cy + dy, c);
        }
    }
}

static void draw_circle(int cx, int cy, int r, uint16_t c)
{
    int x = r, y = 0, err = 1 - r;
    while (x >= y) {
        px(cx + x, cy + y, c); px(cx + y, cy + x, c);
        px(cx - y, cy + x, c); px(cx - x, cy + y, c);
        px(cx - x, cy - y, c); px(cx - y, cy - x, c);
        px(cx + y, cy - x, c); px(cx + x, cy - y, c);
        y++;
        if (err < 0) err += 2 * y + 1;
        else { x--; err += 2 * (y - x) + 1; }
    }
}

static void draw_text(int x, int y, const char *s, uint16_t fg)
{
    for (; *s; s++, x += 6) {
        unsigned char ch = (unsigned char)*s;
        if (ch >= 'a' && ch <= 'z') ch -= 32;
        if (ch < 0x20 || ch > 0x5F) ch = '?';
        const uint8_t *g = FONT5X7[ch - 0x20];
        for (int gx = 0; gx < 5; gx++) {
            uint8_t bits = g[gx];
            for (int gy = 0; gy < 7; gy++) {
                if (bits & (1 << gy)) px(x + gx, y + gy, fg);
            }
        }
    }
}

static void draw_text_center(int cx, int cy, const char *s, uint16_t fg)
{
    int len = (int)strlen(s);
    int w = len > 0 ? len * 6 - 1 : 0;
    draw_text(cx - w / 2, cy - 3, s, fg);
}

static bool key_down(const disp_stats_t *s, uint8_t code)
{
    for (int i = 0; i < 6; i++) if (s->keys[i] == code) return true;
    return false;
}

static void hid_key_name(uint8_t c, char *out, size_t cap)
{
    if (c >= 0x04 && c <= 0x1D) { snprintf(out, cap, "%c", 'A' + (c - 0x04)); return; }
    if (c >= 0x1E && c <= 0x26) { snprintf(out, cap, "%c", '1' + (c - 0x1E)); return; }
    if (c == 0x27) { snprintf(out, cap, "0"); return; }
    if (c >= 0x3A && c <= 0x45) { snprintf(out, cap, "F%u", (unsigned)(c - 0x39)); return; }
    switch (c) {
        case 0x28: snprintf(out, cap, "ENT"); break;
        case 0x29: snprintf(out, cap, "ESC"); break;
        case 0x2A: snprintf(out, cap, "BSP"); break;
        case 0x2B: snprintf(out, cap, "TAB"); break;
        case 0x2C: snprintf(out, cap, "SPC"); break;
        case 0x2D: snprintf(out, cap, "-"); break;
        case 0x2E: snprintf(out, cap, "="); break;
        case 0x2F: snprintf(out, cap, "["); break;
        case 0x30: snprintf(out, cap, "]"); break;
        case 0x35: snprintf(out, cap, "`"); break;
        case 0x4F: snprintf(out, cap, "RT"); break;
        case 0x50: snprintf(out, cap, "LF"); break;
        case 0x51: snprintf(out, cap, "DN"); break;
        case 0x52: snprintf(out, cap, "UP"); break;
        default:   snprintf(out, cap, "%02X", c); break;
    }
}

static void draw_keycap(int x, int y, int w, int h, const char *label, bool active, uint16_t on_col)
{
    fill_rrect(x, y, w, h, active ? on_col : C_KEY_BG);
    draw_rrect(x, y, w, h, active ? on_col : C_KEY_EDGE);
    draw_text_center(x + w / 2, y + h / 2, label, active ? C_DARK_TXT : C_DIM);
}

static void draw_status_dot(int x, int y, const char *label, bool ok, uint16_t ok_col)
{
    fill_circle(x + 3, y + 3, 2, ok ? ok_col : C_BORDER);
    draw_text(x + 8, y, label, ok ? C_FG : C_DIM);
}

static void render_frame(const disp_stats_t *s, float mdx, float mdy)
{
    for (int i = 0; i < LCD_W * LCD_H; i++) fb[i] = C_BG;

    // 1. Top status bar (0..19)
    fill_rect(0, 0, LCD_W, 19, C_CARD);
    fill_rect(0, 19, LCD_W, 1, C_BORDER);
    draw_status_dot(6, 6, "PC", s->link_up, C_GREEN);
    draw_status_dot(32, 6, "USB", s->usb_mounted, s->usb_ios ? C_CYAN : C_GREEN);
    draw_status_dot(64, 6, "APP", s->app_active, C_CYAN);

    const char *mode = s->edit_mode ? "EDIT" : s->cursor_active ? "CUR" : s->game_mode ? "GAME" : "IDLE";
    uint16_t mode_col = s->edit_mode ? C_AMBER : s->cursor_active ? C_CYAN : s->game_mode ? C_GREEN : C_DIM;
    fill_rrect(152, 3, 38, 13, mode_col);
    draw_text_center(171, 9, mode, C_DARK_TXT);

    int touches = 0;
    for (int i = 0; i < DISP_TOUCHES; i++) if (s->touch[i].down) touches++;
    char tbuf[16];
    snprintf(tbuf, sizeof tbuf, "%dT", touches);
    fill_rrect(195, 3, 39, 13, touches > 0 ? C_KEY_BG : C_BG);
    draw_rrect(195, 3, 39, 13, touches > 0 ? C_PURPLE : C_BORDER);
    draw_text_center(214, 9, tbuf, touches > 0 ? C_FG : C_DIM);

    // 2. Left card: Touch Map + Mouse Radar (x=4..122, y=23..131)
    fill_rrect(4, 23, 118, 108, C_CARD);
    draw_rrect(4, 23, 118, 108, C_BORDER);

    const int sx = 9, sy = 28, sw = 108, sh = 61;
    fill_rrect(sx, sy, sw, sh, C_SCREEN);
    draw_rrect(sx, sy, sw, sh, C_KEY_EDGE);

    if (s->joy_on && s->joy_r > 0) {
        int jcx = sx + (int)(s->joy_x * (sw - 1));
        int jcy = sy + (int)(s->joy_y * (sh - 1));
        int jr = (int)(s->joy_r * sh);
        if (jr < 4) jr = 4;
        draw_circle(jcx, jcy, jr, C_GREEN_DIM);
    }
    if (s->look_on) {
        int lx = sx + (int)(s->look_x * sw);
        int ly = sy + (int)(s->look_y * sh);
        int lw = (int)(s->look_w * sw);
        int lh = (int)(s->look_h * sh);
        if (lw > 2 && lh > 2) draw_rect(lx, ly, lw, lh, C_BORDER);
    }

    for (int i = 0; i < DISP_TOUCHES; i++) {
        if (!s->touch[i].down) continue;
        int tx = sx + (int)(s->touch[i].x * (sw - 1));
        int ty = sy + (int)(s->touch[i].y * (sh - 1));
        uint16_t tc = (i == 0) ? C_GREEN : (i <= 2) ? C_CYAN : C_PURPLE;
        fill_circle(tx, ty, (i <= 2) ? 3 : 2, tc);
        px(tx, ty, C_FG);
    }

    if (s->cursor_active) {
        int cx = sx + (int)(s->cursor_x * (sw - 1));
        int cy = sy + (int)(s->cursor_y * (sh - 1));
        fill_rect(cx - 3, cy, 7, 1, C_CYAN);
        fill_rect(cx, cy - 3, 1, 7, C_CYAN);
    }

    // Mouse radar + LMB/RMB/MID (y=94..126)
    const int rcx = 22, rcy = 110, rr = 11;
    fill_circle(rcx, rcy, rr, C_SCREEN);
    draw_circle(rcx, rcy, rr, C_KEY_EDGE);
    px(rcx, rcy, C_BORDER);
    float mag = hypotf(mdx, mdy);
    float mx = mdx, my = mdy;
    if (mag > 8.f) { mx = mx * 8.f / mag; my = my * 8.f / mag; }
    fill_circle(rcx + (int)lroundf(mx), rcy + (int)lroundf(my), 2, mag > 0.5f ? C_CYAN : C_DIM);

    draw_keycap(39, 101, 24, 18, "LMB", (s->mouse_buttons & 1) != 0, C_CYAN);
    draw_keycap(66, 101, 24, 18, "RMB", (s->mouse_buttons & 2) != 0, C_AMBER);
    draw_keycap(93, 101, 24, 18, "MID", (s->mouse_buttons & 4) != 0, C_PURPLE);

    // 3. Right card: Live Keys (x=126..236, y=23..131)
    fill_rrect(126, 23, 110, 108, C_CARD);
    draw_rrect(126, 23, 110, 108, C_BORDER);

    // Tactile Q W E / A S D + SHF / SPC cluster
    draw_keycap(131, 28, 19, 18, "Q", key_down(s, 0x14), C_CYAN);
    draw_keycap(152, 28, 19, 18, "W", key_down(s, 0x1A), C_GREEN);
    draw_keycap(173, 28, 19, 18, "E", key_down(s, 0x08), C_CYAN);
    draw_keycap(196, 28, 35, 18, "SHF", (s->mods & 0x22) != 0, C_AMBER);

    draw_keycap(134, 49, 19, 18, "A", key_down(s, 0x04), C_GREEN);
    draw_keycap(155, 49, 19, 18, "S", key_down(s, 0x16), C_GREEN);
    draw_keycap(176, 49, 19, 18, "D", key_down(s, 0x07), C_GREEN);
    draw_keycap(198, 49, 33, 18, "SPC", key_down(s, 0x2C), C_PURPLE);

    // Live pressed keys feed (y=73..126)
    fill_rect(131, 72, 100, 1, C_BORDER);
    draw_text(132, 77, "ACTIVE KEYS", C_DIM);

    int bx = 132, by = 88;
    int shown = 0;
    if (s->mods & 0x11) {
        draw_keycap(bx, by, 26, 16, "CTL", true, C_AMBER);
        bx += 29; shown++;
    }
    if (s->mods & 0x44) {
        draw_keycap(bx, by, 26, 16, "ALT", true, C_AMBER);
        bx += 29; shown++;
    }
    for (int i = 0; i < 6; i++) {
        uint8_t c = s->keys[i];
        if (!c || c == 0x14 || c == 0x1A || c == 0x08 || c == 0x04 || c == 0x16 || c == 0x07 || c == 0x2C) continue;
        char kname[8];
        hid_key_name(c, kname, sizeof kname);
        int kw = (int)strlen(kname) * 6 + 8;
        if (kw < 18) kw = 18;
        if (bx + kw > 232) { bx = 132; by += 19; }
        if (by + 16 > 128) break;
        draw_keycap(bx, by, kw, 16, kname, true, C_CYAN);
        bx += kw + 3;
        shown++;
    }
    if (!shown) {
        bool any_cluster = key_down(s, 0x14) || key_down(s, 0x1A) || key_down(s, 0x08) ||
                           key_down(s, 0x04) || key_down(s, 0x16) || key_down(s, 0x07) ||
                           key_down(s, 0x2C) || (s->mods & 0x22) || s->mouse_buttons;
        draw_text(132, 92, any_cluster ? "MOVING" : "READY", any_cluster ? C_GREEN : C_DIM);
    }
}

static void backlight_on(void)
{
    gpio_reset_pin(PIN_BL);
    gpio_set_direction(PIN_BL, GPIO_MODE_OUTPUT);
    gpio_set_level(PIN_BL, 1);
}

static bool lcd_init(void)
{
    fb = heap_caps_malloc(LCD_W * LCD_H * sizeof(uint16_t), MALLOC_CAP_DMA);
    if (!fb) fb = malloc(LCD_W * LCD_H * sizeof(uint16_t));
    if (!fb) return false;

    const spi_bus_config_t bus = {
        .mosi_io_num = PIN_MOSI,
        .miso_io_num = -1,
        .sclk_io_num = PIN_SCLK,
        .quadwp_io_num = -1,
        .quadhd_io_num = -1,
        .max_transfer_sz = LCD_W * STRIP_H * sizeof(uint16_t) + 8,
    };
    if (spi_bus_initialize(LCD_HOST, &bus, SPI_DMA_CH_AUTO) != ESP_OK) return false;

    esp_lcd_panel_io_handle_t io = NULL;
    const esp_lcd_panel_io_spi_config_t io_cfg = {
        .dc_gpio_num = PIN_DC,
        .cs_gpio_num = PIN_CS,
        .pclk_hz = 26 * 1000 * 1000,
        .lcd_cmd_bits = 8,
        .lcd_param_bits = 8,
        .spi_mode = 0,
        .trans_queue_depth = 4,
    };
    if (esp_lcd_new_panel_io_spi((esp_lcd_spi_bus_handle_t)LCD_HOST, &io_cfg, &io) != ESP_OK) return false;

    const esp_lcd_panel_dev_config_t p_cfg = {
        .reset_gpio_num = PIN_RST,
        .rgb_ele_order = LCD_RGB_ELEMENT_ORDER_RGB,
        .bits_per_pixel = 16,
    };
    if (esp_lcd_new_panel_st7789(io, &p_cfg, &panel) != ESP_OK) return false;

    esp_lcd_panel_reset(panel);
    esp_lcd_panel_init(panel);
    esp_lcd_panel_invert_color(panel, true);
    esp_lcd_panel_swap_xy(panel, true);
    esp_lcd_panel_mirror(panel, true, false);
    esp_lcd_panel_set_gap(panel, 40, 53);
    esp_lcd_panel_disp_on_off(panel, true);
    return true;
}

static void disp_task(void *arg)
{
    backlight_on();
    if (!lcd_init()) {
        ESP_LOGW(TAG, "LCD init failed");
        vTaskDelete(NULL);
        return;
    }

    disp_stats_t s = {0};
    float mdx = 0, mdy = 0;
    for (;;) {
        if (poll_stats) poll_stats(&s);
        mdx = mdx * 0.45f + s.mouse_dx * 0.35f;
        mdy = mdy * 0.45f + s.mouse_dy * 0.35f;
        render_frame(&s, mdx, mdy);

        for (int y = 0; y < LCD_H; y += STRIP_H) {
            esp_lcd_panel_draw_bitmap(panel, 0, y, LCD_W, y + STRIP_H, &fb[y * LCD_W]);
        }
        vTaskDelay(pdMS_TO_TICKS(33));
    }
}

void disp_start(disp_poll_fn poll_cb)
{
    poll_stats = poll_cb;
    xTaskCreatePinnedToCore(disp_task, "disp", 4096, NULL, 2, NULL, 0);
}
