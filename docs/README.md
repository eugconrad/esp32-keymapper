# ESP32 Keymapper — 技術文件

本目錄是對 `esp32-keymapper` 工作區（`v0.4.0` 標籤後 10 個 commit，HEAD `4a56574`，APP 2.7.6）
的完整技術整理，以及一份「把 S3-B 換成 M5Stack Cardputer（ESP32-S3，非 ADV）」的改造計畫。

原始碼沒有被修改；本目錄之外的檔案一律唯讀。

## 證據標記

文件中的每個技術結論都盡量附上出處，並用下列標記區分可信度：

| 標記 | 意義 |
|---|---|
| **[S]** | 原始碼確認，附 `檔案:行號` |
| **[D]** | 專案內文件確認（`README.md`、`docs/reference/*`） |
| **[M]** | 廠商程式碼確認（M5Stack 的 M5Unified／M5GFX／M5Cardputer 原始碼） |
| **[?]** | 推論或需要在實機上量測，文件內會寫出要量什麼 |

行號以 HEAD `4a56574` 為準。`docs/reference/` 內的 PDF 沒有被機器解析（環境沒有 `pdftotext`／
`pypdf`），因此資料手冊相關敘述標成 **[D]** 或 **[?]**，不會假裝是逐頁引用。

## 文件索引

| 文件 | 內容 |
|---|---|
| [architecture.md](architecture.md) | 全系統架構、資料流、任務與核心配置、延遲預算、元件重用矩陣 |
| [protocol/kmlink.md](protocol/kmlink.md) | 板間 UART 協議：22 byte 幀、CRC、時序、狀態行、文字指令 |
| [protocol/usb-applink.md](protocol/usb-applink.md) | USB 裝置描述符、HID 觸控／滑鼠、廠商通道協議、控制請求 |
| [protocol/profile-format.md](protocol/profile-format.md) | 鍵位二進位格式 v1/v2/v3、節點格式、輪盤軌跡模型、NVS 鍵 |
| [mapping-engine.md](mapping-engine.md) | 映射引擎：搖桿、視角、按鍵、游標、接力、旋轉 |
| [hardware/original-boards.md](hardware/original-boards.md) | 原設計 S3-A／S3-B 的硬體假設與腳位佔用 |
| [hardware/cardputer.md](hardware/cardputer.md) | Cardputer 完整腳位、電氣特性、與本專案的衝突清單 |
| [apps/android.md](apps/android.md) | Android APP：列舉、權限、協議、懸浮窗、燒錄 |
| [apps/windows.md](apps/windows.md) | Windows 程式：Raw Input、鍵盤鉤子、串口、燒錄 |
| [testing.md](testing.md) | 電腦端測試涵蓋範圍與如何延伸到改造後的板子 |
| [contradictions.md](contradictions.md) | 文件／原始碼／硬體之間的矛盾與待驗證清單 |
| [adaptation-plan.md](adaptation-plan.md) | **改造計畫**：架構決策、重用、必要修改、風險、階段與驗收 |

## 結論摘要（先看這個）

1. 這個專案本來就有「單板＋Windows 電腦」模式：電腦接 S3-B 的 COM 口，以 2 Mbps 送 kmlink 幀，
   手機接 S3-B 的 USB 口。[D] 你的目標架構（PC → USB-TTL → UART → Cardputer → USB → Android）
   **就是這個模式的硬體變體**，不是新架構。
2. 因此 **Android APP 與 Windows 程式都可以完全不改**，前提是韌體保持
   `VID 0x303A / PID 0x4010`、三個介面的描述符佈局、廠商通道協議版本 2、以及 `#KM` 狀態行。
3. 真正要改的只有 S3-B 韌體對硬體的假設：UART 腳位（43/44 → Grove 1/2）、LED 腳位（38 → 21）、
   flash 大小（16 MB → 8 MB）、以及一個很容易被忽略的問題：**UART0 預設腳位 43/44 在 Cardputer 上
   是喇叭 LRCLK 和紅外線 LED**。
4. Cardputer 沒有 PSRAM，但這份韌體完全沒用到 PSRAM（原始碼中沒有任何 `SPIRAM`／`heap_caps`），
   因此可行；8 MB flash 也足夠（現有 app 分區 3 MB）。
5. 最大的硬體風險不是軟體，而是 **供電**：Cardputer 要由手機的 USB OTG 供電（工作電流約 165 mA
   @ 4.2 V，加上充電可能更多），而部分手機的 OTG 限流很保守。這一項必須實測。

詳細的取捨、替代方案（DevKitC-1、RP2040、Wi-Fi 連結）與分階段驗收見
[adaptation-plan.md](adaptation-plan.md)。
