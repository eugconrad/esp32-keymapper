# Windows 程式

原始碼在 `windows-app/src/`：`main.cpp`（UI）、`io.cpp`（鍵鼠與串口）、`gfx.cpp`、`widgets.cpp`、
`flash.cpp`（燒錄）。用專案內的 zig 交叉編譯成 `keymapper-pc.exe`。[S] `windows-app/build.sh:8-14`

## 1. 執行緒模型

| 執行緒 | 工作 |
|---|---|
| 輸入 | 隱藏訊息視窗收 Raw Input 滑鼠；接管時掛低層鍵盤鉤子 |
| 連線 | 找串口、開埠、送 kmlink 幀、讀狀態行 |
| UI | Direct2D／Direct3D 介面；接管時把游標鎖在視窗中央 |

[S] `io.cpp:1-8`

## 2. 鍵鼠接管

- 滑鼠用 `WM_INPUT` + `GetRawInputData`，讀原始位移（不經 Windows 加速）。
  [S] `io.cpp:239-260`
- 鍵盤用 `WH_KEYBOARD_LL` 低層鉤子；接管時回傳 1 把按鍵吃掉，電腦上的程式收不到。
  [S] `io.cpp:202-240`
- 掃描碼轉 HID usage 的表在 `hid_from_scan()`；擴充鍵（方向鍵、右 Ctrl 等）另外處理。
  [S] `io.cpp:84-120`
- 結束接管的組合鍵預設 `Ctrl+Alt+F12`，存在登錄檔 `HKCU\Software\CHY\KeymapperPC` 的 `StopKey`。
  [D] `README.md`「Windows 版」
- 鉤子自己記錄修飾鍵狀態，因為被吃掉的按鍵不會更新 `GetAsyncKeyState`。
  [S] `io.cpp:122-160`

## 3. 串口

### 自動尋找

`list_ports()` 用 SetupAPI 列舉 `PORTS_CLASS`，讀 `PortName`、`FriendlyName`、`HardwareID`：

- **優先**：`VID_1A86`（CH34x）或 `VID_303A`（Espressif）。
- 其他：第二輪才試。
- 另外標記 `VID_303A` + `PID_1001` 為 ROM 下載模式。

[S] `io.cpp:19-46`

> **對 USB-TTL 的意涵**：CH340/CH343 轉接器會直接命中第一輪；CP2102（VID_10C4）或 FTDI
> （VID_0403）只會在第二輪被嘗試，且可能先開到別的串口。**建議用 CH340/CH343。**

### 開啟

```c
CreateFileW("\\\\.\\COMx", GENERIC_READ|GENERIC_WRITE, 0, ...)
EscapeCommFunction(CLRRTS);   // 先放 RTS
EscapeCommFunction(CLRDTR);   // 再放 DTR
BaudRate = 2000000; 8N1; 無流量控制;
COMMTIMEOUTS = {MAXDWORD,0,0,0,100};   // 有多少讀多少
PurgeComm(RXCLEAR|TXCLEAR);
```

[S] `io.cpp:283-309`

- 清 DTR/RTS 是為了避免開發板的自動下載電路把板子重開；USB-TTL 轉接器通常沒有接這兩條，
  所以無效但也無害。
- `LIST_ENTRY` 需要 `SetupComm(8192, 4096)`。

### 探測與狀態

- `probe()` 開埠後最多等 1.2 秒，看是否收到含 `#KM ` 的狀態行；收到就採用。
- `read_lines()` 逐字元找 `#KM phone=%d app=%d src=%d flags=%u`，可選 `ios=`。
- 非文字資料（開機 115200 的亂碼）直接跳過。

[S] `io.cpp:330-390`

### 傳送

- 有變化時最快 1 ms 一幀；沒變化每 10 ms 心跳。
- 比較範圍是 `mods` 到 `flags` 之前，`seq` 不參與。
- 一次最多 6 個一般鍵；修飾鍵另計。
- 燒錄前送「全部放開」，並在燒錄期間讓出串口（`paused`／`pause_ack`）。

[S] `io.cpp:421-515`

### 文字指令

`#KMSET ios=0/1` 會夾在幀之間送出，前面先補一個換行，避免接在半截行後面。
[S] `io.cpp:461-463`

## 4. 燒錄

- `flash.cpp` 用 WinHTTP 下載、bcrypt 算 SHA-256／MD5。
- 經 COM 口用 DTR/RTS 進下載模式，換到 460800 寫入（失敗就留在 115200）。
- Windows 沒有內建 zlib，所以用不壓縮的 `FLASH_BEGIN`／`FLASH_DATA`。
- 也支援「按住 BOOT 插上 USB」出現的 `303A:1001`。

[D] `README.md`「Windows 版」1.2.0

## 5. 對 Cardputer 的相容性

| 項目 | 結論 |
|---|---|
| kmlink 幀 | 完全相同，不用改 |
| 狀態行 | 只要 Cardputer 的 UART0 重新映射到 Grove 並維持 2 Mbps，就照常運作 |
| 自動偵測 | 用 CH340/CH343 轉接器即可命中第一輪 |
| DTR/RTS | 轉接器通常沒接，無影響 |
| 燒錄分頁 | 用 COM 口燒錄需要 DTR/RTS 自動下載電路；Grove 上沒有，**這個功能在 Cardputer 上不可用**。要燒錄請用 USB-C（手機 APP 或電腦 esptool） |
| 延遲 | 多 1–4 ms（轉接器），心跳與完整狀態設計可吸收 |

## 6. 建議的轉接器設定

| 設定 | 值 |
|---|---|
| 邏輯電平 | 3.3 V（**不可 5 V**） |
| 鮑率 | 2,000,000 |
| 資料格式 | 8N1、無流量控制 |
| 驅動 latency timer | 若可調（FTDI）設 1 ms；CH340 通常不能調 |
| 接線 | TX↔RX 交叉、GND 共地、**不接 VCC** |
