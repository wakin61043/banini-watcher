// Poll loop: checks every tracked Threads & Facebook profile, finds posts not seen before and emits "alert" events.
import { EventEmitter } from 'node:events';
import { scrapeProfile, closeBrowser, postUrl } from './scraper.js';
import { scrapeFacebookProfile } from './fb-scraper.js';
import { isSeeded, markSeeded, hasSeen, addSeen, newestTs, updateNewestTs } from './store.js';
import { log } from './log.js';

const FAIL_ALERT_STREAK = 5;
// A new post can be a little older than the newest one already seen (clock skew, posts made seconds apart).
const NEWEST_SLACK_MS = 10 * 60_000;

export class Watcher extends EventEmitter {
  constructor(getConfig) {
    super();
    this.getConfig = getConfig;
    this.status = { running: false, round: 0, lastRoundAt: 0, lastRoundMs: 0, nextRoundAt: 0, targets: {} };
    this.wakeUp = null;
    this.stopped = false;
  }

  /** Start the next round immediately (e.g. after settings change). */
  wake() {
    if (this.wakeUp) this.wakeUp();
    else this.wakePending = true; // a round is running: start another as soon as it ends
  }

  async stop() {
    this.stopped = true;
    this.wake();
    await closeBrowser();
  }

  async run() {
    while (!this.stopped) {
      const cfg = this.getConfig();
      const hasTargets = (cfg.accounts?.length || 0) + (cfg.fbAccounts?.length || 0) > 0;
      const started = Date.now();
      if (hasTargets) {
        this.status.running = true;
        this.emit('status', this.status);
        try {
          await this.round(cfg);
        } catch (e) {
          log('round failed:', e.message);
          await closeBrowser();
        }
        this.status.round++;
        this.status.lastRoundAt = Date.now();
        this.status.lastRoundMs = Date.now() - started;
      } else {
        this.status.targets = {};
      }
      this.status.running = false;
      let waitMs = hasTargets ? cfg.intervalSec * 1000 : 3_600_000;
      if (this.wakePending) {
        this.wakePending = false;
        waitMs = 0;
      }
      this.status.nextRoundAt = Date.now() + waitMs;
      this.emit('status', this.status);
      await new Promise((resolve) => {
        const t = setTimeout(resolve, waitMs);
        this.wakeUp = () => { clearTimeout(t); resolve(); };
      });
      this.wakeUp = null;
    }
  }

  async round(cfg) {
    const jobs = [];
    for (const user of cfg.accounts || []) {
      jobs.push({ platform: 'threads', user, tab: '' });
      if (cfg.checkReplies) jobs.push({ platform: 'threads', user, tab: 'replies' });
    }
    for (const user of cfg.fbAccounts || []) {
      jobs.push({ platform: 'facebook', user, tab: '' });
    }
    // Drop status rows for accounts no longer tracked.
    const keep = new Set(jobs.map((j) => key(j.platform, j.user, j.tab)));
    for (const k of Object.keys(this.status.targets)) if (!keep.has(k)) delete this.status.targets[k];

    let i = 0;
    const worker = async () => {
      while (i < jobs.length && !this.stopped) {
        const job = jobs[i++];
        await this.check(job, cfg);
      }
    };
    await Promise.all(Array.from({ length: Math.min(cfg.concurrency, jobs.length) }, worker));
  }

