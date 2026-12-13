# 鍵位與手勢的二進位格式

韌體解析在 `common/mapper/profile.c`、`common/mapper/hand.c`；APP 產生端在
`android-app/src/com/diy/keymapper/Profile.java`、`Hand.java`；網頁端在 `touch-side/web/profile.js`、
`hand.js`。三邊逐 byte 相同，並由 `tests/` 交叉驗證。[S] `tests/run.sh:8-12`

所有多 byte 欄位都是**小端序**，座標是「遊戲畫面方向」的比例 0..65535（0 = 左／上）。
[S] `profile.h:1-2`

## 1. 標頭

| 偏移 | 型別 | 欄位 | 版本 | 說明 |
|---:|---|---|---|---|
| 0 | char | `'K'` | 1+ | magic |
| 1 | char | `'M'` | 1+ | magic |
| 2 | u8 | version | 1+ | 1 / 2 / 3 |
| 3 | u8 | rotation | 1+ | Android `Surface.ROTATION_*`，0..3 |
| 4 | u8 | toggle_code | 1+ | 呼出游標的 HID code，`CODE_NONE` = 無 |
| 5 | u8 | node_count | 1+ | ≤ 40 |
| 6 | u16 | screen_w | 1+ | 遊戲方向像素寬（不可為 0） |
| 8 | u16 | screen_h | 1+ | 遊戲方向像素高（不可為 0） |
| 10 | u8 | joy_up | 1+ | 搖桿上對應的 HID code |
| 11 | u8 | joy_left | 1+ | 左 |
| 12 | u8 | joy_down | 1+ | 下 |
| 13 | u8 | joy_right | 1+ | 右（四個都 0 = 不用搖桿） |
| 14 | u16 | joy_x | 1+ | 輪盤中心 x |
| 16 | u16 | joy_y | 1+ | 輪盤中心 y |
| 18 | u16 | joy_r | 1+ | 輪盤半徑（相對螢幕高度） |
| 20 | u16 | look_x | 1+ | 視角區域左上 x |
| 22 | u16 | look_y | 1+ | 視角區域左上 y |
| 24 | u16 | look_w | 1+ | 寬（0 = 不用視角） |
| 26 | u16 | look_h | 1+ | 高 |
| 28 | u16 | sens_x | 1+ | 每滑鼠計數的 x 像素，256 = 1 px |
| 30 | u16 | sens_y | 1+ | 同上 y |
| 32 | u8 | look_mode | 1+ | `LOOK_SINGLE/RELAY/STEADY`，未知值當 0 |
| 33 | u8 | sprint_off | 1+ | 非 0 = 關閉奔跑（APP 1.4 寫過） |
| 34 | u16 | sprint_percent | 1+ | 奔跑鈕距離，110..800（% 半徑），0 = 不用 |
| 36 | u16 | cursor_x | 2+ | 游標出現位置 x |
| 38 | u16 | cursor_y | 2+ | 游標出現位置 y |
| 40 | u8 | sprint_angle | 2+ | 斜跑角度 0..80 |
| 41 | u8 | touch_ms | 2+ | 觸控回報最短間隔 ms，0 = 不限（上限 20） |
| 42 | u8 | flags | 2+ | bit0 游標按住才顯示、bit1 切換式奔跑、bit2..7 游標靈敏度 |
| 43 | u8 | steps | 3 | 步驟序列數，**目前必須為 0** |
| 44 | u16 | joy_range_x | 3 | 輪盤隨機框 x |
| 46 | u16 | joy_range_y | 3 | y |
| 48 | u16 | joy_range_w | 3 | 寬（0 = 固定輪盤） |
| 50 | u16 | joy_range_h | 3 | 高 |

標頭長度：v1 = **36**、v2 = **44**、v3 = **52**。[S] `profile.h:10-12`

`[42]` 的游標靈敏度編碼：`0` = 1 倍；`1..63` = `2^((v-32)/16)`，約 0.26～3.8 倍。
[S] `profile.c:37`

## 2. 節點

v1／v2 每個節點 **10 byte**：

| 偏移 | 欄位 |
|---:|---|
| 0 | type（1..5） |
| 1 | code（HID usage 或 `CODE_MOUSE_*` / `CODE_WHEEL_*`） |
| 2 | x（u16） |
| 4 | y |
| 6 | x2 |
| 8 | y2 |

v3 每個節點 **18 byte**，前 10 byte 相同，再接：

