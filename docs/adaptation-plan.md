# 改造計畫：Windows PC → USB-TTL → UART → Cardputer → USB → Android

> 本文件只描述**要怎麼改**，沒有修改任何原始碼。所有 diff 都是提案。

## 0. 三句話版本

1. 這**不是新架構**：README 本來就有「只用 S3-B、電腦接 COM 口」的單板模式，本改造只是把
   S3-B 換成 Cardputer、把「板載 USB-UART 橋接」換成「Grove GPIO1/2 ＋ 外部 USB-TTL 轉接器」。
2. **Android APP 與 Windows 程式都不用改**，前提是韌體守住 `protocol/usb-applink.md` §8 的六項 USB 不變量。
3. 韌體只要改四個地方：UART0 腳位（43/44 → 1/2）、狀態 LED（38 → 21）、flash 大小（16 → 8 MB）、
   console 腳位設定。**最大的風險不是軟體，而是手機 OTG 供電**（估計 230–290 mA，含充電）。

建置用專案自帶的 ESP-IDF 5.5.1：`./idf.sh touch-side build`（`idf.sh:4`）。

## 1. 目標與非目標

### 目標

1. Windows 電腦的鍵盤滑鼠 → USB-TTL → Grove UART → Cardputer → USB HID → Android 手機。
2. 手機端的 Android APP（鍵位編輯、懸浮窗、游標、手勢、燒錄）**不需要重新編譯**。
3. Windows 程式（`keymapper-pc.exe`）**不需要重新編譯**。
4. 盡量重用 `common/`、`touch-side/` 的邏輯與網頁。

### 非目標（本階段）

- iOS 模式。
- 不用電腦的可攜模式（Cardputer 鍵盤 → 手機）。這是第六階段的可選項。
- 線上遊戲；本專案原本就只支援離線單機。

## 2. 可行性判定

**可行，但不是零修改。** 具體結論：

| 問題 | 結論 | 依據 |
|---|---|---|
| Cardputer 能當 USB HID 裝置嗎？ | ✅ 可以 | 官方 `usbKeyboard.ino` 範例；USB-C 直連 GPIO19/20 |
| 能用 Grove GPIO1/2 當 UART 嗎？ | ✅ 可以，且是唯一合理的選擇 | GPIO1/2 只接 Grove，未被其他周邊使用 [M] |
| 8 MB、無 PSRAM 夠嗎？ | ✅ 夠 | 韌體沒有任何 PSRAM 使用；分區只到 0x310000 |
| 手機 APP 能直接認得嗎？ | ✅ 可以 | 保持 VID/PID、vendor 介面、協議版本 2 |
| Windows 程式能直接用嗎？ | ✅ 可以 | 它只認 COM 口與 `#KM` 狀態行；CH340 會命中自動偵測 |
| 有沒有致命衝突？ | ⚠️ 有 3 個，都可解 | UART0 43/44、LED 38、flash 16→8 MB |
| 最大的不確定性？ | ⚠️ 供電 | 手機 OTG 限流；必須實測 |

## 3. 架構選項比較

| 選項 | 內容 | 重用度 | 優點 | 缺點 | 判定 |
|---|---|---|---|---|---|
| **A. Cardputer** | 本文件的主方案 | 高 | 自帶電池、鍵盤、螢幕；可攜 | 需改腳位；要由手機供電；Grove 要外接轉接器 | **採用（使用者指定）** |
| **B. DevKitC-1 單板** | 兩條 USB：UART 口接 PC、USB 口接手機 | 最高 | 零接線、零改腳位、PC 供電給板子；就是 README 的單板模式 | 不具可攜性；沒有鍵盤螢幕 | **若只要 PC→Android，這是最簡方案** |
| **C. RP2040 / Pico** | 用 Pico 取代 S3-B | 中 | 便宜、低功耗、TinyUSB 成熟 | 要重寫 USB 描述符、vendor 通道、NVS、網頁、燒錄；沒有 Wi-Fi 網頁 | 只在 S3 缺貨時考慮 |
| **D. Cardputer + Wi-Fi** | PC 經 TCP 連 Cardputer 熱點 | 中 | 不需要轉接器、無地環路 | Windows 程式只支援 COM；延遲與抖動較大 | 未來擴充 |
| **E. ADB / scrcpy** | 電腦直接注入觸控 | 無 | 不需要硬體 | 不是真觸控螢幕；要開 USB 偵錯；遊戲可能擋 | 不等價，不考慮 |

