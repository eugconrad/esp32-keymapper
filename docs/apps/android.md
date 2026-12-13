# Android APP

原始碼在 `android-app/src/com/diy/keymapper/`，不用 Gradle：`build.sh` 直接呼叫 aapt2／javac／d8／
apksigner，第一次編譯會產生 debug 簽名金鑰。[S] `android-app/build.sh:1-17`

- `minSdkVersion 26`、`targetSdkVersion 33`、`versionName 2.7.6`。[S] `AndroidManifest.xml:3-4`
- 權限：USB host、INTERNET、VIBRATE、SYSTEM_ALERT_WINDOW、FOREGROUND_SERVICE、POST_NOTIFICATIONS。
  [S] `AndroidManifest.xml:5-10`

## 1. USB 連線（`UsbLink.java`）

### 列舉與權限

1. `usb_devices.xml` 用十進位宣告 `12346/16400`（0x303A/0x4010）與 `12346/16405`（0x303A/0x4015），
   插上時 APP 會被喚起。[S] `res/xml/usb_devices.xml`
2. `connect()` 掃描裝置，找 VID/PID 相符者；沒有權限就發 `PendingIntent` 要求。
   [S] `UsbLink.java:146-172`
3. 找到 `USB_CLASS_VENDOR_SPEC` 介面，取第一個 IN／OUT 端點，`claimInterface()`，
   開一條讀取執行緒，然後送 `PING` 與 `GET_PROFILE`。[S] `UsbLink.java:150-170`

### 寫入

`send(cmd, data...)` 組成 `AB CD cmd len_lo len_hi payload`，放進單一執行緒的 `ExecutorService`，
每次 `bulkTransfer` 最多 64 byte，直到送完。[S] `UsbLink.java:225-238`

### 讀取

`readLoop()` 用 `UsbRequest` 非同步讀 64 byte，自己重組 `AB CD` 幀，payload 上限 1024。
接到完整幀後丟回主執行緒處理。[S] `UsbLink.java:241-300`

### 狀態

- `flags`、`proto`、`rev`、`lastWriter`、`handId` 都來自 PING／GET 的回覆。
- `links()` 把旗標換成「訊號鏈通了幾段」，`describe()` 產生給使用者看的文字。
  [S] `UsbLink.java:325-337`

## 2. 鍵位與設定（`Store.java`、`Profile.java`）

- 所有遊戲存在 `SharedPreferences("profiles")` 的 JSON 陣列 `list`，另有 `selected`、`toggle`、
  `cursorHold`。[S] `Store.java:31-48,73-76`
- 每個 `Profile` 保存名稱、搖桿／視角／按鍵、靈敏度、模式、節點；序列化成
  `profile.c` 能解析的 v1/v2/v3 二進位。[S] `Profile.java`、`Store.java:81-130`
- 只有用到 v3 功能（觸發旗標、落點半徑、輪盤隨機框）時才寫 v3，否則寫 v2，
  讓舊韌體仍可讀。[D] `README.md`「格式版本 3」

## 3. 懸浮窗（`OverlayService.java`）

- 懸浮球、全螢幕編輯器、遊戲游標都是不搶焦點的 overlay。
  [S] `OverlayService.java:20-23`
- 每秒 `usb.poll()` 送 PING，並依編輯器狀態送 `CURSOR_ENABLE`、`CURSOR_RATE`、`SET_EDIT`。
  [S] `OverlayService.java:111-116`
- 螢幕旋轉時送 `SET_ROTATION`。[S] `OverlayService.java:134`
- 游標位置由 `0x91` 事件更新，用 `Choreographer` 跟著螢幕刷新移動；1 秒沒更新就隱藏。
  [S] `OverlayService.java:38,65`
- 編輯器保存時把目前 `Profile` 序列化後送 `SET_PROFILE`。[S] `MainActivity.java:1387`

## 4. 燒錄（`Flash.java`、`EspRom.java`、`Firmware.java`）

- 固件清單：`https://chenhaoyue.top/flasher/firmware/manifest.json`，只取 `chipFamily == "ESP32-S3"`
  且只有一個 part 的項目，下載後核對 SHA-256。[S] `Firmware.java:20-74`
- 兩種路徑：
  - **S3-B**：送廠商請求 `0x44` 讓板子重開進 ROM 下載模式（`303A:1001`），同一條 USB 線燒。
  - **S3-A**：接 COM 口，用 DTR/RTS 進下載模式，115200 燒。
  [S] `Flash.java:20-26`
- `EspRom.java` 實作 esptool 的 ROM 路徑：SLIP、SYNC、`FLASH_DEFL_BEGIN/DATA`、`SPI_FLASH_MD5`，
  不上傳 stub。[S] `EspRom.java:11-31`
- 「保留鍵位和設定」模式會跳過資料分區（NVS `0x9000`、`phy_init 0xF000`）。
  [S] `EspRom.java:210-223`
- `boardIs(app, project)` 讀 `esp_app_desc_t` 的專案名稱，避免把 A 板韌體燒進 B 板。
  [S] `EspRom.java:298-330`、`Flash.java:230`

## 5. 對 Cardputer 的相容性

### 可以直接重用

只要韌體保持 `protocol/usb-applink.md` 第 8 節的六項不變，Android APP **不需要重新編譯**。

### 必須注意

| 項目 | 問題 | 建議 |
|---|---|---|
| 燒錄分頁 | 清單指向原廠固件庫，下載的是給 16 MB 開發板的 `touch_side`／`input_side` | 停用該分頁，或用同一份 `Flash`／`EspRom` 改成自架 manifest，指向 Cardputer 的映像 |
| 專案名稱 | `boardIs()` 比對 `esp_app_desc_t` 的 `touch_side` | Cardputer 韌體保持 `project(touch_side)`，就能通過檢查 |
| 映像位址 | APP 假設 `factory` 在 `0x10000` | Cardputer 也維持相同分區表，不需改 |
| USB 序號 | `Flash.rememberB()` 用序號記板子 | 韌體已用 MAC 當序號，每台 Cardputer 都不同，正常 |
| 250 mA 宣告 | 手機 OTG 限流較嚴時可能被拒 | 實測；必要時把 `TUD_CONFIG_DESCRIPTOR(..., 250)` 調低會更容易列舉，但實際耗電不變 |

> APP 的 `Flash` 若真的對 Cardputer 送出 `0x44`，板子會進 ROM 下載模式；此時 APP 會用 esptool
> 協議寫入。這是**可用的 OTA 路徑**，但前提是 manifest 指向正確的 8 MB 映像。**[?]** 需實測。
>
> 進下載模式的機制與 board 無關：`enter_download()` 直接切換 USB PHY、寫
> `RTC_CNTL_FORCE_DOWNLOAD_BOOT` 再重啟（`main.c:204-221`），不吃 sdkconfig 的 console 設定。
> 燒錄完成後由 APP 觸發看門狗重開（`Flash.java`），板子回到正常韌體。

## 6. 不需要修改的證明點

- `UsbLink` 只認 VID/PID 與 vendor 介面，不認晶片型號。
- PING 只檢查 `proto` 與 `flags`，不檢查硬體。
- 鍵位格式由 `Profile.java` 產生，與韌體 `profile.c` 逐 byte 相同，並有 `tests/` 交叉驗證。
- 燒錄以外的所有功能（懸浮窗、編輯器、游標、手勢）都只走 vendor 協議。
