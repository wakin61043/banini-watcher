// Diagnostic: show what the watcher can read from a public Threads or Facebook profile without logging in.
// Usage:
//   npm run probe -- <threads_username> [replies]
//   npm run probe -- fb <facebook_page_or_url>
import { scrapeProfile, closeBrowser } from './scraper.js';
import { scrapeFacebookProfile } from './fb-scraper.js';
import { normalizeFbAccount } from './config.js';

const arg1 = process.argv[2] || 'zuck';
const arg2 = process.argv[3] || '';
const isFb = arg1.toLowerCase() === 'fb' || arg1.toLowerCase() === 'facebook' || /(?:facebook|fb)\.com/i.test(arg1);
const t0 = Date.now();
try {
  if (isFb) {
    const raw = (arg1.toLowerCase() === 'fb' || arg1.toLowerCase() === 'facebook') ? (arg2 || 'NASA') : arg1;
    const target = normalizeFbAccount(raw);
    if (!target) {
      console.error('無法解析 Facebook 帳號或網址：', raw);
      process.exit(1);
    }
    const r = await scrapeFacebookProfile(target);
    console.log(`[FB] ${r.pageName || target} (${target}): ${r.items.length} items in ${Date.now() - t0} ms, loginWall=${r.loginWall}`);
    for (const it of r.items.sort((a, b) => b.ts - a.ts)) {
      console.log('-', it.code, it.ts ? new Date(it.ts).toISOString() : 'NO_TS',
        JSON.stringify(it.text.slice(0, 80)), it.image ? '[img]' : '', it.url);
    }
  } else {
    const user = arg1.replace(/^@/, '').toLowerCase();
    const tab = arg2 === 'replies' ? 'replies' : '';
    const r = await scrapeProfile(user, tab);
    console.log(`@${user} ${tab || 'posts'}: ${r.items.length} items in ${Date.now() - t0} ms, loginWall=${r.loginWall}`);
    for (const it of r.items) {
      console.log('-', it.code, new Date(it.ts).toISOString(), it.replyTo ? `(reply to ${it.replyTo})` : '',
        JSON.stringify(it.text.slice(0, 80)), it.image ? '[img]' : '');
    }
  }
} finally {
  await closeBrowser();
}
