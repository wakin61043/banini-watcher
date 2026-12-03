# Threads / FB 追蹤警報（電腦版）

> 📖 **新手圖文教學（如何建立 Discord 伺服器、取得 Webhook 網址與儀表板設定截圖）請看 [`docs/GUIDE.md`](../docs/GUIDE.md)。**

**不用登入 Threads 或 Facebook**，在電腦上用背景瀏覽器定時打開指定帳號的公開個人頁／粉專，一有新**串文**、新**留言**或新 **Facebook 文章**，就：

- 傳到你的 **Discord** 頻道（手機裝 Discord 就能收到推播）
- 在**網頁儀表板**跳出全螢幕紅色警報、響鈴，並發出桌面通知

## 需要

- Node.js 20 以上
- 一台一直開著的電腦（Windows / macOS / Linux 都可以，也可以放在雲端主機）

## 開始使用

1. 雙擊 `start.cmd`。第一次會自動安裝套件和瀏覽器核心。
   macOS / Linux 請改執行：`npm install && npx playwright install chromium && npm start`
2. 用瀏覽器打開 <http://127.0.0.1:8787>。
3. 在「設定」填入：
   - **要追蹤的 Threads 帳號**：不含 @，一行一個
   - **也追蹤 Threads 留言**：勾選後會一起檢查對方的「回覆」分頁
   - **要追蹤的 Facebook 公開帳號／粉專**：一行一個，可填帳號名稱（如 `NASA`）、完整網址（如 `https://www.facebook.com/zuck`）或 `profile.php?id=...`
   - **檢查間隔**：預設 60 秒，最短 20 秒
   - **Discord Webhook 網址**：Discord 頻道 → 編輯頻道 → 整合 → Webhook → 新 Webhook → 複製 Webhook 網址
   - **Discord 提及**（選填）：填 `@everyone` 或 `<@你的使用者ID>`，手機 Discord 才會強制推播
4. 按「儲存」，再按「測試 Discord」和「測試網頁警報」確認都收得到。
5. 網頁上方按一次「啟用聲音與通知」。瀏覽器規定要先點一下才能出聲音，每次重新打開頁面都要按一次。

第一次檢查只會記下現有的貼文，不會響；之後新發的才會通知。

## 用手機看網頁版

把 `config.json` 裡的 `"host"` 改成 `"0.0.0.0"` 後重新啟動，終端機會顯示 `http://192.168.x.x:8787` 這樣的網址，手機連同一個 Wi-Fi 就能打開。

- 從手機只能看，不能改設定，避免同一個網路裡的其他人改掉你的設定。
- 手機用 http 開啟時，瀏覽器不允許桌面通知，只有在頁面開著時才會全螢幕響鈴。要在手機上可靠地收到通知，請用 **Discord**。

## 運作方式與限制

- 每次檢查都不需要登入帳號：
  - Threads：開一個未登入的瀏覽器分頁，讀取 `threads.com/@帳號` 和 `threads.com/@帳號/replies`，抓出對方自己的貼文連結、發文時間和內文。
  - Facebook：優先直接透過 Meta 官方公開的 Page Plugin（`facebook.com/plugins/page.php`）讀取粉專最新公開文章（約 0.3 秒，不需開瀏覽器、不易觸發登入牆）；若目標非粉專型公開頁再退回瀏覽器模式。
  - 圖片和影片不下載，所以速度快、耗資源低。
- 只有同時符合下面兩個條件才會通知，避免每次顯示的貼文數量不同而誤報：
  1. 沒看過這篇
  2. 發文時間比這個分頁看過最新的那篇還新，而且在 `maxAgeMinutes`（預設 180 分鐘）以內
- 延遲：最多約「檢查間隔 + 幾秒」。
- 這是讀取公開網頁，不是官方 API。平台改版時可能會失效；間隔太短也可能被暫時擋下。如果某個帳號連續 5 次讀取失敗，Discord 和網頁都會收到警告，恢復正常時也會通知。
- 私人帳號或非公開貼文看不到內容。

## 檔案

| 檔案 | 內容 |
|---|---|
| `config.json` | 設定（網頁上改的設定也會存在這裡） |
| `data/state.json` | 看過的貼文和通知紀錄；刪掉就會重新初始化 |
| `src/scraper.js` | 讀取 Threads 個人頁；Threads 改版時要改這裡 |
| `src/fb-scraper.js` | 讀取 Facebook 公開粉專／帳號；FB 改版時要改這裡 |
| `src/watcher.js` | 定時檢查、判斷哪些是新內容 |
| `src/discord.js` | Discord Webhook 訊息 |
| `src/server.js`、`public/index.html` | 網頁儀表板 |

診斷用：
- Threads：`npm run probe -- 帳號 [replies]`
- Facebook：`npm run probe -- fb 粉專帳號或網址`

## 開機自動執行（Windows）

工作排程器 → 建立基本工作 → 觸發程序選「電腦啟動時」或「登入時」→ 動作選「啟動程式」→ 選 `start.cmd`，「開始位置」填這個資料夾。
