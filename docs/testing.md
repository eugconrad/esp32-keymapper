# 測試

## 1. 電腦端測試

執行 `sh tests/run.sh`。需要 `cc`（含 ASan/UBSan）、`node`、以及 `.tools/android/jdk`。
[S] `tests/run.sh:1-4`

| 步驟 | 測試 | 涵蓋 | 出處 |
|---:|---|---|---|
| 1 | `test_host.c` + `kmlink.c` + `mouse_parser.c` | kmlink 編碼／解碼、CRC、滑鼠 HID 描述符解析（含真實 MCHOSE A5 V2 Ultra 描述符） | `run.sh:5` |
| 2 | `test_mapper.c` + mapper/profile/hand | 搖桿、視角、接力、按鍵、背包、觸發旗標、旋轉 | `run.sh:6` |
| 3 | `Dump.java` | APP 把 5 份鍵位與 1 份手勢模型寫成二進位 | `run.sh:8-9` |
| 4 | `SpringCheck.java` | 彈簧動畫數學 | `run.sh:10-11` |
| 5 | `web_hand.js` | 網頁版手勢取樣與 APP 逐 byte 相同、模擬誤差 | `run.sh:12` |
| 6 | `test_profile.c` | C 端解析 APP 寫的鍵位／手勢，含 v1/v2/v3 與錯誤拒絕 | `run.sh:13` |
| 7 | `web_profile.js` | 網頁版鍵位編碼與 APP 逐 byte 相同、讀回再寫一模一樣 | `run.sh:14` |

第 3–7 步形成一個**三邊一致性**的閉環：Java（APP）→ C（韌體）→ JS（網頁），
任何一邊改格式都會被擋下。這是改造時最好的回歸保護。

`test_host.c` 的滑鼠描述符測試特別有價值：它證明 `mouse_parser` 能處理真實電競滑鼠的
多 Report ID、16 bit 位移與 8 bit 滾輪。[S] `tests/test_host.c:19-26`

## 2. 沒有被測試到的部分

| 區域 | 風險 |
|---|---|
| TinyUSB 描述符與實際列舉 | 只能靠實機（手機）驗證 |
| UART 2 Mbps 的實際誤碼率 | 沒有硬體迴路測試 |
| 映射的即時性（1 kHz 迴圈、USB 忙碌） | 只有實機診斷行 |
| 電源、發熱、USB OTG 限流 | 純硬體 |
| Wi-Fi 熱點與網頁 | 只有實機 |
| 燒錄流程 | `FlashTty.java` 可在電腦上對真板子測，但不在 `run.sh` 內 |

## 3. 改造時建議新增的測試

| 測試 | 方法 | 通過標準 |
|---|---|---|
| UART 迴路 | 把 Grove G1/G2 短路，韌體送 10 萬幀並統計 `crc_errors` | 0 錯誤（或 < 1e-4） |
| 2 Mbps 轉接器 | 用最終轉接器送 10 萬幀，統計 CRC | 與迴路相同等級 |
| 開機腳位安全 | 示波器看 38／43／44 在復位後 500 ms 內 | 38 不亮、43 不持續跳動、44 不導通 |
| USB 描述符 | `adb shell lsusb -v` 或手機上的 USB 資訊 | VID/PID/3 介面/EP 與 `protocol/usb-applink.md` 一致 |
| 狀態行 | 開串口後 1.5 秒內 | 收到 `#KM phone=… app=… src=… flags=…` |
| 觸控回報率 | 韌體診斷行 | 與鍵位設定的 `touch_ms` 相符 |
| 鍵位三邊一致 | `sh tests/run.sh` | 全綠 |

## 4. 實機驗收腳本（建議）

1. 燒錄後插上手機：手機應出現「USB 裝置已連接」，APP 的訊號鏈顯示「S3-B 正常」。
2. 寫入一份鍵位，確認 APP 回「已寫入」且重插後仍在（NVS）。
3. 開編輯模式，確認觸控停止、按鍵事件有回報（`0x90`）。
4. 進遊戲：搖桿、視角、按鍵、奔跑、背包、多功能鍵、游標逐項測試。
5. 網頁：按 G0 開熱點，手機連上 `http://192.168.4.1/CHY.html`，確認鍵位可讀寫。
6. 長跑 30 分鐘，觀察是否掉線、發熱、電量。
