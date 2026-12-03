// Entry point: poll Threads profiles, alert via Discord webhook and the web dashboard.
import { networkInterfaces } from 'node:os';
import { loadConfig, saveConfig } from './config.js';
import { loadState, addEvent, recentEvents } from './store.js';
import { Watcher } from './watcher.js';
import { startServer } from './server.js';
import { sendDiscord, postPayload, textPayload } from './discord.js';
import { log } from './log.js';

let config = loadConfig();
loadState();

const watcher = new Watcher(() => config);

async function notifyDiscord(payload, what) {
  if (!config.discordWebhookUrl) return;
  try {
    await sendDiscord(config.discordWebhookUrl, payload);
  } catch (e) {
    log(`Discord 傳送失敗（${what}）：${e.message}`);
    web.broadcast('notice', { level: 'error', message: `Discord 傳送失敗：${e.message}` });
  }
}

const web = startServer({
  getConfig: () => config,
  setConfig: (body) => {
    config = saveConfig({ ...config, ...pick(body) });
    log('設定已更新：' + describeTargets(config));
    watcher.wake(); // check right away with the new settings
    return config;
  },
  getStatus: () => watcher.status,
  getEvents: () => recentEvents(100),
  onTestAlert: () => {
    web.broadcast('alert', {
      id: 'test:' + Date.now(), type: 'alert', kind: 'post', user: 'test', code: 'TEST',
      url: 'https://www.threads.com/', ts: Date.now(), detectedAt: Date.now(), test: true,
      text: '這是一則測試警報。如果你看到全螢幕紅色畫面並聽到鈴聲，就設定好了。',
    });
  },
  onTestDiscord: async () => {
    if (!config.discordWebhookUrl) throw new Error('還沒有填 Discord Webhook 網址');
    await sendDiscord(config.discordWebhookUrl, postPayload({
      kind: 'post', user: 'test', url: 'https://www.threads.com/', ts: Date.now(),
      text: '這是一則測試訊息。看到它就代表 Discord 通知設定好了。',
    }, config.discordMention));
  },
  onCheckNow: () => watcher.wake(),
});

// Only settings the dashboard is allowed to change.
function pick(b) {
  const out = {};
  for (const k of ['accounts', 'fbAccounts', 'checkReplies', 'intervalSec', 'discordWebhookUrl', 'discordMention', 'maxAgeMinutes', 'concurrency']) {
    if (k in b) out[k] = b[k];
  }
  return out;
}

function describeTargets(cfg) {
  const parts = [];
  if (cfg.accounts?.length) parts.push('Threads ' + cfg.accounts.map((a) => '@' + a).join(' '));
  if (cfg.fbAccounts?.length) parts.push('FB ' + cfg.fbAccounts.join(' '));
  return parts.length ? parts.join(' ｜ ') : '（無）';
}

watcher.on('alert', (ev) => {
  addEvent(ev);
  web.broadcast('alert', ev);
  notifyDiscord(postPayload(ev, config.discordMention), ev.url);
});
watcher.on('status', (st) => web.broadcast('status', st));
watcher.on('health', (h) => {
  web.broadcast('notice', { level: h.ok ? 'info' : 'error', message: h.message });
  notifyDiscord(textPayload(`${h.ok ? '✅' : '⚠️'} ${h.message}`), 'health');
});

web.server.on('listening', () => {
  const hostShown = config.host === '0.0.0.0' ? 'localhost' : config.host;
  log(`網頁儀表板：http://${hostShown}:${config.port}`);
  if (config.host === '0.0.0.0') {
    for (const list of Object.values(networkInterfaces())) {
      for (const a of list || []) {
        if (a.family === 'IPv4' && !a.internal) log(`  手機（同一個 Wi-Fi）：http://${a.address}:${config.port}`);
      }
    }
  }
  log((config.accounts.length || config.fbAccounts.length)
    ? `追蹤：${describeTargets(config)}，每 ${config.intervalSec} 秒檢查一次`
    : '還沒有設定要追蹤的帳號，請打開上面的網址設定');
  log(`Discord 通知：${config.discordWebhookUrl ? '已開啟' : '未設定'}`);
});
web.server.on('error', (e) => {
  log(`網頁伺服器無法啟動：${e.message}`);
  process.exit(1);
});

async function shutdown() {
  log('停止中…');
  await watcher.stop();
  process.exit(0);
}
process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);

watcher.run();
