# Galaxy Capture Tools

[![GitHub stars](https://img.shields.io/github/stars/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=e0a500)](https://github.com/OneUI-Mods/GalaxyCaptureTools/stargazers)
[![GitHub release downloads](https://img.shields.io/github/downloads/OneUI-Mods/GalaxyCaptureTools/total?style=flat-square&color=007ec6)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases)
[![GitHub release](https://img.shields.io/github/v/release/OneUI-Mods/GalaxyCaptureTools?style=flat-square&color=2da44e)](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases/latest)
![Android 15+](https://img.shields.io/badge/Android-15%2B-168454?style=flat-square&logo=android&logoColor=white)

[日本語](../README.md) · [English](../README.en.md) · [한국어](README.ko.md) · [简体中文](README.zh-CN.md) · [繁體中文](README.zh-TW.md) · [Русский](README.ru.md) · [Português (Brasil)](README.pt-BR.md) · [Bahasa Indonesia](README.id.md) · [Türkçe](README.tr.md) · [Español](README.es.md)

Galaxy Capture Tools 是一款實驗性 Vector 模組，用於擴充 Android 原生與三星的螢幕錄影及截圖功能。

Android 15（API 35）以上 · 僅限 64 位元 ARM（`arm64-v8a`） · 最新已簽章正式版 APK 可於 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) 取得。

## 主要功能

### 錄影範圍與旋轉

- 維持開始錄影時的影片尺寸，並隨裝置旋轉將畫面旋轉 90 度以減少黑邊。
- 忽略 180 度翻轉的設定可獨立於黑邊修正開關。
- 可從三星「錄製區域」開啟專用選擇畫面，透過歷史紀錄、完整清單與搜尋選擇應用程式或視窗。
- 可將錄影鎖定於所選的主視窗。

### 音訊

- 錄製單一應用程式時，可選擇僅錄製該應用程式音訊或整個裝置的音訊。
- Android 原生與三星錄影皆支援將通話播放音納入內部音訊（預設關閉）。
- 支援同時錄製媒體與麥克風，或使用揚聲器時優先麥克風；三星錄影亦可調整錄音音量。

### 操作介面與截圖

- 可分別調整錄影工具列、倒數計時以及右側重複顯示的鏡像圖示。
- 將三星錄影指示移至右側後仍可點擊停止錄影（適用直向模式，預設關閉）。
- 降低錄影旋轉或連續截圖時操作介面入鏡的情況。
- 截圖與螢幕錄影限制解除可分開設定（預設皆關閉）。
- 可在遊戲中隱藏截圖工具列，或略過截圖後的自動分析。
- **將儲存後的截圖分析限制為 CPU 10%**（需要 root 權限）：將三星儲存後的分析程序限制在全核心總 CPU 時間的 10%，並以不常駐產生子 Shell 的省電退避監控降低負擔。
- 可讓 Samsung Capture 或 SystemUI 的截圖程序常駐記憶體待命，以減少截圖啟動時間（待命期間會增加 RAM 用量）。
- 在維持 Samsung Capture 待命的同時，於工具列關閉後透過 DexKit 辨識的清理程序自動釋放多餘 GPU／繪圖快取。
- 與三星「螢幕截圖與螢幕錄影 → 自訂設定」保持同步。

自 v0.4.15 起，擷取控制項的玻璃效果改由 [Galaxy Glass Tools](https://github.com/OneUI-Mods/GalaxyGlassTools) 管理，並會自動繼承舊版設定一次。

## 系統需求

安裝需要運行 Android 15（minSdk 35）以上的 64 位元 ARM（`arm64-v8a`）裝置，目標 SDK 為 Android 17（targetSdk 37）。模組需搭配受支援的 root 環境與支援 libxposed API 102 的 Vector。

- **Android 15 / 16 的 Galaxy 裝置**：於相容版本的 Samsung Capture 上支援遊戲中隱藏截圖工具列與略過自動分析；Android 16 於內部結構相符時亦支援螢幕錄影功能。
- **Android 17 / One UI 9 以上 Galaxy 裝置**：不以型號或版本編號硬性限制，而是依功能比對 SystemUI、Samsung Capture 與系統框架的內部結構。驗證紀錄請見 [Android 17 相容性紀錄（日文）](compatibility/android17.md)。

## 安裝與使用

1. 從 [OneUI Mods Manager](https://github.com/OneUI-Mods/OneUIModsManager) 或 [GitHub Releases](https://github.com/OneUI-Mods/GalaxyCaptureTools/releases) 安裝已簽章的正式版 APK。
2. 於 Vector 中啟用模組，並勾選 Android 系統、SystemUI 與 Samsung Capture（在 Android 15/16 僅用截圖功能時只需勾選 Samsung Capture）。
3. 首次載入系統框架時請執行軟重啟。
4. 在應用程式中開啟總開關並選擇所需功能，變更將於下次錄影或截圖生效。

亦可從三星設定的**進階功能 → 螢幕截圖與螢幕錄影 → 自訂設定**直接開啟設定。

### 分頁與外觀

- 提供**共用**、**Galaxy**、**狀態**、**關於**四個分頁（純截圖模式下隱藏共用分頁與自動啟動開關）。
- 支援 Material 3 淺色／深色主題與 **Material You** 動態配色；於**關於 → 開源授權**可全螢幕檢索並複製應用程式（MIT）與相依函式庫授權。

## 支援語言

本應用程式完整支援以下 10 種語言。在 Android 13 以上系統中，亦可透過系統原生的「應用程式語言」設定（設定 → 應用程式 → Galaxy Capture Tools → 語言）單獨指定顯示語言。

- 英文（`en`）
- 日文（`ja`）
- 韓文（`ko`）
- 簡體中文（`zh-CN`）
- 繁體中文（`zh-TW`）
- 俄文（`ru`）
- 葡萄牙文（巴西）（`pt-BR`）
- 印尼文（`id`）
- 土耳其文（`tr`）
- 西班牙文（`es`）

## 開機自動啟動、首次解鎖與更新相容性

- **開機自動啟動**預設開啟，僅還原已勾選功能，不更動總開關、權限或鎖定畫面限制。
- 依賴設定與快取分析結果的 Hook 會在**開機後首次解鎖**時由系統通知觸發初始化，無需輪詢或新增常駐服務。
- 更新目標應用程式後請先開啟一次 Galaxy Capture Tools 完成準備，再重新開啟目標應用程式。模組使用 DexKit 2.3.1 動態定位目標並分應用快取結果，無法唯一辨識的功能會自動略過。

## 穩定性、輕量化與限制

- 強化了 DexKit 探索、崩潰保護（HostGuard / CrashGuard）、SystemUI 主執行緒熱點路徑、音訊／錄影備援邏輯以及儲存後截圖 CPU 限制監控。
- 正式版 APK 僅含 `arm64-v8a` 與 10 種語言，透過 R8 縮減程式碼與資源、排除多餘中繼資料並採用 V2/V3 簽章，減小 APK 體積與目標程序 DEX 記憶體佔用。
- 三星「部分螢幕」模式不套用旋轉修正；部分 DRM 保護內容即使開啟解除限制仍可能顯示黑畫面。
- 通話音訊錄製屬實驗性質，行動通話、藍牙等音訊路徑或應用程式自訂音訊路徑可能無法錄製。

## 停用與崩潰保護

關閉總開關可在保留個別設定下暫停所有擴充；若要徹底停用，請於 Vector 中停用並重新載入目標程序。連續崩潰時 HostGuard 會暫停對應程序的 Hook，排除問題後於**狀態 → 重設崩潰保護**並軟重啟即可恢復（模組或目標應用程式版本變更時自動重設）。

## 開發者資訊與授權

建置步驟、架構與驗證方法請參閱[開發者指南（日文）](development.md)與[建置環境](build-environment.md)。回報問題請至 [Issues](https://github.com/OneUI-Mods/GalaxyCaptureTools/issues) 並附上裝置型號、OS 與目標應用程式版本及重現步驟。

本應用程式依 [MIT 授權](../LICENSE) 釋出，並非三星官方應用程式。

[OneUI Mods 應用程式目錄](https://github.com/OneUI-Mods)

## 支持開發

如果這個專案對你有幫助，歡迎透過 [GitHub Sponsors](https://github.com/sponsors/ryuya0124) 支持我的開發工作。

[![支持開發](https://img.shields.io/badge/Sponsor-EA4AAA?style=for-the-badge&logo=githubsponsors&logoColor=white)](https://github.com/sponsors/ryuya0124)