| 偏移 | 欄位 | 說明 |
|---:|---|---|
| 10 | flags | `NF_*`，遮罩 0x0F |
| 11 | radius | 落點隨機半徑（設定畫面像素），0 = 預設 5 |
| 12 | hold_ms | `NF_HOLD_FIRST` 的等待時間 |
| 14 | repeat_ms | `NF_REPEAT` 的間隔（韌體下限 45 ms） |
| 16 | step_start | 步驟序列起點，目前必須 0 |
| 17 | step_count | 目前必須 0 |

[S] `profile.h:13-16,54-60`、`profile.c:53-62`

### 節點型別

| 值 | 名稱 | 行為 |
|---:|---|---|
| 1 | `NODE_HOLD` | 按住 = 手指按住 |
| 2 | `NODE_TOGGLE` | 按一下按住、再按一下鬆開 |
| 3 | `NODE_SWIPE` | 按下時從 (x,y) 滑到 (x2,y2) |
| 4 | `NODE_MENU` | 短按點擊；長按後滑鼠拖動同一根手指（x2 = 半徑、y2 = 靈敏度） |
| 5 | `NODE_BAG` | 背包：第一次點 (x,y) 開、再點 (x2,y2) 關，輪流 |

[S] `profile.h:26-33`

### 觸發旗標（只對 `NODE_HOLD`、非滾輪有效）

| 位 | 名稱 | 行為 |
|---:|---|---|
| 0 | `NF_TAP_PRESS` | 按下先點一下，再按住 |
| 1 | `NF_TAP_RELEASE` | 按住時不動，放開才點一下（優先於其他旗標） |
| 2 | `NF_REPEAT` | 按住期間連點 |
| 3 | `NF_HOLD_FIRST` | 按住 `hold_ms` 後才生效，提早放開不算 |

背包鍵的 bit0 另有 `NF_BAG_HOLD` 的意義（按住開、放開關）。
[S] `profile.h:37-45`

## 3. 驗證規則

`profile_parse()` 會拒絕：

- 長度小於 36、magic 不對、版本不在 1..3。
- `len != 標頭長度 + node_count × 節點長度`（多一個尾 byte 也不接受）。
- `rotation > 3`、`node_count > 40`、`screen_w/h == 0`。
- v3 的 `steps != 0` 或節點 `step_count != 0`。
- 節點型別超出該版本允許範圍（v1 沒有 `NODE_BAG`）。

[S] `profile.c:19-33`

失敗時 `*out` 不變，APP 會收到 `0x81 0x00`。

## 4. 輪盤手勢模型（`hand_t`）

標頭 16 byte，之後每條軌跡 35 byte，最多 32 條：

```
[0] 'H'  [1] 'D'  [2] 版本 2  [3] 條數 n
[4..7]   id（u32，APP 產生）
[8..9]   drift_r（萬分之一半徑）
[10..11] drift_ms
[12..13] 推出時間 ms（0 = 照錄的速度）
[14..15] 轉向時間 ms
```

每條 35 byte：

```
[0]      type（0 推出 / 1 轉向）
[1]      ms ÷ 4
[2]      dist（百分之一半徑）
[3..18]  along[16]（÷200）
[19..34] side[16]（有號，÷400）
```

`n = 0` 表示清除模型、回到內建輪盤動作。[S] `hand.h:34-38`、`hand.h:8-14`

## 5. NVS 儲存

| namespace | key | 型別 | 內容 | 出處 |
|---|---|---|---|---|
| `keymap` | `profile` | blob | 整份鍵位 | `main.c:82-85` |
| `keymap` | `writer` | u8 | 1 = APP、2 = 網頁 | `main.c:85` |
| `keymap` | `hand` | blob | 手勢模型 | `main.c:114-116` |
| `usb` | `ios` | u8 | 0/1 輸出模式 | `main.c:175-187` |
| `usb` | `dummy` | u32 | iOS 墊底手指（x 高 16 位、y 低 16 位） | `main.c:303-318` |
| `wifi` | — | — | 熱點 SSID／密碼 | `web.c:234-247,408` |

分區表把 NVS 放在 `0x9000`、大小 `0x6000`（24 KB）；鍵位 772 B、手勢 1136 B，綽綽有餘。
[S] `touch-side/partitions.csv`

> 改分區表時**不可移動 NVS 位址**，否則使用者板上的鍵位會消失。
> [S] `partitions.csv:1` 的註解
