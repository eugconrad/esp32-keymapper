#include "disp.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "freertos/FreeRTOS.h"
#include "freertos/task.h"
#include "driver/gpio.h"
#include "driver/ledc.h"
#include "driver/spi_master.h"
#include "esp_lcd_panel_io.h"
#include "esp_lcd_panel_ops.h"
#include "esp_lcd_panel_vendor.h"
#include "esp_log.h"

#define LCD_W       240
#define LCD_H       135
#define LCD_HOST    SPI2_HOST
#define PIN_MOSI    35
#define PIN_SCLK    36
#define PIN_CS      37
#define PIN_DC      34
#define PIN_RST     33
#define PIN_BL      38

#define CELL_W      12
#define CELL_H      18
#define COLS        (LCD_W / CELL_W)

static const char *TAG = "disp";

// RGB565 in big-endian byte order for SPI LCD
#define RGB565_BE(r, g, b) ((uint16_t)(((((r) & 0xF8) | ((g) >> 5)) & 0xFF) | (((((g) & 0x1C) << 3) | ((b) >> 3)) << 8)))
#define C_BG        RGB565_BE(12, 14, 18)
#define C_FG        RGB565_BE(235, 240, 245)
#define C_CYAN      RGB565_BE(80, 210, 255)
#define C_GREEN     RGB565_BE(80, 230, 120)
#define C_YELLOW    RGB565_BE(255, 200, 60)
#define C_RED       RGB565_BE(255, 90, 90)
#define C_DIM       RGB565_BE(130, 140, 155)

// Minimal 5x7 ASCII font (0x20..0x5F: space through '_')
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
static uint16_t *row_buf;
static disp_poll_fn poll_stats;

static void draw_line(int row_idx, const char *text, uint16_t fg)
{
    const int y0 = 4 + row_idx * CELL_H;
    if (y0 + CELL_H > LCD_H) return;
    for (int i = 0; i < LCD_W * CELL_H; i++) row_buf[i] = C_BG;

    for (int col = 0; col < COLS && text[col]; col++) {
        unsigned char ch = (unsigned char)text[col];
        if (ch >= 'a' && ch <= 'z') ch -= 32;
        if (ch < 0x20 || ch > 0x5F) ch = '?';
        const uint8_t *glyph = FONT5X7[ch - 0x20];
        const int x0 = col * CELL_W;
        for (int gx = 0; gx < 5; gx++) {
            uint8_t bits = glyph[gx];
            for (int gy = 0; gy < 7; gy++) {
                if (!(bits & (1 << gy))) continue;
                int px = x0 + gx * 2;
                int py = 2 + gy * 2;
                row_buf[py * LCD_W + px] = fg;
                row_buf[py * LCD_W + px + 1] = fg;
                row_buf[(py + 1) * LCD_W + px] = fg;
                row_buf[(py + 1) * LCD_W + px + 1] = fg;
            }
        }
    }
    esp_lcd_panel_draw_bitmap(panel, 0, y0, LCD_W, y0 + CELL_H, row_buf);
    vTaskDelay(pdMS_TO_TICKS(5));
}

static void backlight_on(void)
{
    gpio_reset_pin(PIN_BL);
    gpio_set_direction(PIN_BL, GPIO_MODE_OUTPUT);
    gpio_set_level(PIN_BL, 1);
}

static bool lcd_init(void)
{
    row_buf = malloc(LCD_W * CELL_H * sizeof(uint16_t));
    if (!row_buf) return false;

    const spi_bus_config_t bus = {
        .mosi_io_num = PIN_MOSI,
        .miso_io_num = -1,
        .sclk_io_num = PIN_SCLK,
        .quadwp_io_num = -1,
        .quadhd_io_num = -1,
        .max_transfer_sz = LCD_W * CELL_H * sizeof(uint16_t) + 8,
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

    // Clear full screen
    for (int y = 0; y < LCD_H; y += CELL_H) {
        int h = (y + CELL_H <= LCD_H) ? CELL_H : (LCD_H - y);
        for (int i = 0; i < LCD_W * h; i++) row_buf[i] = C_BG;
        esp_lcd_panel_draw_bitmap(panel, 0, y, LCD_W, y + h, row_buf);
        vTaskDelay(pdMS_TO_TICKS(5));
    }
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

    char line[32];
    disp_stats_t s = {0};
    for (;;) {
        if (poll_stats) poll_stats(&s);

        draw_line(0, "CARDPUTER KEYMAPPER", C_CYAN);

        snprintf(line, sizeof line, "USB:%-7s MODE:%s",
                 s.usb_mounted ? "MOUNTED" : "WAIT",
                 s.usb_ios ? "IOS" : "AND");
        draw_line(1, line, s.usb_mounted ? C_GREEN : C_YELLOW);

        snprintf(line, sizeof line, "UART:%-4s S:%d F:%02X",
                 (s.flags & 1) ? "OK" : "NONE", (int)s.active_src, s.flags);
        draw_line(2, line, (s.flags & 1) ? C_GREEN : C_RED);

        snprintf(line, sizeof line, "IN:%s %s  APP:%s",
                 (s.flags & 2) ? "KB" : "--",
                 (s.flags & 4) ? "MS" : "--",
                 s.app_active ? "ON" : "OFF");
        draw_line(3, line, C_FG);

        snprintf(line, sizeof line, "RX:%lu  FR:%lu",
                 (unsigned long)s.rx_bytes, (unsigned long)s.rx_frames);
        draw_line(4, line, s.rx_frames ? C_GREEN : (s.rx_bytes ? C_YELLOW : C_DIM));

        snprintf(line, sizeof line, "HEX:%02X %02X %02X %02X %02X",
                 s.last_rx[0], s.last_rx[1], s.last_rx[2], s.last_rx[3], s.last_rx[4]);
        draw_line(5, line, C_FG);

        snprintf(line, sizeof line, "CRC:%-5lu TCH:%lu/s",
                 (unsigned long)s.crc_errors, (unsigned long)s.touch_hz);
        draw_line(6, line, s.crc_errors ? C_RED : C_FG);

        vTaskDelay(pdMS_TO_TICKS(300));
    }
}

void disp_start(disp_poll_fn poll_cb)
{
    poll_stats = poll_cb;
    xTaskCreatePinnedToCore(disp_task, "disp", 4096, NULL, 2, NULL, 0);
}
