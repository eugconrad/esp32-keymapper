# 矛盾與待驗證清單

這一頁只放「文件說 A、原始碼說 B、或硬體上還不確定」的項目。其他文件描述的是已確認的事實。

## 1. 文件 vs 文件

| # | 項目 | 說法 A | 說法 B | 影響 | 處理 |
|---:|---|---|---|---|---|
| D1 | Cardputer 鍵盤 | 官方規格「56 keys (4 × 14)」 | M5Cardputer 原始碼是 8 × 7 矩陣（74HC138 8 列 × 7 行） | 若要用 Cardputer 鍵盤，必須照 8×7 掃描，再映射回 4×14 | 以 [M] 原始碼為準 |
| D2 | Grove 線色 | `Cardputer.md`：Yellow = G2、White = G1 | M5 常見慣例是 Yellow = SCL | 接 UART 時顏色不重要，**以 G1/G2 標籤為準** | 接線前用電表確認 |
| D3 | RGB LED 腳位 | `Cardputer.md` 的表格把「RGB LED VDD」放在 G38 欄 | M5Unified 的 RGB LED 資料腳是 **GPIO21** | 若照文件用 38，會驅動 LCD 背光 | 以 [M] GPIO21 為準 |
| D4 | 原板 flash 大小 | `README.md` 說硬體是 N8R8／N16R8 | `touch-side/sdkconfig.defaults` 寫 16 MB | 用 N8R8 依現有設定會編不過／燒不進 | 作者實際用的是 N16R8 **[?]** |

## 2. 原始碼 vs Cardputer 硬體

| # | 項目 | 原始碼 | Cardputer | 後果 | 必要處理 |
|---:|---|---|---|---|---|
| S1 | UART0 TX | 43（預設） | 喇叭 LRCLK／麥克風 CLK | 開機日誌驅動喇叭時鐘，可能喀噠 | 重新映射到 GPIO1 |
| S2 | UART0 RX | 44（預設） | 紅外線 LED | 可能漏電或長亮 **[?]** | 重新映射到 GPIO2 |
| S3 | 狀態 LED | 38、48（RMT WS2812） | 38 = LCD 背光 | 背光隨燈號閃爍 | 改成 21，38 設為關 |
| S4 | Flash | 16 MB | 8 MB | 二階 bootloader 拒絕 | 改 `FLASHSIZE_8MB` |
| S5 | LED 註解 | 「DevKitC-1 v1.1 在 38、v1.0 在 48」 | 兩者都不是 LED | 註解誤導 | 文件化，不改碼 |
| S6 | COM 口 | UART0 + 板載橋接晶片 | 沒有橋接晶片 | 「COM 口」模式不存在 | 用 Grove + USB-TTL |
| S7 | UART1 | 17/18 接 S3-A | 17/18 未使用、無接頭 | 不會壞，但永遠沒有來源 | 保留或移除 |
| S8 | USB-Serial-JTAG | IDF 預設開次要 console | 與 TinyUSB 共用 PHY | 原板可用，理論上互相搶 | 建議關閉次要 console |

## 3. 需要實機量測（不確定）

| # | 項目 | 為什麼不確定 | 要量什麼 | 影響 |
|---:|---|---|---|---|
| H1 | 手機 OTG 供電 | 各手機限流差異大；Cardputer 官方工作電流 165.7 mA @ 4.2 V，加充電更高 | USB 電流表量 VBUS 電流；觀察是否重連 | **最大風險** |
| H2 | 電源開關與充電 | 官方下載模式要求「開關 OFF」；FAQ Q8 又說「USB 插著、開關 OFF」時仍在充電 | 開關 OFF／ON 時的 VBUS 電流與系統電壓 | 手機 OTG 的總電流預算（系統＋充電） |
| H3 | USB-C CC 電阻 | StampS3 電路未在專案內 | 量 CC1/CC2 對地 5.1 kΩ | 手機是否啟用 OTG |
| H4 | 背光極性與預設 | 未初始化時 38 浮空 | 上電時背光是否亮；拉低是否熄滅 | 待機功耗 |
| H5 | IR LED 電路 | 不確定是直接驅動還是電晶體 | 44 浮空／上拉／拉低時的電流 | 待機功耗 |
| H6 | 喇叭閒置雜訊 | 放大器可能常開 | 不初始化 I2S 時是否有嘶聲 | 使用者體驗 |
| H7 | 2 Mbps 轉接器 | CH340 標稱 2 Mbps，但廉價品可能不穩 | 10 萬幀 CRC 統計 | 手感／穩定度 |
| H8 | 轉接器邏輯電平 | ESP-01 型轉接器可能有 5V/3.3V 跳線 | 空載量 TX 高電平 | **可能損壞 GPIO** |
| H9 | 映像大小 | 沒有工具鏈與 build 產物 | `idf.py size` | 確認 3 MB 分區夠 |
| H10 | USB 250 mA 宣告 | 手機可能拒絕 | 列舉日誌 | 可能需要調低 |

## 4. PDF 未被機器解析

`docs/reference/esp32_s3_datasheet_en.pdf` 存在（1.0 MB），但環境沒有 `pdftotext`、`pypdf`、
`pdfminer` 或 `fitz`，所以本文件集沒有逐頁引用它。下列事實是通用知識／廠商文件層級：

- ESP32-S3 的 USB D-/D+ 固定是 GPIO19/GPIO20。
- USB-OTG 與 USB-Serial-JTAG 共用同一組 D+/D-。
- GPIO 為 3.3 V，不耐 5 V。
- strapping 腳包含 GPIO0、GPIO3、GPIO45、GPIO46。

若需要逐頁引用，請在有 `pdftotext` 的環境執行：

```sh
pdftotext -layout docs/reference/esp32_s3_datasheet_en.pdf /tmp/s3.txt
```

## 5. 已確認沒有矛盾的地方

- `usb_devices.xml` 的十進位 `12346/16400/16405` 與 `0x303A/0x4010/0x4015` 一致。
- kmlink 的 22 byte 佈局在 `kmlink.c`、`windows-app`、`tests/test_host.c` 三邊一致。
- 鍵位格式在 `profile.c`、`Profile.java`、`profile.js` 三邊一致（由 `tests/run.sh` 保證）。
- Android APP 與韌體的協議版本都是 2（`APP_PROTOCOL_VERSION`）。
