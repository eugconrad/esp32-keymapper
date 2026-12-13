# 映射引擎

`common/mapper/` 是純 C（只有 `libm`），不依賴 ESP-IDF，因此可以在電腦上以 ASan/UBSan 測試。
[S] `tests/run.sh:6`、`windows-app/build.sh` 不含 mapper（PC 端只送原始鍵鼠狀態）

## 1. 介面

```c
void mapper_init(mapper_t *m);
void mapper_release(mapper_t *m);       // 鬆開全部手指（斷線、換鍵位、進編輯）
void mapper_step(mapper_t *m, const profile_t *p,
                 const kmlink_state_t *in, uint32_t now_ms);
bool mapper_code_down(const kmlink_state_t *in, uint8_t code);
void mapper_to_panel(uint8_t rotation, float x, float y, float *px, float *py);
```

[S] `mapper.h:71-80`

呼叫端每秒 1000 次（`xTaskDelayUntil(&wake, 1)`），輸出 8 個觸點給 USB 層。
[S] `touch-side/main/main.c:494-576`

## 2. 觸點槽位

| 槽 | 用途 |
|---:|---|
| 0 | 搖桿 |
| 1 | 視角 |
| 2 | 雙指接力時的第二根視角手指；平常是第一根按鍵 |
| 2..7 | 按鍵（`slot_limit` 可限制，iOS 模式為 6） |

[S] `mapper.h:8,33`

## 3. 搖桿（`step_joystick`）

行為（常數在 `mapper.c:5-17`）：

- 按下方向鍵時，觸點先落在輪盤中心附近（半徑 20 px 內、且不超過 0.15R 的隨機偏移），
  再沿弧線推到對應方向，時間 90–120 ms 隨機，弧度 0.06–0.12 隨機、左右隨機。
- 改向時從目前位置接續，每移動一個半徑約 40 ms，同樣走弧線。
- 推到底後在 5 px（且 ≤ 0.04R）的小圓內持續隨機緩動，每段 70–160 ms，讓遊戲持續收到移動事件。
- 放開立即抬起；若正在奔跑，先花 60 ms 拉回中心、停 20 ms 再抬起，避免遊戲鎖定自動奔跑。
- 支援「輪盤隨機框」：每次按下時中心在框內隨機（v3）。
- 支援「手勢模型」：若 `hand` 有推出軌跡，改用錄製的軌跡混合播放（見下節）。

[S] `mapper.c:5-17,203-315`

### 手勢模型播放

`hand_ready()` 檢查是否有推出軌跡；`hand_segment()` 從 32 條中挑兩條、依時間混合
`along/side`，再換算成目標點；`joy_arc` 讓轉向沿圓弧走，不切過輪盤內部。
[S] `mapper.c:136-201`

## 4. 視角（`step_look`）

- 滑鼠位移乘上 `sens_x/sens_y` 後累積，超過視角區域邊界就換手。
- 換手方式：
  - `LOOK_SINGLE`：抬起、在另一側重新按下。
  - `LOOK_RELAY`：第二根手指先按下，重疊 12–24 ms 後才抬起第一根（iOS 模式拉長到 30–45 ms）。
  - `LOOK_STEADY`：抬起、按下各停 18 ms，給會漏掉快速抬按的遊戲。
- 到邊界後抬起 12 ms 再按下；按下後停 4 ms 才開始移動，避免按下與位移被併成一步。
- 滑鼠停止 300 ms 後抬起視角手指。
- 換手期間累積的位移分 12 步補完（iOS 為 3 步）；`relay_follow` 讓新指在重疊期間也跟著動。
- 追蹤近期速度（8 ms 與 50 ms 平均）來決定提前換手的距離。

[S] `mapper.c:18-27,316-426`

README 記載的實測結論：轉得越快越常在邊緣換手；建議先提高遊戲內視角靈敏度、降低 APP 靈敏度、
放大視角區域，並使用雙指接力。[D] `README.md`「快速轉向卡頓」

## 5. 按鍵（`press_node` / `step_flagged`）

- `alloc_slot()` 配置空閒槽位（從 2 開始，避開搖桿與視角）。
- `NODE_HOLD`：按下佔用槽位，放開釋放。
- `NODE_TOGGLE`：第一次按下鎖定，再按一次釋放。
- `NODE_SWIPE`：按下時在 120 ms 內從 (x,y) 滑到 (x2,y2)。
- `NODE_MENU`：按住超過 200 ms 後，滑鼠位移改成拖動同一根手指，限制在 `x2` 半徑內；
  放開即抬起。
- `NODE_BAG`：`bag_open` 位元記錄每一鍵目前是開還是關，輪流點兩個座標。
- 觸發旗標（tap press / tap release / repeat / hold first）由 `step_flagged` 實作；
  每次點擊至少按住 25 ms、抬起至少 20 ms，連點最短 45 ms。
- 落點隨機：每次按下在節點半徑內取一次偏移（預設 5 px），按住期間固定；滑動鍵的起終點一起平移。

[S] `mapper.c:28-33,427-560`

## 6. 游標

- `cursor_enabled`：APP 懸浮窗在 3 秒內續期，或 iOS 模式。
- `cursor_on`：由 `toggle_code` 切換（或按住顯示）。
- 兩種模式：
  - **虛擬游標**（Android）：游標期間仍輸出觸點，點擊由觸控完成；APP 只負責畫箭頭（`0x91`）。
  - **系統游標**（iOS）：`cursor_system = true`，游標期間不出觸點，位移與左鍵改走滑鼠集合。
- 點擊落點加 2 px 隨機偏移。

[S] `mapper.h:18-23,44-46`、`mapper.c:33-34`

## 7. 旋轉

`mapper_to_panel(rotation, x, y, &px, &py)` 把「遊戲畫面方向」的比例換成「手機直放方向」，
因為 Android 觸控螢幕的座標永遠是直放方向。
[S] `mapper.h:79`、`mapper.c:85-95`

APP 在螢幕旋轉時送 `0x05 SET_ROTATION`，韌體更新 `profile.rotation`。
[S] `applink.h:12`

## 8. 確定性與隨機

- 隨機數用 `mapper.offset_seed`（開機時以 `esp_timer_get_time()` 初始化），
  `offset_sample()`／`disc_sample()` 產生落點偏移。[S] `mapper.c:96-118`、`main.c:589`
- 因為是偽隨機，電腦端測試可以重現大部分行為，但時間相關的行為（換手、補步）需要固定 `now_ms`。
- `tests/test_mapper.c` 已涵蓋搖桿、視角、按鍵、接力、背包、旗標等路徑。[S] `tests/run.sh:6`

## 9. 移植注意

映射引擎完全沒有硬體假設，唯一的外部輸入是：

- `kmlink_state_t`（HID 修飾鍵、6 鍵、滑鼠按鍵、累加位移、滾輪）
- `profile_t`
- `now_ms`（單調遞增毫秒）

因此在 Cardputer 上，只要能把「PC 的 kmlink 幀」或「Cardputer 自己的鍵盤」餵成同一個結構，
映射行為與原板完全相同。
