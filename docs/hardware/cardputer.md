# M5Stack Cardputer（非 ADV）硬體

資料來源：

- **[D]** `docs/reference/Cardputer.md`（M5Stack 官方文件，SKU K132）
- **[M]** M5Stack 官方程式庫原始碼：`M5Unified`（`M5Unified.inl`）、`M5GFX`、`M5Cardputer`
- **[?]** 需要實機量測

## 1. 規格

| 項目 | 值 | 出處 |
|---|---|---|
| SoC | ESP32-S3FN8，雙核 LX7 @ 240 MHz | [D] |
| Flash | 8 MB（FN8 = 8 MB flash、**無 PSRAM**） | [D] |
| USB | USB OTG + USB Serial/JTAG，同一個 USB-C | [D] |
| 螢幕 | ST7789V2 240×135，1.14" | [D] |
| 鍵盤 | 56 鍵（外觀 4×14，電氣上是 8×7 矩陣） | [D] + [M] |
| Grove | HY2.0-4P：GND / 5V / G2 / G1 | [D] |
| 喇叭 | NS4168，I2S，1 W @ 8 Ω | [D] |
| 麥克風 | SPM1423（PDM） | [D] |
| 紅外線 | 發射 LED（GPIO44） | [D] |
| RGB LED | SK6812，GPIO21 | [M] |
| 電池 | 120 mAh（本體）＋ 1400 mAh（底座） | [D] |
| 工作電流 | 鍵盤模式 165.7 mA @ 4.2 V；IR 模式 255.6 mA | [D] |
| 睡眠電流 | 0.26 µA @ 4.2 V | [D] |
| 尺寸 | 84 × 54 × 19.7 mm | [D] |

## 2. 完整腳位

| GPIO | 功能 | 出處 |
|---:|---|---|
| 0 | G0 按鍵（也是 ROM 下載模式的 BOOT 鍵） | [D] |
| 1 | Grove G1（黃線；M5Unified 視為外部 I2C SCL） | [D] + [M] |
| 2 | Grove G2（白線；M5Unified 視為外部 I2C SDA） | [D] + [M] |
| 3 | 鍵盤矩陣輸入（第 3 列） | [M] |
| 4 | 鍵盤矩陣輸入 | [M] |
| 5 | 鍵盤矩陣輸入 | [M] |
| 6 | 鍵盤矩陣輸入 | [M] |
| 7 | 鍵盤矩陣輸入 | [M] |
| 8 | 74HC138 A2（鍵盤列選擇） | [D] + [M] |
| 9 | 74HC138 A1 | [D] + [M] |
| 10 | 電池電壓 ADC | [D] |
| 11 | 74HC138 A0 | [D] + [M] |
| 12 | microSD CS | [D] + [M] |
| 13 | 鍵盤矩陣輸入 | [M] |
| 14 | microSD MOSI/CMD | [D] + [M] |
| 15 | 鍵盤矩陣輸入 | [M] |
| 19 | USB D- | [D]（ESP32-S3 固定） |
| 20 | USB D+ | [D] |
| 21 | RGB LED（SK6812）資料 | [M] |
| 33 | LCD RST | [D] |
| 34 | LCD RS/DC | [D] |
| 35 | LCD MOSI | [D] |
| 36 | LCD SCK | [D] |
| 37 | LCD CS | [D] |
| 38 | LCD 背光（DISP_BL） | [D] |
| 39 | microSD MISO/D0 | [D] + [M] |
| 40 | microSD CLK | [D] + [M] |
| 41 | 喇叭 BCLK | [D] |
| 42 | 喇叭 SDATA | [D] |
| 43 | 喇叭 LRCLK **＝ 麥克風 CLK** | [D] + [M] |
| 44 | 紅外線 LED | [D] |
| 46 | 麥克風 DATA | [D] + [M] |

鍵盤矩陣（[M] `IOMatrix.h`）：

- 輸出（74HC138 位址）：`{8, 9, 11}` = A0/A1/A2，選擇 Y0..Y7。
- 輸入（7 條，上拉，低有效）：`{13, 15, 3, 4, 5, 6, 7}`。
- 掃描方式：對每個 Y 輸出設定位址，讀 7 條輸入，得到 8×7 = 56 個位置。
  官方程式再用 `X_map_chart` 把 (row, col) 映射回 4×14 的實體鍵位。

