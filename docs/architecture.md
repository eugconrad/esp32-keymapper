# 系統架構

## 1. 原始架構（雙板）

```
鍵盤/滑鼠 ──USB──> S3-A (input-side)          S3-B (touch-side)
                   USB Host 讀 HID            UART1 收 kmlink
                   UART1 GPIO17/18 ─2 Mbps─>  mapper 1 kHz
                                              USB OTG HID 觸控 ──> Android 手機
                                              UART0 43/44 ──> COM 口（電腦／燒錄／日誌）
```

- S3-A：USB Host，解析鍵盤與滑鼠的 HID 描述符，把狀態壓成 kmlink 幀從 UART1（GPIO17 TX / GPIO18 RX）
  送出，2 Mbps。[S] `input-side/main/main.c:23-25,316`
- S3-B：同時收兩個來源——UART1（S3-A）與 UART0（電腦 COM 口），兩邊都有資料時優先採用 S3-A。
  [S] `touch-side/main/main.c:37,441-455,610-613`
- S3-B 每 1 ms 跑一次 `mapper_step`，把鍵鼠狀態轉成最多 8 個觸點，再經 TinyUSB HID 送給手機。
  [S] `touch-side/main/main.c:494-576`、`touch-side/main/usb.c:315-345`
- S3-B 每 0.5 秒往 UART0 印一行 `#KM phone=… app=… src=… flags=… ios=…`，供 Windows 程式判斷狀態。
  [S] `touch-side/main/main.c:626`

### 任務與核心

| 任務 | 核心 | 優先權 | 堆疊 | 出處 |
|---|---:|---:|---:|---|
| `map`（1 kHz 映射） | 1 | 11 | 4096 | `touch-side/main/main.c:614` |
| `rx` ×2（每個 UART 一個） | 1 | 12 | 3072 | `main.c:439` |
| `app`（廠商通道） | 0 | 4 | 4096 | `touch-side/main/applink.c:136` |
| `wifi_btn`（第一次按 BOOT 才建） | 0 | 3 | 6144 | `touch-side/main/web.c:420` |
| TinyUSB | IDF 內建 | — | — | `usb.c:197` |

Wi-Fi、lwIP、HTTP 伺服器都固定在核心 0，映射迴圈在核心 1，避免網頁拖慢觸控。
[S] `touch-side/sdkconfig.defaults`

## 2. 單板＋電腦模式（本改造的前身）

README 已記載：只用一塊 S3-B，電腦接 **COM 口**，手機接 **USB 口**，`windows-app` 送出與 S3-A
相同的 kmlink 幀。[D] `README.md`「Windows 版」節

差別只在 COM 口的來源：

- 原廠情境：S3-B 開發板上的 USB-UART 橋接晶片（CH343／CH340 之類）接 UART0 GPIO43/44。
- Cardputer：板上**沒有** USB-UART 橋接晶片，USB-C 直接接 ESP32-S3 原生 USB（GPIO19/20）。
  所以電腦只能用 Grove 埠的 GPIO1/2 接 USB-TTL 轉接器。

## 3. 目標架構（Cardputer）

```
Windows PC
  └─ USB ──> USB-TTL 轉接器（3.3V，CH340/CH343 優先）
               TX ──> Grove G1 (GPIO1)   ← Cardputer UART0 RX
               RX <── Grove G2 (GPIO2)   ← Cardputer UART0 TX
               GND ── Grove GND
                        │
                        ▼
              M5Stack Cardputer（ESP32-S3FN8）
                UART0 @ 2 Mbps（重新映射到 GPIO1/2）
                kmlink 解析 → mapper 1 kHz
                TinyUSB：HID 觸控(8指) + HID 滑鼠 + 廠商通道
                USB-C ──> Android 手機（手機是 USB Host，同時供電）
```

- 手機端看到的裝置與原 S3-B 完全相同，APP 不需改。[S] `touch-side/main/usb.c:14-16,126-131`
- 電腦端看到的是一個 CH340/CH343 串口，Windows 程式的自動偵測本來就優先找 `VID_1A86` 與 `VID_303A`。
  [S] `windows-app/src/io.cpp:36-38`
- S3-A 完全不在路徑上：Windows 程式在每一幀都設 `KMLINK_F_KEYBOARD | KMLINK_F_MOUSE`，
  APP 的訊號鏈判斷因此仍會顯示「全部連線正常」。[S] `windows-app/src/io.cpp:484`、`UsbLink.java:links()`

## 4. 延遲預算（估算，非實測）

| 段 | 典型值 | 備註 |
|---|---:|---|
| PC Raw Input → 送出執行緒 | < 1 ms | `WaitForSingleObject(changed, 1)`，變化即送 [S] `io.cpp:456,489-500` |
| 幀在 2 Mbps UART 上 | 0.11 ms | 22 byte × 10 bit ÷ 2 Mbps |
| USB-TTL 轉接器緩衝 | 1–4 ms | 與晶片、驅動 latency timer 有關 **[?]** |
| Cardputer UART RX → mapper | < 1 ms | 22 byte 或 2 字元時間就中斷 [S] `main.c:437-438` |
| mapper → HID 報告 | 0–1 ms | 1 kHz 迴圈 [S] `main.c:502` |
| USB FS 中斷端點輪詢 | 1–8 ms | 手機主機端決定 **[?]** |
| 合計（不含遊戲） | 約 3–12 ms | 比原本的板載 COM 口多 1–4 ms |

kmlink 是完整狀態＋心跳，掉一幀不會丟資料，所以轉接器的抖動主要影響手感而非正確性。
[S] `common/kmlink/kmlink.h:3-5,12`

## 5. 元件重用矩陣

| 元件 | 是否重用 | 條件／說明 |
|---|---|---|
| `common/kmlink` | ✅ 完全重用 | 純 C，不依賴 IDF |
| `common/mapper`（`mapper.c`/`profile.c`/`hand.c`） | ✅ 完全重用 | 純 C＋`libm`；無 PSRAM、無 IDF |
| `touch-side/main/usb.c` | ✅ 重用 | 保持 VID/PID 與描述符 |
| `touch-side/main/applink.c` | ✅ 重用 | 協議版本 2 |
| `touch-side/main/main.c` | ⚠️ 小改 | UART 腳位、LED 腳位、可能移除 UART1 來源 |
| `touch-side/main/web.c` | ⚠️ 小改 | LED 腳位 38 會撞背光；其餘不變 |
| `touch-side/web/*` | ✅ 完全重用 | 網頁與 APP 同一份鍵位格式 |
| `input-side` | ❌ 不在路徑 | 可保留作為「不用電腦」的可攜模式 |
| `windows-app` | ✅ 完全重用 | 建議用 CH340/CH343 轉接器以命中自動偵測 |
| `android-app` | ✅ 完全重用 | 唯一要注意的是「燒錄」分頁指向原廠固件庫 |
| `touch-test` | ➖ 參考用 | 早期 HID 描述符與測試流程的交叉驗證來源 |

## 6. 不在路徑上的東西

- **iOS 模式**：Cardputer 這條線的目標是 Android；韌體仍保留該模式，但不需要驗證。
- **S3-A 的 USB Host**：Cardputer 不需要讀鍵盤滑鼠（除非要做成可攜模式，見計畫的第六階段）。
- **Cardputer 的 LCD、鍵盤、喇叭、麥克風、IR、SD**：預設完全不初始化。
  其中 LCD 背光與 IR LED 需要主動處理，否則會漏電或閃爍（見 `hardware/cardputer.md`）。
