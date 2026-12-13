# kmlink：板間 UART 協議

`common/kmlink/` 只有兩個檔案（`kmlink.h`、`kmlink.c`），不依賴 ESP-IDF，電腦端測試與 Windows 程式
都直接編譯同一份原始碼。[S] `tests/run.sh:5`、`windows-app/build.sh:10`

## 1. 實體層

| 項目 | 值 | 出處 |
|---|---|---|
| 鮑率 | **2,000,000** | `kmlink.h:11` |
| 格式 | 8N1，無流量控制 | `touch-side/main/main.c:427-438` |
| 幀長 | 22 byte（固定） | `kmlink.h:14` |
| 心跳 | 10 ms | `kmlink.h:12` |
| 斷線判定 | 50 ms 沒收到有效幀 | `kmlink.h:13` |
| 方向 | 單向（A→B 或 PC→B）；B 只回文字狀態行 | `main.c:626` |

UART 設定使用 `uart_set_rx_full_threshold(22)` 與 `uart_set_rx_timeout(2)`，也就是收到一整幀或線路
閒置 2 個字元時間就立刻喚醒任務，降低延遲。[S] `main.c:437-438`

## 2. 幀格式

`kmlink_encode()` 的實際佈局：

| 偏移 | 長度 | 欄位 | 說明 |
|---:|---:|---|---|
| 0 | 1 | `SYNC0` = `0xA5` | 幀頭 |
| 1 | 1 | `SYNC1` = `0x5A` | 幀頭 |
| 2 | 1 | `session` | 發送端每次開機隨機；變了代表對方重開，接收端要重設位移基準 |
| 3 | 1 | `seq` | 每幀 +1，只用於除錯 |
| 4 | 1 | `mods` | HID 修飾鍵位元：bit0 左 Ctrl、bit1 左 Shift、bit2 左 Alt、bit3 左 GUI、bit4 右 Ctrl… |
| 5..10 | 6 | `keys[6]` | HID keyboard usage，0 = 空；同時最多 6 個一般鍵 |
| 11 | 1 | `buttons` | bit0 左、bit1 右、bit2 中、bit3 後退、bit4 前進 |
| 12..13 | 2 | `x` | 滑鼠位移**累加值**（小端，溢位回繞） |
| 14..15 | 2 | `y` | 同上 |
| 16..17 | 2 | `wheel` | 滾輪累加值（小端） |
| 18 | 1 | `flags` | `KMLINK_F_*`；高 6 位是 S3-A 的 USB 錯誤計數 |
| 19 | 1 | 保留 | 固定 0 |
| 20..21 | 2 | CRC | CRC-16/CCITT-FALSE，涵蓋 `[2..19]`（18 byte） |

[S] `common/kmlink/kmlink.c:20-31`

CRC 參數：poly `0x1021`、init `0xFFFF`、不反射、xorout 0。[S] `kmlink.c:7-15`

### 為什麼是「完整狀態」而不是事件

- 位移是累加值，接收端自己相減；掉一幀只會少一次位移，不會卡鍵。[S] `kmlink.h:3-5`
- 沒有變化也每 10 ms 送心跳，接收端 50 ms 沒收到就鬆開全部按鍵。[S] `main.c:448,535`
- 這是本專案能容忍 USB-TTL 轉接器抖動與緩衝的關鍵設計。

## 3. 接收端狀態機

`kmlink_feed()` 逐 byte 餵入：

1. 累積到 22 byte 才檢查。
2. CRC 錯 → `crc_errors++`，從第 2 個 byte 開始重新對齊下一個 `A5 5A`。
3. CRC 對 → 解出狀態、清空緩衝、回傳 `true`。

[S] `kmlink.c:33-62`

非幀資料（例如文字指令、開機日誌）會被 `resync` 跳過，所以文字指令可以夾在幀與幀之間。
[S] `kmlink.c:33-41`、`windows-app/src/io.cpp:461-463`

## 4. 文字指令與狀態行

同一條 UART 上還有以換行結尾的 ASCII：

| 行 | 方向 | 作用 | 出處 |
|---|---|---|---|
| `#KM phone=%d app=%d src=%d flags=%u ios=%d` | B → PC，每 0.5 s | 狀態行；Windows 程式據此判斷板子在線 | `main.c:626` |
| `#KMSET ios=0` / `ios=1` | PC → B | 切換 Android／iOS 輸出模式，存檔後重開 | `main.c:279-280` |
| `#KMTEST <ms>` | PC → B | 觸控壓力測試（忽略鍵鼠） | `main.c:281-284` |
| `#KMLOOK <v>` | PC → B | 視角接力測試 | `main.c:285-286` |
| `#KM …` 診斷行 | B → PC，每秒 | 觸控次數、最長間隔、USB 忙、CRC 錯、映射迴圈 | `main.c:638-640` |

`#KM` 狀態行的欄位：

- `phone`：TinyUSB 是否已掛載（`tud_mounted()`）
- `app`：APP 的懸浮窗是否在 3 秒內續期
- `src`：目前採用的來源索引（0 = S3-A / UART1，1 = COM / UART0，-1 = 都沒有）
- `flags`：`app_on_flags()`，bit0 S3-A 在線、bit1 鍵盤、bit2 滑鼠、bit3 編輯中、bit4 遊戲模式、bit5 有鍵位
- `ios`：0 = Android、1 = iOS（舊版 Windows 程式只讀前四個欄位）

[S] `touch-side/main/applink.h:35`、`main.c:626`

## 5. Windows 程式的傳送策略

- 有變化時最快 **1 ms 一幀**；沒變化時每 `KMLINK_KEEPALIVE_MS`（10 ms）一幀。
  [S] `windows-app/src/io.cpp:489-500`
- 比較的是 `mods` 到 `flags` 之前的整段（不含 `seq`），所以只有 `seq` 變不會送。
- 一次按鍵最多送前 6 個一般鍵，修飾鍵另計。[S] `io.cpp:484,489`
- 燒錄前送一幀「全部放開」再關閉串口。[S] `io.cpp:431-439`

## 6. 對 USB-TTL 鏈路的意涵

| 特性 | 影響 |
|---|---|
| 2 Mbps | 轉接器必須支援；CH340/CH343 標稱 2 Mbps、CP2102 2 Mbps、FT232R 3 Mbps、PL2303HX 只有 1.2 Mbps（**不可用**）**[?]** |
| 心跳 10 ms / 逾時 50 ms | 轉接器若一次緩衝超過 50 ms 就會被判斷線；一般 USB 轉接器不會 |
| 完整狀態 | 偶發掉幀只造成一次位移遺失 |
| 文字與二進位混在同一條線 | 轉接器不能做任何字元轉換（必須是 raw） |
| 無硬體流量控制 | 2 Mbps 下若轉接器無法及時排空，會丟 byte；CRC 會擋掉，表現為偶發卡頓 **[?]** |
