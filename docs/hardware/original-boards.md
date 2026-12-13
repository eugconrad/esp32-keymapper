# 原設計的硬體假設（S3-A／S3-B）

這份文件列出韌體「理所當然」用到的每一項硬體資源，作為移植到 Cardputer 的對照基準。

## 1. S3-B（`touch-side`）

### GPIO

| GPIO | 用途 | 出處 | 備註 |
|---:|---|---|---|
| 17 | UART1 TX → S3-A RX | `touch-side/main/main.c:610` | 2 Mbps |
| 18 | UART1 RX ← S3-A TX | 同上 | 2 Mbps |
| 43 | UART0 TX（預設） | `main.c:613`（`UART_PIN_NO_CHANGE`） | COM 口、日誌、`#KM` 狀態行 |
| 44 | UART0 RX（預設） | 同上 | 接收 `#KMSET` 等文字指令 |
| 0 | BOOT 鍵 | `web.c:31,414` | 按一下開／關 Wi-Fi 熱點 |
| 38 | RGB LED（RMT） | `web.c:33,295` | DevKitC-1 v1.1 |
| 48 | RGB LED（RMT） | 同上 | DevKitC-1 v1.0；兩個都驅動 |
| 19/20 | USB D-/D+ | 硬體固定 | TinyUSB 裝置 |

除此之外沒有任何 GPIO 被使用：沒有 LCD、沒有 SD、沒有音訊。

### Flash 與分區

| 項目 | 值 | 出處 |
|---|---|---|
| Flash | 16 MB（`CONFIG_ESPTOOLPY_FLASHSIZE_16MB`） | `touch-side/sdkconfig.defaults` |
| 分區表 | 自訂，`nvs 0x9000/0x6000`、`phy_init 0xf000/0x1000`、`factory 0x10000/0x300000` | `partitions.csv` |
| App 上限 | 3 MB | 同上 |
| TinyUSB | HID ×2、Vendor ×1 | `sdkconfig.defaults` |

### 其他假設

- 板上有 USB-UART 橋接晶片接 UART0，電腦才能用「COM 口」模式。
  [D] `README.md`「Windows 版」
- 板上有 BOOT 鍵（GPIO0）與至少一顆 WS2812（38 或 48）。
- 不需要 PSRAM：原始碼中沒有任何 `SPIRAM`／`heap_caps_malloc` 的使用。
- 240 MHz、FreeRTOS 1000 Hz、效能最佳化。[S] `sdkconfig.defaults`

## 2. S3-A（`input-side`）

| 項目 | 值 | 出處 |
|---|---|---|
| UART | UART1，TX 17 / RX 18，2 Mbps | `input-side/main/main.c:23-25,316` |
| USB | Host，需 5V 對外供電 | `main.c:210-215` |
| 硬體修改 | 需短接背面 USB-OTG 焊盤，USB 口才會輸出 5V | [D] `README.md` 開頭 |
| 限制 | 短接後 USB 口**不可**接電腦、手機或充電器 | [D] 同上 |

S3-A 在本次改造中不在路徑上，但它的存在解釋了為什麼 S3-B 會有「UART1 來源優先」的邏輯。

## 3. 兩板接線

```
S3-A GPIO17 (TX) ──> S3-B GPIO18 (RX)
S3-A GPIO18 (RX) <── S3-B GPIO17 (TX)
GND ─────────────── GND
```

[S] `input-side/main/main.c:4`、`touch-side/main/main.c:2`

## 4. 移植對照表

| 資源 | 原 S3-B | Cardputer | 衝突？ |
|---|---|---|---|
| PC／COM 連結 | UART0 43/44 + 板載橋接晶片 | 只能用 Grove GPIO1/2 + 外部 USB-TTL | ⚠️ 需重新映射 |
| S3-A 連結 | UART1 17/18 | Cardputer 上沒有對應接頭 | ➖ 可移除 |
| BOOT 鍵 | GPIO0 | GPIO0（G0 鍵） | ✅ 相同 |
| 狀態 LED | GPIO38/48（WS2812） | GPIO21（SK6812）；GPIO38 是 LCD 背光 | ❌ 必須改 |
| Flash | 16 MB | 8 MB（ESP32-S3FN8） | ⚠️ 需改設定 |
| PSRAM | 有（N8R8/N16R8） | 無 | ✅ 韌體沒用到 |
| USB 裝置 | USB-C → 原生 USB | USB-C → 原生 USB | ✅ 相同 |
| 顯示器 | 無 | ST7789 240×135 | ➖ 未使用（背光要處理） |
| 電源 | USB 供電 | 手機 USB OTG 供電＋電池 | ⚠️ 需實測 |
