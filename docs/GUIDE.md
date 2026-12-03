# Banini Watcher 使用說明（含 Discord 伺服器與 Webhook 圖文教學）

**Banini Watcher** 是一個免登入追蹤指定 **Threads**（串文＋留言）與 **Facebook 公開粉專／公開帳號** 新文章的即時監控工具，提供：

- **電腦版（`pc-watcher`）**：背景定時檢查，偵測到新動態時透過 **Discord 推播**（手機裝 Discord 即可即時收到通知）並在**網頁儀表板**全螢幕紅屏響鈴＋桌面通知。
- **Android 手機版（`ThreadsWatcher.apk`）**：支援攔截 Threads / Facebook App 通知，與背景定時輪詢，鎖屏時直接亮屏全螢幕響鈴。

---

## 目錄

1. [事前準備](#1-事前準備)
2. [建立 Discord 伺服器與 Webhook（圖文教學）](#2-建立-discord-伺服器與-webhook圖文教學)
3. [啟動電腦版並完成儀表板設定](#3-啟動電腦版並完成儀表板設定)
4. [手機 Discord 推播提醒設定](#4-手機-discord-推播提醒設定)
5. [Android App 安裝簡介](#5-android-app-安裝簡介)
6. [常見問題與排錯](#6-常見問題與排錯)

---

## 1. 事前準備

- **作業系統**：Windows 10 / 11（亦支援 macOS / Linux）
- **Node.js**：20 以上（可到 [nodejs.org](https://nodejs.org/) 下載 LTS 版本）
- **Discord 帳號**：電腦版或網頁版 Discord（[discord.com/app](https://discord.com/app)），以及手機安裝 Discord App（用來收推播）

下載本專案：

```powershell
git clone https://github.com/wakin61043/banini-watcher.git
cd banini-watcher\pc-watcher
```

（或直接在 GitHub 頁面點右上角綠色 **Code → Download ZIP** 解壓縮。）

---

## 2. 建立 Discord 伺服器與 Webhook（圖文教學）

建議為通知建立一個**專屬的私人 Discord 伺服器**，這樣只會收到你設定的追蹤警報，不會跟其他聊天群組混在一起。

### 步驟 1：新增伺服器並選擇「親自建立」

1. 打開 Discord（桌面版或網頁版），在最左側伺服器列的下方點 **`＋`（新增伺服器）**。
2. 在跳出的視窗中，點選 **「親自建立」**（Create My Own）。

![步驟 1：點左側＋新增伺服器並選擇親自建立](images/01-discord-add-server.png)

---

### 步驟 2：命名並建立私人伺服器

3. 選擇 **「僅供我和我的朋友使用」**（For me and my friends）。
4. 輸入方便辨識的伺服器名稱（例如：`巴逆逆追蹤警報`）。
5. 點擊藍色按鈕 **「建立」**（Create）。

![步驟 2：選擇僅供我和我的朋友使用、命名並建立](images/02-discord-create-server.png)

---

### 步驟 3：打開文字頻道的「編輯頻道」

6. 進入剛建立好的伺服器，把滑鼠移到左側文字頻道 **`# 一般`** 上，點擊右側出現的 **齒輪圖示（編輯頻道）**。

> 小技巧：如果你想把 Threads 和 FB 分開，也可以按「文字頻道」旁的 `+` 多建幾個頻道（例如 `#threads警報`、`#fb警報`），再各自建立 Webhook。

![步驟 3：滑鼠移到 # 一般 點右側齒輪編輯頻道](images/03-discord-edit-channel.png)

---

### 步驟 4：建立並複製 Webhook 網址

7. 在頻道設定的左側選單點擊 **「整合」**（Integrations）。
8. 在右側 Webhook 區塊點擊 **「建立 Webhook」**（或 **「新 Webhook」**）。
9. 展開新建的 Webhook 卡片，可自行修改名稱（例如 `Threads / FB 追蹤警報`），確認頻道為 `# 一般`，然後點擊 **「複製 Webhook 網址」**（Copy Webhook URL）。

![步驟 4：進入整合建立並複製 Discord Webhook 網址](images/04-discord-create-webhook.png)

> ⚠️ **安全提醒**：Webhook 網址（格式如 `https://discord.com/api/webhooks/數字/密鑰`）相當於該頻道的發話密碼，**請勿公開分享或上傳到 GitHub**。本專案的 `pc-watcher/config.json` 已加入 `.gitignore`，不會被 Git 上傳。

---

## 3. 啟動電腦版並完成儀表板設定

### 啟動監控程式

- **首次啟動**：到 `pc-watcher` 資料夾雙擊 **`start.cmd`**。第一次會自動安裝套件與 Playwright Chromium 核心（約 1–2 分鐘）。
- **之後重新啟動**（或遇到 `8787` port 被佔用時）：直接雙擊 **`restart.cmd`**，它會自動關閉舊的監控程序再重新啟動。
- macOS / Linux 請在 `pc-watcher` 目錄執行：
  ```bash
  npm install && npx playwright install chromium && npm start
  ```

啟動成功後，用瀏覽器打開 **<http://127.0.0.1:8787>**。

### 儀表板設定步驟

![步驟 5：Banini Watcher 網頁儀表板設定說明](images/05-watcher-dashboard.png)

1. **步驟 A（啟用網頁警報）**：點上方紅框的 **「啟用聲音與通知」**，允許瀏覽器播放警報音與顯示桌面通知（之後分頁放背景即可）。
2. **填入要追蹤的帳號**：
   - **Threads 帳號**：填不含 `@` 的帳號名稱，一行一個（例如 `banini31`）；若想連對方去別人貼文底下的留言一起抓，請勾選「也追蹤 Threads 留言」。
   - **Facebook 公開帳號／粉專**：一行一個，以下格式皆可自動辨識：
     - 粉專帳號：`diewithoutbang`、`NASA`
     - 完整網址：`https://www.facebook.com/diewithoutbang`
     - 數字 ID 頁：`profile.php?id=100044561550831` 或 `100044561550831`
   - **檢查間隔**：建議設為 **45–120 秒**（最短 20 秒；間隔過短容易被平台暫時限制）。
3. **步驟 B（貼上 Webhook）**：把剛剛在 Discord 複製的網址貼到 **「Discord Webhook 網址」**；建議在 **「Discord 提及」** 填入 `@everyone`（或 `<@你的Discord使用者ID>`），確保手機 Discord 會強制跳通知。
4. **步驟 C（儲存並測試）**：
   - 按 **「儲存」**，監控會立刻開始第一輪初始化（第一次只會記下現有貼文，**不會誤響**；之後發的新文章才會通知）。
   - 按 **「測試 Discord」**，確認你的 Discord 頻道有收到測試訊息。
   - 按右上角 **「測試網頁警報」**，確認瀏覽器會跳出全螢幕紅屏並響鈴。

---

## 4. 手機 Discord 推播提醒設定

為了確保手機鎖屏時也能即時收到通知：

1. 在手機安裝並登入 **Discord App**，點進剛剛建立的伺服器。
2. 點右上角伺服器名稱旁的 **`⋯`** → **「通知」** → 設為 **「所有訊息」**（All Messages）。
3. 確認系統設定中已開啟 Discord 的推播權限與提示音；在儀表板的「Discord 提及」填寫 `@everyone` 可進一步確保通知不被靜音。

---

## 5. Android App 安裝簡介

如果你想不開電腦、直接在 Android 手機全螢幕響鈴（像鬧鐘一樣蓋過鎖定畫面）：

1. 將專案根目錄的 [`ThreadsWatcher.apk`](../ThreadsWatcher.apk) 傳到手機並安裝。
2. 打開 App，分別輸入要追蹤的 **Threads 帳號** 與 **Facebook 公開帳號／粉專**。
3. 依畫面「權限」區塊逐一授權（通知、通知存取權、全螢幕通知、電池不受限制）。
4. 支援兩種模式可同時開啟：
   - **① 即時模式**：攔截手機上 Threads / Facebook App 的推播通知立刻全螢幕響鈴（FB 通知若顯示中文粉專名稱，可把名稱填入「額外比對關鍵字」）。
   - **② 輪詢模式**：背景定時檢查 Threads 與 FB 公開頁（FB 透過 Meta 官方 Page Plugin 免登入抓取，快速且省電）。

詳細 Android 設定請見根目錄 [README.md](../README.md)。

---

## 6. 常見問題與排錯

### Q1：執行 `start.cmd` 出現 `listen EADDRINUSE: address already in use 127.0.0.1:8787`
代表舊的監控程式還在背景佔用 `8787` port。直接雙擊 `pc-watcher/restart.cmd`，它會自動結束舊程序並重新啟動。

### Q2：想確認某個 Threads 或 FB 帳號能不能正常抓到文章？
在 `pc-watcher` 資料夾打開終端機執行診斷指令：

```powershell
# 測試 Facebook 公開粉專
npm run probe -- fb diewithoutbang

# 測試 Threads 串文 / 回覆
npm run probe -- banini31
npm run probe -- banini31 replies
```

### Q3：為什麼有些 Facebook 個人帳號抓不到？
免登入模式僅能讀取**公開粉專／公開帳號**（優先透過 Meta 官方 Page Plugin `facebook.com/plugins/page.php` 讀取，若非粉專型公開頁則退回瀏覽器模式）。設定為僅限好友或不公開的個人帳號無法免登入讀取。

### Q4：怎麼讓電腦開機就自動執行監控？
打開 Windows **「工作排程器」** → **建立基本工作** → 觸發程序選 **「登入時」** → 動作選 **「啟動程式」** → 程式選擇 `pc-watcher\restart.cmd`，並在 **「開始位置」** 填入 `pc-watcher` 資料夾的完整路徑。