### 3.1 為什麼 B 更簡單

原廠 S3-B 開發板有兩條 USB：一條是 USB-UART 橋接（COM 口），一條是原生 USB（給手機）。
單板模式因此完全不需要外接轉接器，也不會有「手機要給板子供電」的問題（PC 供電）。
Cardputer 只有一條 USB-C，接手機後就不可能同時接 PC 的 UART 橋接，所以必須走 Grove。

**如果目標只是「PC → Android」，B 是更好的工程選擇。** Cardputer 的價值在於它是一台
自帶電池與鍵盤的可攜裝置；這個價值只有在第六階段（不用 PC）才會完全發揮。

### 3.2 USB-TTL 轉接器（含 ESP-01 型）

轉接器不是架構，只是零件。選擇條件：

| 條件 | 要求 | 說明 |
|---|---|---|
| 邏輯電平 | **3.3 V** | 5V TTL 會損壞 GPIO1/2 |
| 鮑率 | 支援 2 Mbps | CH340G/C、CH343、CP2102/CP2102N、FT232R 可以；**PL2303HX 只到 1.2 Mbps，不可用** |
| VID | 最好是 `1A86`（CH34x） | Windows 程式的第一輪自動偵測只找 `VID_1A86` 與 `VID_303A` |
| 驅動 | Windows 10/11 免安裝或穩定 | CH340 需要驅動；CP2102 也需要 |
| 接頭 | 4 pin 或可轉 Grove | 多數 ESP-01 型是 4 pin 排針，需 Grove 轉接線 |

**ESP-01 型轉接器**通常就是 CH340G/C，可以用，但要注意：

- 上面的 3.3V/5V 跳線可能同時改變 VCC 與**邏輯電平**；接線前用電表量 TX 的空載高電平必须是 3.3 V。
- 不要接它的 VCC 到 Grove 的 5V（Grove 5V 是 Cardputer 的輸出）。
- 廉價 CH340 在 2 Mbps 的誤碼率需要用 §9 的迴路測試確認。

## 4. 選定架構與接線

```
┌─────────────┐   USB    ┌──────────────┐  3.3V UART  ┌──────────────────┐   USB   ┌─────────┐
│ Windows PC  │─────────>│ USB-TTL      │  2 Mbps     │ M5Stack Cardputer│────────>│ Android │
│ keymapper-pc│          │ CH340/CH343  │────────────>│ ESP32-S3FN8      │  HID    │ 手機    │
└─────────────┘          │ TX/RX/GND    │<────────────│ UART0 ↔ mapper   │         └─────────┘
                         └──────────────┘             │ TinyUSB          │
                                                      └──────────────────┘
                                                              ▲
                                                              │ VBUS（手機供電）
```

| 轉接器 | Grove | 說明 |
|---|---|---|
| GND | 黑（GND） | 必須共地 |
| TX | 黃（G2 / GPIO2） | Cardputer 的 RX |
| RX | 白（G1 / GPIO1） | Cardputer 的 TX |
| VCC | **不接** | 紅線是 Cardputer 的 5V 輸出 |

方向可以互換（TX→G1、RX→G2），只要 `open_uart()` 的參數一致。

## 5. 必須保持的相容性不變量

改任何東西都不能動到這六項（詳見 `protocol/usb-applink.md` §8）：

