# USB 裝置與廠商通道協議

韌體在 `touch-side/main/usb.c`（描述符與 HID 送出）與 `touch-side/main/applink.c`（廠商通道）。
Android APP 端在 `android-app/src/com/diy/keymapper/UsbLink.java`。

## 1. 裝置描述符

| 欄位 | 值 | 出處 |
|---|---|---|
| `bcdUSB` | 0x0200（USB 2.0 Full Speed） | `usb.c:117` |
| `idVendor` | **0x303A**（Espressif） | `usb.c:14,119` |
| `idProduct` | **0x4010**（Android 模式）／**0x4015**（iOS 模式） | `usb.c:15-16` |
| `bcdDevice` | 0x0110 | `usb.c:119` |
| 字串 | "CHY Lab" / "Input Bridge" / 晶片 MAC（12 位大寫 hex）/ "Config" | `usb.c:123,185-189` |
| 序號 | eFuse MAC，APP 用它記住「這塊板」 | `usb.c:185-189` |

**這三個數字（VID、PID、序號來源）是 Android APP 相容性的第一道鎖**：
`UsbLink.java:18-20` 寫死 `VID=0x303A`、`PID=0x4010`、`PID_IOS=0x4015`，
`res/xml/usb_devices.xml` 用十進位 `12346/16400` 與 `12346/16405` 宣告 USB 附加意圖。

## 2. 組態描述符（Android 模式）

```
Configuration 1: 3 介面，bMaxPower = 250 mA（TUD_CONFIG_DESCRIPTOR(..., 0, 250)）

介面 0  HID 觸控   EP 0x81 IN, 64 B, interval 1 ms
介面 1  HID 滑鼠   EP 0x82 IN, 16 B, interval 1 ms
介面 2  Vendor     EP 0x03 OUT 64 B / EP 0x83 IN 64 B
```

[S] `usb.c:126-131`

建置時必須有：

```
CONFIG_TINYUSB_HID_COUNT=2
CONFIG_TINYUSB_VENDOR_COUNT=1
```

[S] `touch-side/sdkconfig.defaults`

### APP 如何找到通道

`UsbLink.connect()` 掃描所有介面，取**第一個 class = `USB_CLASS_VENDOR_SPEC`** 的介面，
再取該介面的第一個 IN 與第一個 OUT 端點。[S] `UsbLink.java:150-160`
這代表：

- 介面順序可以改，但**不能沒有 vendor 介面**。
- 端點大小建議維持 64 B；APP 的 `bulkTransfer` 每次最多送 64 B，讀取緩衝也是 64 B。
  [S] `UsbLink.java:257-268,271-300`

## 3. HID 觸控描述符

- Usage Page Digitizer、Usage Finger，8 個 Finger collection（`MAPPER_SLOTS = 8`）。
- 每個手指：Tip Switch（1 bit）、7 bit 填充、Contact ID（8 bit，0..7）、X/Y 各 16 bit（0..32767）。
- 另有 Report ID 2（`RID_MAXCOUNT`）Feature Report 回報 `MAPPER_SLOTS`。
- 報告結構 `touch_report_t`：8 × {tip, id, x, y(16)} + count，共 49 byte，加 Report ID 後 50 byte。
  [S] `usb.c:26-43,55-61`

座標換算：`coord(v) = round(clamp(v,0,1) * 32767)`，輸入是**手機直放方向**的比例。
[S] `usb.c:208`

送出規則：

- 只送「有變化或按著」的手指；剛抬起的手指明確送一次 `tip=0`。
- 內容沒變且按著時，每 20 ms 補送一次（`KEEPALIVE_MS`）。
- 只移動時受 `min_ms`（鍵位的 `touch_ms`）限制；按下／抬起一律立刻送。
  [S] `usb.c:315-345`

### 為什麼是 8 指而不是 5 指

`MAPPER_SLOTS=8`，第 0 槽是搖桿、第 1 槽是視角、2..7 是按鍵；雙指接力時第 2 槽也給視角。
[S] `common/mapper/mapper.h:8`

## 4. HID 滑鼠／鍵盤（保留但 Android 模式不送）

介面 1 內有兩個 Report ID：

- `RID_MOUSE = 1`：5 個按鍵位元 + 16 bit 相對 X/Y + 8 bit 滾輪。
- `RID_KEYBOARD = 2`：8 bit 修飾鍵 + 6 個 usage。