## 3. 電氣特性與限制

| 項目 | 說明 | 出處 |
|---|---|---|
| 邏輯電平 | 3.3 V；GPIO **不耐 5 V** | [D]（ESP32-S3） |
| Grove 5V | 是 Cardputer 的**輸出**（升壓），不可逆灌 | [D] |
| 5V 腳 | 只能用來確認電壓，不可接 USB-TTL 的 5V | [?] 設計推論 |
| USB-C | 裝置端（CC 電阻），同時是電源輸入與燒錄口 | [?] 需確認 StampS3 的 CC 電阻 |
| 電源開關 | OFF 時仍可用 USB 供電進入下載模式（官方流程） | [D] |
| 充電 | 官方要求「充電時把開關切到 ON」 | [D] |

> **關於電源開關**：官方下載模式流程是「開關切到 OFF，按住 G0 再插 USB」，代表 USB 供電時
> S3 仍會啟動。官方 FAQ（`Cardputer.md` Q8，文字沿用 ADV 版）對「USB 已插、開關 OFF」的描述是
> 「螢幕顯示電池電壓＋充電電流造成的電壓上升」，也就是**開關 OFF 時系統仍由 USB 供電，而且電池
> 仍在充電**。[D] 若這個行為與非 ADV 版相同，代表**無法用開關關掉充電**：
>
> - 手機要同時供應「系統 ≈ 165 mA」與「充電」兩份電流，總量可能到 250–300 mA。**[?]**
> - 反過來說，電池＋充電器是一個緩衝，USB 側的瞬間電流尖峰會由電池吸收，
>   對「手機 OTG 限流很保守」這件事反而有幫助。
>
> 兩件事仍需實測：非 ADV 版是否相同、以及充電電流設定值。**[?]**

## 4. 與本專案的衝突（重點）

### 4.1 UART0 預設腳位 43/44

ESP32-S3 的 UART0 預設 TX = GPIO43、RX = GPIO44。Cardputer 上：

- GPIO43 = 喇叭 LRCLK，同時是麥克風的 PDM 時鐘。
- GPIO44 = 紅外線 LED。

`touch-side` 目前用 `UART_PIN_NO_CHANGE` 開啟 UART0，所以：

- 開機日誌與 `#KM` 狀態行會**驅動喇叭時鐘線**，可能聽到喀噠聲。
- GPIO44 被設成 UART RX（輸入），若 IR LED 是直接驅動，可能造成漏電或長亮。**[?]**

**必要修改**：把 UART0 重新映射到 Grove 的 GPIO1（TX）／GPIO2（RX），
並在 `sdkconfig` 設定 `CONFIG_ESP_CONSOLE_UART_TX_GPIO=1`、`CONFIG_ESP_CONSOLE_UART_RX_GPIO=2`。
ROM 與二階 bootloader 仍會在 43/44 上印出極短的 115200 開機訊息（約數毫秒），可忽略或關閉 boot log。

### 4.2 LED 腳位 38

`web.c` 的 `LED_GPIO[] = {38, 48}` 用 RMT 驅動 WS2812。Cardputer 的 GPIO38 是 **LCD 背光**，
用 WS2812 波形去驅動會讓螢幕背光隨「亮藍燈」閃爍。

**必要修改**：改成 `{21}`（Cardputer 的 SK6812），並把 GPIO38 設為背光關閉電平。
背光極性需要量測（多數 ST7789 模組是 active high，低 = 關）。**[?]**

### 4.3 Flash 16 MB → 8 MB

`sdkconfig.defaults` 的 `CONFIG_ESPTOOLPY_FLASHSIZE_16MB` 必須改成 8 MB，否則二階 bootloader
會發現實體 flash 比映像標頭小。分區表本身（結尾 0x310000）在 8 MB 內，不需要改。

### 4.4 UART1 17/18

Cardputer 沒有使用 17/18，所以保留 S3-A 的 UART1 不會衝突；但也不會有裝置接在上面。
建議保留程式碼（可攜模式可重用），只確認它不會因為浮空 RX 而誤判。

### 4.5 USB Serial/JTAG 與 TinyUSB 共用 PHY