1. `VID 0x303A`、`PID 0x4010`。
2. 至少一個 `USB_CLASS_VENDOR_SPEC` 介面，含一 IN 一 OUT bulk 端點（64 B）。
3. vendor 幀 `AB CD cmd len_lo len_hi`，payload ≤ 1024。
4. `APP_PROTOCOL_VERSION = 2` 與 PING 的四 byte 回覆。
5. 觸控 HID：Report ID 1、8 指、座標 0..32767。
6. 序號 = 晶片 MAC。

以及兩個「最好不要動」的：

7. `project(touch_side)`（Android APP 的燒錄功能用它辨識板子）。
8. 分區表（NVS 在 0x9000、app 在 0x10000）。

## 6. 必要修改

### 6.1 建置設定（`touch-side/sdkconfig.defaults`）

```diff
-CONFIG_ESPTOOLPY_FLASHSIZE_16MB=y
+CONFIG_ESPTOOLPY_FLASHSIZE_8MB=y
+
+# console 從預設的 43/44（喇叭／IR）搬到 Grove 的 1/2
+CONFIG_ESP_CONSOLE_UART_CUSTOM=y
+CONFIG_ESP_CONSOLE_UART_NUM=0
+CONFIG_ESP_CONSOLE_UART_TX_GPIO=1
+CONFIG_ESP_CONSOLE_UART_RX_GPIO=2
+
+# USB-Serial-JTAG 與 TinyUSB 共用 PHY，關掉次要 console
+CONFIG_ESP_CONSOLE_SECONDARY_NONE=y
```

保留不動：`CONFIG_TINYUSB_HID_COUNT=2`、`CONFIG_TINYUSB_VENDOR_COUNT=1`、自訂分區表、
240 MHz、FreeRTOS 1000 Hz。

> `CONFIG_ESP_CONSOLE_UART_CUSTOM` 是 ESP-IDF 5.x 的「自訂 console 腳位」選項；
> 只設 `..._TX_GPIO` 而不選 `_CUSTOM` 不會生效。

### 6.2 UART（`touch-side/main/main.c`）

```diff
-    open_uart(&sources[1], KMLINK_BAUD, UART_PIN_NO_CHANGE, UART_PIN_NO_CHANGE);
+    open_uart(&sources[1], KMLINK_BAUD, 1, 2);
```

效果：

- UART0 的 TX/RX 移到 GPIO1/2。
- 因為 `uart_driver_install()` 會把 stdout 接到 UART 驅動，`printf("#KM …")` 也會跟著到 GPIO1，
   Windows 程式仍能在同一條線上讀到狀態行。**[?]** 這一點要在第一階段用實機確認。

同時建議處理 UART1（原 S3-A）：

- Cardputer 沒有 S3-A，GPIO17/18 也沒接頭。
- 若保留，GPIO18 浮空可能偶發收到合法 CRC 的雜訊幀，讓 `active_src` 短暫切到 0。
- **建議**：第一版先移除 `open_uart(&sources[0], …)`（或至少把 GPIO18 設為上拉），
  讓 `active_src` 永遠是 COM 口。

```diff
-    open_uart(&sources[0], KMLINK_BAUD, 17, 18);
+    // Cardputer：沒有 S3-A，不建立 UART1 來源
```

### 6.3 LED 與背光（`touch-side/main/web.c`）

```diff
-static const int LED_GPIO[] = {38, 48};   // 開發板的 RGB 燈
+static const int LED_GPIO[] = {21};       // Cardputer 的 SK6812
```

另外在 `app_main()` 最前面加一個小小的板級初始化（提案）：

```c
// 背光預設關閉；IR 先設為高阻抗。喇叭 I2S 不初始化。
gpio_reset_pin(GPIO_NUM_38);
gpio_set_direction(GPIO_NUM_38, GPIO_MODE_OUTPUT);
gpio_set_level(GPIO_NUM_38, 0);           // 極性要量測，見 H4
gpio_reset_pin(GPIO_NUM_44);
gpio_set_direction(GPIO_NUM_44, GPIO_MODE_INPUT);
```