  async check({ platform, user, tab }, cfg) {
    const k = key(platform, user, tab);
    const st = (this.status.targets[k] ||= { platform, user, tab: tab || 'posts', failStreak: 0 });
    st.platform = platform;
    const kind = tab === 'replies' ? 'reply' : 'post';
    let result;
    try {
      result = platform === 'facebook'
        ? await scrapeFacebookProfile(user, { headless: cfg.headless })
        : await scrapeProfile(user, tab, { headless: cfg.headless });
    } catch (e) {
      return this.fail(st, `載入失敗：${e.message.split('\n')[0]}`);
    }
    const { items, loginWall, title, pageName } = result;
    st.lastCheckAt = Date.now();
    if (platform === 'facebook' && (pageName || items[0]?.author)) {
      st.author = pageName || items[0]?.author;
    }

    if (!items.length) {
      if (platform === 'facebook') {
        if (loginWall || !pageName) {
          return this.fail(
            st,
            loginWall
              ? '被要求登入（此 FB 帳號可能未公開，或被暫時限制）'
              : '沒讀到任何內容（粉專不存在、未公開或 FB 網頁改版？）',
          );
        }
        this.ok(st, 0, '目前沒有公開文章');
        if (!isSeeded(user, tab, platform)) markSeeded(user, tab, platform);
        return;
      }
      const profileLoaded = (title || '').toLowerCase().includes(`@${user}`);
      if (loginWall || !profileLoaded) {
        return this.fail(st, loginWall ? '被要求登入（可能被 Threads 暫時限制）' : '沒讀到任何內容（帳號不存在或網頁改版？）');
      }
      this.ok(st, 0, '目前沒有內容');
      if (!isSeeded(user, tab, platform)) markSeeded(user, tab, platform);
      return;
    }

    const newestBefore = newestTs(user, tab, platform);
    updateNewestTs(user, tab, Math.max(...items.map((x) => x.ts || 0)), platform);
    const tag = labelOf(st);

    if (!isSeeded(user, tab, platform)) {
      addSeen(user, items.map((x) => x.code), platform);
      markSeeded(user, tab, platform);
      log(`${tag}: 初始化，記下 ${items.length} 則現有內容`);
      return this.ok(st, items.length, '已初始化');
    }

    // Profiles may render a different number of posts on each load, so an unseen code is not enough:
    // it must also be newer than what this tab already showed, and not older than maxAgeMinutes.
    const fresh = items.filter((x) => !hasSeen(user, x.code, platform));
    addSeen(user, fresh.map((x) => x.code), platform);
    const cutoff = Math.max(Date.now() - cfg.maxAgeMinutes * 60_000, newestBefore - NEWEST_SLACK_MS);
    let skipped = 0;
    for (const it of fresh.sort((a, b) => a.ts - b.ts)) {
      if (it.ts && it.ts < cutoff) {
        skipped++;
        continue;
      }
      const url = platform === 'facebook' ? it.url : postUrl(user, it.code);
      const author = platform === 'facebook' ? (it.author || st.author || user) : user;
      const ev = {
        id: platform === 'facebook' ? `fb:${user}:${it.code}` : `${user}:${it.code}`,
        type: 'alert',
        platform,
        kind,
        user,
        author,
        code: it.code,
        url,
        ts: it.ts,
        text: it.text,
        image: it.image,
        replyTo: it.replyTo || '',
        detectedAt: Date.now(),
      };
      const what = platform === 'facebook' ? '文章' : (kind === 'reply' ? '留言' : '串文');
      log(`🔔 ${platform === 'facebook' ? `[FB] ${author}` : `@${user}`} 新${what} ${ev.url}`);
      this.emit('alert', ev);
    }
    if (skipped) log(`${tag}: 這次多載入了 ${skipped} 則較舊的內容，已略過`);
    const alerted = fresh.length - skipped;
    this.ok(st, items.length, alerted ? `發現 ${alerted} 則新內容` : '沒有新內容');
  }

  ok(st, count, note) {
    if (st.failStreak >= FAIL_ALERT_STREAK) {
      this.emit('health', { ok: true, platform: st.platform, user: st.user, tab: st.tab, message: `${labelOf(st)} 已恢復正常` });
    }
    Object.assign(st, { ok: true, count, note, error: '', failStreak: 0, lastOkAt: Date.now() });
  }

  fail(st, error) {
    st.ok = false;
    st.error = error;
    st.failStreak = (st.failStreak || 0) + 1;
    st.lastCheckAt = Date.now();
    const tag = labelOf(st);
    log(`${tag}: ${error}（連續 ${st.failStreak} 次）`);
    if (st.failStreak === FAIL_ALERT_STREAK) {
      this.emit('health', { ok: false, platform: st.platform, user: st.user, tab: st.tab, message: `${tag} 連續 ${st.failStreak} 次讀取失敗：${error}` });
    }
  }
}

function key(platform, user, tab) {
  return platform === 'facebook' ? `fb:${user}/posts` : `${user}/${tab || 'posts'}`;
}

function labelOf(st) {
  if (st.platform === 'facebook') {
    return `[FB] ${st.author && st.author !== st.user ? `${st.author} (${st.user})` : st.user}`;
  }
  return `@${st.user} ${st.tab}`;
}