ESP32-S3 的 USB-OTG 與 USB-Serial-JTAG 共用 D+/D-，同一時間只能有一個作用。
IDF 在 S3 上預設啟用 USB-Serial-JTAG 作為**次要 console**。原板這樣跑得起來，代表不致命，
但建議在 `sdkconfig` 設 `CONFIG_ESP_CONSOLE_SECONDARY_NONE=y`，避免尚未啟動 TinyUSB 時
手機短暫看到 `303A:1001` 的混淆。燒錄流程用的是 ROM 內建的下載模式，不受此設定影響。

這一點已從原始碼確認：`enter_download()` 不依賴 console 設定，它自己把 USB PHY 從 OTG 切回
USB-Serial-JTAG（`_usb_wrap_ll_enable_bus_clock(false)`、`RTC_CNTL_USB_CONF_REG`、
`USB_SERIAL_JTAG_PHY_SEL`）、寫 `RTC_CNTL_FORCE_DOWNLOAD_BOOT`，再 `esp_restart()`。
[S] `touch-side/main/main.c:204-221` 所以關閉次要 console 不會破壞 APP 的燒錄路徑。

### 4.6 未初始化的周邊

| 周邊 | 風險 | 建議 |
|---|---|---|
| LCD 背光（38） | 浮空可能恆亮，浪費 10–30 mA **[?]** | 開機立刻設為關閉電平 |
| 喇叭（41/42/43） | 放大器可能一直開啟，浮空時有雜訊或喀噠聲 **[?]** | 不初始化 I2S；必要時把 41/42/43 設為低 |
| 紅外線（44） | 若直接驅動，浮空或 UART RX 上拉可能漏電 **[?]** | 明確設為輸入無上拉或輸出低 |
| RGB LED（21） | 預設不亮即可；若要用，注意 SK6812 的 GRB 順序 | 需要時再用 RMT |
| microSD（12/14/39/40） | 未初始化不影響 | 不動作 |
| 鍵盤（3..15） | 74HC138 未驅動、輸入上拉，靜止不耗電 | 不掃描即可 |

## 5. 與手機的 USB 連結

- Cardputer 的 USB-C 直接接 ESP32-S3 的 GPIO19/20，**沒有** USB-UART 橋接晶片。
  [D] + [M]（官方 `usbKeyboard.ino` 範例直接把 Cardputer 當 USB HID 鍵盤）
- 因此手機看到的就是 ESP32-S3 原生 USB 裝置，與原 S3-B 相同。
- 供電：手機是 Host，必須提供 VBUS。S3-B 的描述符宣告 250 mA；Cardputer 的實際工作電流
  依官方數據約 165.7 mA（4.2 V），加上手機 5V→3.3V 的轉換與充電，可能接近或超過部分手機的
  OTG 限流。**[?]** 這是整個改造最大的硬體風險。

### 建議的量測

1. 用 USB 電流表量「手機 → Cardputer」的 VBUS 電流（閒置、掃描鍵盤、USB HID 全速、背光關）。
2. 觀察手機是否出現「USB 裝置耗電過大」或反覆重連。
3. 分別量「電源開關 ON」與「OFF」的電流，確認 OFF 是否停止充電。
4. 若超限：改用 OTG 供電分離線（USB-C 供電 hub）、或使用帶外部供電的 USB 2.0 hub。**[?]**

## 6. Grove 接頭

| 線色 | 訊號 | 接到 USB-TTL |
|---|---|---|
| 黑 | GND | GND |
| 紅 | 5V（Cardputer 輸出） | **不接** |
| 黃 | G2 = GPIO2 | 轉接器 RX（因為它是 Cardputer 的 TX） |
| 白 | G1 = GPIO1 | 轉接器 TX（因為它是 Cardputer 的 RX） |

方向可以互換，只要軟體設定一致。**絕對不要把轉接器的 5V 接到紅線**。

M5Unified 把 GPIO1 標成外部 I2C SCL、GPIO2 標成 SDA；官方文件則只寫 G1/G2。
對 UART 而言這個差異不影響，但接線時請以「G1 = GPIO1、G2 = GPIO2」為準。
[D] + [M]，矛盾記在 `contradictions.md`。