- GPIO38 是 LCD 背光，若保持浮空可能恆亮；主動拉低可省電。
- GPIO44 是 IR LED；先設高阻抗，避免漏電。若量到是 active-high 電晶體，可改輸出低。
- **不要**在 `LED_GPIO` 裡放 38，否則 WS2812 波形會讓背光閃。

### 6.4 分區表（`touch-side/partitions.csv`）

**不需要改**。`factory` 結束於 `0x310000`，在 8 MB 內。
若未來要加網頁資源或 OTA slot，再往後加，不要動 `nvs 0x9000`。

### 6.5 專案名稱

保持 `project(touch_side)`。Android APP 的 `boardIs()` 會讀 `esp_app_desc_t` 的專案名稱，
改名會讓「燒錄」分頁拒絕這塊板子。[S] `EspRom.java:298-330`

### 6.6 不需要改的部分

| 檔案 | 理由 |
|---|---|
| `common/kmlink/*` | 純 C，與硬體無關 |
| `common/mapper/*` | 純 C，與硬體無關 |
| `touch-side/main/usb.c` | 正確性取決於描述符，與板子無關 |
| `touch-side/main/applink.c` | 同上 |
| `touch-side/web/*` | 瀏覽器端，與板子無關 |
| `windows-app/*` | 只認 COM 口與狀態行 |
| `android-app/*` | 只認 VID/PID 與 vendor 協議 |

## 7. 硬體問題清單

| # | 問題 | 嚴重度 | 處理 |
|---:|---|---|---|
| H1 | 手機 OTG 供電不足（重連、當機） | 高 | 量電流；必要時用 OTG 供電分離線、或電池供電＋VBUS 阻斷線 |
| H2 | 開關 OFF 時仍會充電（FAQ Q8） | 中 | 量總電流；必要時切斷充電路徑或改用供電分離線 |
| H3 | 轉接器是 5V TTL | 高 | 接線前量 TX 高電平；必要時換 3.3V 轉接器 |
| H4 | 背光極性未知 | 低 | 量 38 拉低／拉高時的背光 |
| H5 | IR LED 電路未知 | 低 | 量 44 的電流 |
| H6 | Grove 線太長／無遮蔽 | 低 | 用短線；2 Mbps 下仍需地線靠近 |
| H7 | 地環路（PC 與手機各自供電） | 低 | 筆電電池供電時最安全；避免手機同時接大電流充電器 |
| H8 | Cardputer 的 5V 被轉接器倒灌 | 高 | **不接紅線** |
| H9 | 手機不啟用 OTG | 中 | 確認 CC 電阻；換線／換手機測試 |
| H10 | 喇叭在開機瞬間喀噠 | 低 | 關 boot log；必要時量測後把 41/42/43 拉低 |

### 7.1 供電預算（最重要的數字）

Cardputer 的電源開關看起來只切斷電池對系統的供電，**USB 插著時系統照樣跑、電池照樣充**
（官方 FAQ Q8 對「USB 已插、開關 OFF」的描述）。因此手機端看到的負載是：

| 項目 | 估計 | 出處 |
|---|---:|---|
| 系統（Wi-Fi 關、背光關、USB HID 全速） | ≈ 165 mA | [D] 官方工作電流 165.7 mA @ 4.2 V |
| 電池充電（120 mAh，假設 0.5–1C） | 60–120 mA | [?] 充電 IC 設定未知 |
| 合計 | **約 230–290 mA** | [?] |

- 多數 Android 手機的 OTG 供電在 500 mA 以內，這個數字**在規格內但不寬裕**；保守的手機可能
  在電池較低時觸發「USB 裝置耗電過大」。
- 電池同時是緩衝：USB 側的瞬間尖峰由電池吸收，所以「跑得起來」的機率比純 USB 供電的板子高。
- 若實測超限，優先順序是：① 關 Wi-Fi／背光降低系統電流；② 用 OTG 供電分離線；
  ③ 硬體上切斷充電路徑（不建議，會失去緩衝）。

## 8. 軟體問題清單

