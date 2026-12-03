// Reads a public Threads profile (posts tab or replies tab) in a fresh, logged-out browser context.
import { chromium } from 'playwright';

const BASE = 'https://www.threads.com';
let browser = null;
let userAgent = null;
let pagesSinceLaunch = 0;

export async function getBrowser(headless) {
  if (browser && browser.isConnected() && pagesSinceLaunch < 200) return { browser, userAgent };
  await closeBrowser();
  browser = await chromium.launch({ headless });
  // Present as regular desktop Chrome rather than "HeadlessChrome".
  userAgent = `Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/${browser.version()} Safari/537.36`;
  pagesSinceLaunch = 0;
  return { browser, userAgent };
}

export function notePageOpened() {
  pagesSinceLaunch++;
}

export async function closeBrowser() {
  const b = browser;
  browser = null;
  if (b) await b.close().catch(() => {});
}

export function profileUrl(user, tab) {
  return `${BASE}/@${user}${tab === 'replies' ? '/replies' : ''}`;
}

export function postUrl(user, code) {
  return `${BASE}/@${user}/post/${code}`;
}

/**
 * Returns { items, loginWall } where items are this user's own posts/replies currently visible:
 * [{ code, user, ts (epoch ms, 0 if unknown), text, image, replyTo }]
 */
export async function scrapeProfile(user, tab, { headless = true, timeoutMs = 45000 } = {}) {
  const { browser: b, userAgent: ua } = await getBrowser(headless);
  notePageOpened();
  const ctx = await b.newContext({
    userAgent: ua,
    locale: 'zh-TW',
    viewport: { width: 1280, height: 2400 },
  });
  try {
    // Skip downloading pictures, video and fonts: faster and lighter. Their URLs stay in the DOM.
    await ctx.route('**/*', (route) => {
      const t = route.request().resourceType();
      if (t === 'image' || t === 'media' || t === 'font') return route.abort();
      return route.continue();
    });
    const page = await ctx.newPage();
    await page.goto(profileUrl(user, tab), { waitUntil: 'domcontentloaded', timeout: timeoutMs });
    await page
      .waitForSelector(`a[href*="/@${user}/post/"] time`, { timeout: 20000 })
      .catch(() => {});
    await page.waitForTimeout(1500);
    return await page.evaluate(extractInPage, user);
  } finally {
    await ctx.close().catch(() => {});
  }
}

// Runs inside the page. Must be self-contained.
function extractInPage(user) {
  const u = user.toLowerCase();
  const byCode = new Map();
  const anchors = document.querySelectorAll('a[href*="/post/"]');
  for (const a of anchors) {
    const m = (a.getAttribute('href') || '').match(/\/@([^/?#]+)\/post\/([A-Za-z0-9_-]+)/);
    if (!m || m[1].toLowerCase() !== u) continue;
    const time = a.querySelector('time');
    if (!time) continue; // the timestamp link identifies the post itself
    const code = m[2];
    if (byCode.has(code)) continue;
    const box = a.closest('[data-pressable-container]') || a.parentElement?.parentElement?.parentElement;
    const ts = Date.parse(time.getAttribute('datetime') || '') || 0;

    // Visible text minus header (name, time) and footer (counters, "Translate").
    let lines = (box?.innerText || '').split('\n').map((s) => s.trim()).filter(Boolean);
    const timeText = (time.innerText || '').trim();
    let replyTo = '';
    lines = lines.filter((s, i) => {
      if (i < 4 && (s.toLowerCase() === u || s === timeText || s === '·' || s === '作者')) return false;
      if (/^(正在回覆|Replying to)\s*@/.test(s)) { replyTo = s.replace(/^(正在回覆|Replying to)\s*/, ''); return false; }
      if (/^[\d.,]+\s*(萬|K|M|千)?$/i.test(s)) return false;
      if (s === '翻譯' || s === 'Translate' || s === '翻譯年糕' || s === '/') return false;
      return true;
    });

    let image = '';
    for (const img of box ? box.querySelectorAll('img') : []) {
      const src = img.getAttribute('src') || '';
      const alt = img.getAttribute('alt') || '';
      if (!src.startsWith('http')) continue;
      if (src.includes('t51.2885-19') || /大頭貼|profile picture/i.test(alt)) continue; // avatars
      image = src;
      break;
    }
    byCode.set(code, { code, user: u, ts, text: lines.join('\n').slice(0, 1500), image, replyTo });
  }
  const loginWall = !!document.querySelector('input[type="password"]') && byCode.size === 0;
  return { items: [...byCode.values()], loginWall, title: document.title };
}