[S] `usb.c:43-59`

README 記載 Android 2.0 起不再當普通滑鼠鍵盤（多數遊戲不認），只有 iOS 模式會用滑鼠集合。
[D] `README.md`「APP 2.0」節

## 5. iOS 模式（本改造不需要，但協議上存在）

- PID 改 0x4015，只有 1 個 HID 介面（滑鼠 + 7 指觸控板 + Scan Time），bMaxPower 100 mA。
- 觸控板座標 0..4095，固定 7 格，第 7 格留給「墊底手指」。
- 沒有 vendor 介面，所以 iPhone 上沒有 APP 通道。

[S] `usb.c:63-110,133-138`

## 6. 廠商通道協議

### 幀格式

```
AB CD <cmd> <len_lo> <len_hi> <payload…>      len ≤ 1024
```

[S] `applink.c:23`、`applink.h:2`

### 命令表

| 命令 | 方向 | 內容 | 回覆 |
|---|---|---|---|
| `0x01` SET_PROFILE | APP→板 | profile 二進位 | `0x81 [結果]`（1 成功／0 格式錯／2 已套用但存檔失敗） |
| `0x02` GET_PROFILE | APP→板 | 無 | `0x82 [profile]`（可能為空） |
| `0x03` SET_EDIT | APP→板 | `[0/1]` | 無；進入編輯模式後需每秒 PING，否則 3 秒退出 |
| `0x04` PING | APP→板 | 無 | `0x84 [版本, 旗標, 鍵位版本, 最後寫入者]` |
| `0x05` SET_ROTATION | APP→板 | `[0..3]` | 無 |
| `0x06` CURSOR_ENABLE | APP→板 | `[0/1]`，每秒續期 | 無 |
| `0x07` CURSOR_RATE | APP→板 | `[30..240]` fps | 無 |
| `0x08` SET_HAND | APP→板 | 手勢模型（`hand.h`） | `0x88 [結果]` |
| `0x09` GET_HAND | APP→板 | 無 | `0x89 [id(4), 條數]` |
| `0x90` KEY_EVENT | 板→APP | `[code, 1=按下/0=鬆開]` | — |
| `0x91` CURSOR | 板→APP | `[flags, x(16), y(16)]` | — |

[S] `applink.h:6-21`

### PING 旗標

| bit | 意義 |
|---:|---|
| 0 | S3-A（或 PC）在線 |
| 1 | 鍵盤已連接 |
| 2 | 滑鼠已連接 |
| 3 | 編輯模式 |
| 4 | 遊戲模式（有鍵位且不在編輯） |
| 5 | 有鍵位 |

APP 的 `describe()` 就是照這幾個 bit 顯示訊號鏈；Windows 程式在線時 bit0..2 都會是 1。
[S] `UsbLink.java:links()/describe()`、`applink.h:6`

### 游標事件

`0x91` 的 `flags`：bit0 = 顯示、bit1 = 按下。APP 的懸浮視窗據此畫箭頭，按下時變綠。
[S] `OverlayService.java:49-66`

## 7. 控制請求（不經 vendor 介面）

| `bmRequestType` | `bRequest` | `wValue` | 作用 |
|---|---|---|---|
| 0x40 | `0x4D` (`USB_REQ_SET_MODE`) | 0 = Android、1 = iOS | 存檔後重新開機 |
| 0x40 | `0x44` (`USB_REQ_DOWNLOAD`) | 0 | 重新開機進 ROM 下載模式（USB-Serial-JTAG，VID/PID `303A:1001`） |

[S] `usb.c:157-166`、`applink.h:46-49`

APP 看到 `0x4015`（iOS 模式）會自動送 `0x4D` 切回 Android，板子重開。
[S] `UsbLink.java:20,105-140`

## 8. 韌體移植時不能動的東西

1. `VID 0x303A`、`PID 0x4010`。
2. 至少一個 `USB_CLASS_VENDOR_SPEC` 介面，含一 IN 一 OUT bulk 端點。
3. vendor 幀頭 `AB CD`、長度小端、payload ≤ 1024。
4. `APP_PROTOCOL_VERSION = 2` 與 PING 回覆的四個 byte。
5. 觸控 HID 的 Report ID 1、8 指、座標 0..32767。
6. 序號使用晶片 MAC（APP 用它辨識板子）。

只要這六項不變，Android APP 不需重新編譯就能直接使用。
