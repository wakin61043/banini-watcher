# Threads / FB 追蹤警報

> 📖 **完整圖文使用說明（含建立 Discord 伺服器與 Webhook 截圖教學）請看 [`docs/GUIDE.md`](docs/GUIDE.md)。**
>
> **電腦版（不用登入 Threads 或 Facebook，透過 Discord 或網頁通知）在 [`pc-watcher/`](pc-watcher/README.md)。** 以下是 Android App 的說明。

追蹤指定的 Threads 與 Facebook 公開帳號／粉專，一有新串文、留言或 FB 文章就在手機上**全螢幕響鈴**（鎖屏時會直接亮屏蓋過鎖定畫面，像鬧鐘一樣）。

## 兩種偵測方式（可同時開）

| | ① 即時模式（攔截通知） | ② 輪詢模式（定時檢查個人頁／公開粉專） |
|---|---|---|
| 原理 | Threads / Facebook App 推播時，本 App 讀到後立刻響鈴 | 背景用內建瀏覽器定時開 `threads.com/@帳號`（含回覆）與 `facebook.com/<粉專>`，比對新內容 |
| 延遲 | 幾乎即時（跟 App 推播一樣快） | 等於檢查間隔（預設 90 秒） |
| 抓得到 | 對方的新**串文**／**FB 貼文**（要在對應 App 開通知鈴鐺） | Threads 新串文＋留言 **＋ Facebook 公開文章（免登入）** |
| 耗電 | 幾乎不耗 | 中等（常駐服務＋定時載入網頁） |
| 需要 | 手機裝 Threads 或 Facebook App，並對該帳號開通知 | FB 免登入（僅限公開頁）；Threads 回覆分頁建議在 App 內登入 Threads |

Threads 的鈴鐺只會推播對方的「貼文」，對方去別人貼文底下留言通常**不會**推播，所以要抓留言請一併開 ②。

## 安裝與設定

1. 把 `ThreadsWatcher.apk` 傳到手機安裝（需允許「安裝未知來源應用程式」）。
2. 打開 App，輸入要追蹤的帳號（不含 @，一行一個）。
3. 依「權限」區逐一授權，直到都是 ✅：
   - **允許本 App 發通知**
   - **通知存取權**：開關若是灰色的，按「App 資訊」→ 右上角 ⋮ →「允許受限制的設定」，再回來開。
   - **全螢幕通知**（Android 14 以上要手動開）
   - **電池不受限制**（輪詢模式必需，否則手機休眠時會停掉）
   - **顯示在其他應用程式上層**（選用）：手機正在使用時，Android 預設只會把全螢幕通知顯示成頂部橫幅（仍會持續響鈴）；開這個權限能讓部分機型直接全屏。
4. 即時模式：到 Threads App 打開該帳號的個人檔案 → 按鈴鐺 → 開啟貼文通知。
5. 輪詢模式：勾「啟用輪詢」，按「登入 Threads」用你自己的帳號登入，登入後按上方「完成」。
6. 按「儲存並套用」，再按「測試全螢幕警報」，然後鎖屏，確認 5 秒後會亮屏響鈴。

輪詢第一次跑會先「初始化」，記下目前已有的貼文，不會響；之後出現的新內容才會響。

## 紀錄與調整

- 下方「紀錄」會列出每一則收到的 Threads 通知原文（✅ = 有比中），以及輪詢的結果。
- 如果對方「按讚你的貼文」「開始追蹤你」這類通知也觸發警報，把紀錄裡看到的字樣（例如「按讚」）填進「排除關鍵字」。
- 如果 Threads 通知裡顯示的是對方的**顯示名稱**而不是帳號，把顯示名稱填進「額外比對關鍵字」。
- 輪詢紀錄出現「沒抓到任何內容」：先按「登入 Threads」重新登入；仍然不行代表 Threads 網頁改版，需要更新 `Web.kt` 裡的擷取腳本。

## 注意

- 輪詢模式屬於非官方的網頁讀取，Threads 改版時可能失效；間隔太短（例如 < 60 秒）可能被 Threads 暫時限制帳號。
- 部分廠牌（小米、OPPO、vivo、華為等）另有「自啟動」「背景執行」限制，需在系統設定把本 App 設為允許，輪詢才不會被殺掉。

## 從原始碼建置（Windows）

```powershell
$env:JAVA_HOME='D:\Tools\jdk21\jdk-21.0.13+9'; $env:GRADLE_USER_HOME='D:\DevCache\gradle'; $env:JAVA_TOOL_OPTIONS='-Djdk.net.unixdomain.tmpdir=D:\DevCache\tmp'; .\gradlew.bat assembleDebug
```

輸出：`app\build\outputs\apk\debug\app-debug.apk`。`JAVA_TOOL_OPTIONS` 那一段是為了避開這台電腦上 Gradle「Unable to establish loopback connection」的錯誤。

## 程式結構

- `ThreadsNotificationListener.kt`：即時模式，攔截 `com.instagram.barcelona` 的通知並比對帳號
- `PollingService.kt` + `Web.kt`：輪詢模式，常駐前景服務＋離屏 WebView 擷取 `/@帳號/post/代碼` 連結
- `AlarmNotifier.kt`：發出全螢幕（full-screen intent）＋持續響鈴的通知
- `AlarmActivity.kt`：鎖屏上顯示的警報畫面，用鬧鐘音量循環響鈴＋震動，可直接打開該貼文
- `MainActivity.kt` / `LoginActivity.kt` / `Prefs.kt` / `Matcher.kt`：設定、登入、儲存與比對