| # | 問題 | 影響 | 處理 |
|---:|---|---|---|
| S1 | UART0 預設 43/44 | 喇叭時鐘被日誌驅動；IR 可能漏電 | §6.1 + §6.2 |
| S2 | LED 38 = 背光 | 背光閃爍 | §6.3 |
| S3 | flash 16 → 8 MB | bootloader 拒絕 | §6.1 |
| S4 | UART1 浮空 | 雜訊可能搶走來源 | 移除或上拉 |
| S5 | 次要 console 與 TinyUSB 共用 PHY | 列舉不穩（理論） | §6.1 |
| S6 | 映像可能超過 3 MB | 燒不進 | 量 `idf.py size`；必要時加大 factory |
| S7 | APP 燒錄分頁指向原廠固件 | 可能燒錯韌體 | 停用或自架 manifest |
| S8 | Windows 燒錄分頁需要 DTR/RTS | Grove 上沒有 | 改用 USB-C 燒錄 |
| S9 | `#KM` 狀態行依賴 printf→UART0 | 若 console 設定錯，Windows 程式找不到板子 | §6.1 後實測 |
| S10 | 開機 115200 亂碼 | Windows 程式已會跳過 | 不需處理 |

## 9. 風險登錄表

| 風險 | 機率 | 影響 | 緩解 | 驗證 |
|---|---|---|---|---|
| 手機供電不足 | 中 | 高 | 量測；OTG 分離線；電池＋VBUS 阻斷 | 30 分鐘長跑 |
| 2 Mbps 轉接器不穩 | 中 | 中 | 換 CH343/CP2102N；縮短線 | 10 萬幀 CRC |
| 背光／IR 漏電 | 中 | 低 | 主動設安全電平 | 電流表 |
| 映像太大 | 低 | 中 | 加大 factory 或關 Wi-Fi 功能 | `idf.py size` |
| APP 燒錄誤燒 | 低 | 高 | 停用分頁 | 檢查 manifest |
| 喇叭雜訊 | 低 | 低 | 關 boot log；不初始化 I2S | 耳朵＋示波器 |

## 10. 實作階段與驗收

### 階段 0：基線（不需要 Cardputer）

| 工作 | 產出 |
|---|---|
| 跑 `sh tests/run.sh` | 全綠的測試紀錄 |
| 用 ESP-IDF 5.5.1 建 `touch-side`（原 16 MB 設定） | `idf.py size` 的基線大小 |
| 建 `input-side`（可選） | 確認工具鏈 |

**驗收**：測試全綠；`touch-side` 能編譯；app 映像 < 3 MB。

### 階段 1：Cardputer 開機與 USB（還不接 PC）

| 工作 | 驗收 |
|---|---|
| 套用 §6.1、§6.2、§6.3 | 編譯成功 |
| USB-C 接手機 | `303A:4010`，3 個介面（HID×2 + vendor） |
| 手機看到觸控裝置 | 用觸控測試 App 畫出 8 點 |
| 背光、IR、喇叭 | 背光不閃；IR 不亮；喇叭無明顯雜訊 |
| 量電流 | 閒置／全速的 VBUS 電流 |

**失敗時的檢查**：`lsusb` 是否只有 1 個介面（TinyUSB 設定錯）、是否重連（供電）、
是否完全沒裝置（USB 腳位或 flash 設定錯）。

### 階段 2：PC 連結

| 工作 | 驗收 |
|---|---|
| Grove G1/G2 短路迴路測試 | 10 萬幀 0 CRC |
| 接上轉接器 | Windows 程式自動找到 COM 口 |
| 開串口 | 1.5 秒內收到 `#KM` |
| 操作鍵鼠 | 手機上的觸控/游標有反應 |
| 10 分鐘連續使用 | 不掉線 |

### 階段 3：功能回歸

| 功能 | 驗收 |
|---|---|
| 寫入／讀回鍵位 | APP 顯示「已寫入」；重插後仍在 |
| 編輯模式 | 觸控停止；按鍵事件回報 |
| 螢幕旋轉 | 觸控方向正確 |
| 遊戲游標 | 懸浮窗顯示、點擊、拖曳 |
| 輪盤手勢 | APP 採樣後可播放 |
| 網頁 | G0 開熱點、可讀寫鍵位 |
| 診斷行 | 觸控次數、CRC、迴圈間隔正常 |

### 階段 4：電源與可靠度

| 工作 | 驗收 |
|---|---|
| 開關 ON／OFF 的電流 | 決定最終配置 |
| 三支不同手機 | 至少兩支穩定 |
| 30 分鐘長跑 | 不重連、不熱當 |
| 電池電量 | 可接受的續航（若用電池） |

### 階段 5：燒錄與回復

| 路徑 | 驗收 |
|---|---|
| PC + USB-C + esptool | 可燒錄、可開機 |
| 手機 APP（自架 manifest） | 可燒錄、可開機 **[?]** |
| 救援 | G0 + 重插進下載模式 |

### 階段 6（可選）：不用 PC

| 功能 | 說明 |
|---|---|
| Cardputer 鍵盤 → HID | 74HC138 掃描 8×7，映射到 HID usage，注入 mapper 的輸入來源 |
| LCD 狀態頁 | ST7789 + esp_lcd，顯示 USB、PC 連線、鍵位、電量 |
| 電量顯示 | GPIO10 ADC |

這一階段才是 Cardputer 相對 DevKitC-1 的真正價值。

## 11. 回復與救援

1. **USB 下載模式**：電源開關 OFF，按住 G0，插 USB-C，放開 G0。
   裝置變成 `303A:1001`。
2. **esptool**：`esptool.py --chip esp32s3 --port /dev/cu.usbmodem* write_flash 0x0 bootloader.bin …`
   或直接燒 merged bin。
3. **手機 APP**：若板子還能跑舊韌體，送 `0x44` 進下載模式再燒。
4. **不要**在 Grove 上嘗試燒錄（沒有 DTR/RTS 自動下載電路）。

## 12. 待量測清單（做完再定案）

- [ ] H1 手機 VBUS 電流（閒置／全速／背光關）
- [ ] H2 電源開關 OFF／ON 的電流與系統電壓
- [ ] H3 轉接器 TX 空載高電平（必須 3.3 V）
- [ ] H4 背光在 38 低／高時的行為
- [ ] H5 IR LED 在 44 浮空／上拉／低時的電流
- [ ] H7 2 Mbps 10 萬幀 CRC
- [ ] H9 手機是否啟用 OTG（CC 電阻）
- [ ] `idf.py size` 的 app 大小
- [ ] 手機對 250 mA 宣告的反應

## 13. BOM

| 件 | 數量 | 備註 |
|---|---:|---|
| M5Stack Cardputer（K132） | 1 | ESP32-S3FN8 |
| USB-TTL 轉接器 | 1 | 3.3 V、2 Mbps、CH340/CH343 優先 |
| Grove 轉 4 pin 線 | 1 | HY2.0-4P |
| USB-C 資料線 | 1 | 手機 ↔ Cardputer，需支援資料 |
| （可選）USB 電流表 | 1 | 量 OTG 供電 |
| （可選）OTG 供電分離線 | 1 | 手機供電不足時 |

## 14. 工作量估算

| 階段 | 估時 | 主要不確定性 |
|---|---:|---|
| 0 基線 | 0.5 天 | 工具鏈 |
| 1 開機/USB | 0.5–1 天 | flash 設定、USB 列舉 |
| 2 PC 連結 | 0.5 天 | 轉接器品質 |
| 3 功能回歸 | 1 天 | 無 |
| 4 電源 | 0.5–2 天 | 手機型號 |
| 5 燒錄 | 0.5 天 | APP manifest |
| 6 可選 | 2–4 天 | 鍵盤映射、LCD |

**總計（不含階段 6）：約 3–5 個工作天**，其中一半取決於電源與轉接器的實測結果。
