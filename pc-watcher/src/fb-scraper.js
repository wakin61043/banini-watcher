// Reads a public Facebook page/profile without logging in.
// Tier 1 (primary): Meta's official public Page Plugin endpoint (/plugins/page.php), fetched via plain HTTP
//   (~300 ms, no Chromium needed, and avoids Facebook's aggressive logged-out /login redirects).
// Tier 2 (fallback): Playwright desktop load of www.facebook.com/<target> when a public profile isn't a Page.
import { createHash } from 'node:crypto';
import { getBrowser, notePageOpened } from './scraper.js';

const FB_BASE = 'https://www.facebook.com';
const PLUGIN_UA =
  'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36';

export function fbProfileUrl(target) {
  return `${FB_BASE}/${target}`;
}

export function cleanFbUrl(raw, fallbackCode = '') {
  if (!raw) return fallbackCode ? `${FB_BASE}/${fallbackCode}` : FB_BASE;
  try {
    const u = new URL(raw, FB_BASE);
    if (!/(^|\.)(facebook|fb)\.com$/i.test(u.hostname)) return raw;
    const keep = new URLSearchParams();
    for (const k of ['story_fbid', 'id', 'fbid', 'v', 'set']) {
      if (u.searchParams.has(k)) keep.set(k, u.searchParams.get(k));
    }
    const qs = keep.toString();
    return `${FB_BASE}${u.pathname}${qs ? '?' + qs : ''}`;
  } catch {
    return fallbackCode ? `${FB_BASE}/${fallbackCode}` : raw;
  }
}

function cleanPageTitle(title) {
  const t = String(title || '').replace(/\s*[\|–-]\s*Facebook\s*$/i, '').trim();
  if (!t || /^(facebook|登入\s*facebook|log in or sign up|log into facebook)$/i.test(t)) return '';
  return t;
}

/**
 * Extracts the JSON object containing "timelinePosts" from /plugins/page.php HTML.
 */
export function parsePagePluginHtml(html) {
  const idx = html.indexOf('"timelinePosts":');
  if (idx < 0) return null;
  let start = -1;
  let depth = 0;
  let inStr = false;
  for (let i = idx - 1; i >= 0; i--) {
    const ch = html[i];
    if (ch === '"' && html[i - 1] !== '\\') inStr = !inStr;
    if (inStr) continue;
    if (ch === '}') depth++;
    else if (ch === '{') {
      if (depth === 0) {
        start = i;
        break;
      }
      depth--;
    }
  }
  if (start < 0) return null;
  depth = 0;
  inStr = false;
  let esc = false;
  let end = -1;
  for (let i = start; i < html.length; i++) {
    const ch = html[i];
    if (inStr) {
      if (esc) esc = false;
      else if (ch === '\\') esc = true;
      else if (ch === '"') inStr = false;
    } else {
      if (ch === '"') inStr = true;
      else if (ch === '{') depth++;
      else if (ch === '}') {
        depth--;
        if (depth === 0) {
          end = i + 1;
          break;
        }
      }
    }
  }
  if (end < 0) return null;
  try {
    return JSON.parse(html.slice(start, end));
  } catch {
    return null;
  }
}

function pluginPostText(p) {
  const msg = typeof p.message === 'string' ? p.message.trim() : '';
  if (msg) return msg;
  const att = p.attachedStory;
  if (att) {
    const sharedText = typeof att === 'string' ? att.trim() : String(att.message || att.text || '').trim();
    const sharedAuthor = typeof att === 'object' ? String(att.authorName || att.author || att.name || '').trim() : '';
    if (sharedText) return (sharedAuthor ? `轉貼 ${sharedAuthor}：\n` : '轉貼：\n') + sharedText;
  }
  const linkTitle = typeof p.linkTitle === 'string' ? p.linkTitle.trim() : '';
  const linkDomain = typeof p.linkDomain === 'string' ? p.linkDomain.trim() : '';
  if (linkTitle) return linkDomain ? `${linkTitle} (${linkDomain})` : linkTitle;
  return '';
}

function pluginPostCode(p, text, image) {
  if (typeof p.createdTime === 'number' && p.createdTime > 1_000_000_000) {
    return `ct_${p.createdTime}`;
  }
  const digest = createHash('sha1').update(`${text}\n${image}`).digest('hex').slice(0, 16);
  return `h_${digest}`;
}

async function scrapeFacebookPlugin(target, { timeoutMs = 20000 } = {}) {
  const pageHref = fbProfileUrl(target);
  const pluginUrl =
    `${FB_BASE}/plugins/page.php?href=${encodeURIComponent(pageHref)}&tabs=timeline&width=500&height=1500`;
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), timeoutMs);
  try {
    const res = await fetch(pluginUrl, {
      signal: ctrl.signal,
      headers: {
        'user-agent': PLUGIN_UA,
        accept: 'text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8',
        'accept-language': 'zh-TW,zh;q=0.9,en;q=0.8',
      },
    });
    if (!res.ok) return null;
    const html = await res.text();
    const data = parsePagePluginHtml(html);
    if (!data || !Array.isArray(data.timelinePosts)) return null;

    const pageName = String(data.pageName || '').trim();
    const seen = new Set();
    const items = [];
    for (const p of data.timelinePosts) {
      if (!p || typeof p !== 'object') continue;
      const text = pluginPostText(p).slice(0, 1500);
      const image =
        (typeof p.photoURL === 'string' && p.photoURL) ||
        (Array.isArray(p.albumPhotoURLs) && typeof p.albumPhotoURLs[0] === 'string' && p.albumPhotoURLs[0]) ||
        (typeof p.attachedStory?.photoURL === 'string' && p.attachedStory.photoURL) ||
        '';
      const ts = typeof p.createdTime === 'number' && p.createdTime > 1_000_000_000 ? p.createdTime * 1000 : 0;
      const code = pluginPostCode(p, text, image);
      if (seen.has(code)) continue;
      seen.add(code);
      items.push({
        code,
        user: target,
        author: pageName || target,
        ts,
        text,
        image,
        url: pageHref,
        replyTo: '',
      });
    }
    return {
      items,
      loginWall: false,
      title: pageName ? `${pageName} | Facebook` : 'Facebook',
      pageName,
      source: 'plugin',
    };
  } catch {
    return null;
  } finally {
    clearTimeout(timer);
  }
}

/**
 * Returns { items, loginWall, title, pageName } where items are public posts:
 * [{ code, user, author, ts (epoch ms, 0 if unknown), text, image, url }]
 */
export async function scrapeFacebookProfile(target, { headless = true, timeoutMs = 45000 } = {}) {
  // Primary: Meta's official public Page Plugin (fast, no Chromium, avoids /login redirects).
  const pluginResult = await scrapeFacebookPlugin(target, { timeoutMs: Math.min(timeoutMs, 20000) });
  if (pluginResult && (pluginResult.items.length > 0 || pluginResult.pageName)) {
    return pluginResult;
  }

  // Fallback: direct Playwright load for public profiles not exposed via Page Plugin.
  return scrapeFacebookDirect(target, { headless, timeoutMs });
}

async function scrapeFacebookDirect(target, { headless = true, timeoutMs = 45000 } = {}) {
  const { browser: b, userAgent: ua } = await getBrowser(headless);
  notePageOpened();
  const ctx = await b.newContext({
    userAgent: ua,
    locale: 'zh-TW',
    viewport: { width: 1280, height: 2400 },
  });
  try {
    // Skip downloading images, video and fonts: faster and lighter. Image URLs remain in JSON/DOM.
    await ctx.route('**/*', (route) => {
      const t = route.request().resourceType();
      if (t === 'image' || t === 'media' || t === 'font') return route.abort();
      return route.continue();
    });

    const page = await ctx.newPage();
    const stories = new Map();

    // Capture paginated feed posts loaded via GraphQL as the page hydrates and scrolls.
    page.on('response', async (res) => {
      if (!res.url().includes('/api/graphql')) return;
      try {
        const txt = await res.text();
        if (!txt.includes('post_id')) return;
        for (const line of txt.split('\n')) {
          if (!line.trim()) continue;
          try {
            extractStoriesFromJson(JSON.parse(line), stories);
          } catch {}
        }
      } catch {}
    });

    await page.goto(fbProfileUrl(target), { waitUntil: 'domcontentloaded', timeout: timeoutMs });
    await page
      .waitForSelector('[role="article"], script[type="application/json"]', { timeout: 15000 })
      .catch(() => {});
    await page.waitForTimeout(2500);

    // Dismiss the logged-out login popup if present so scrolling loads additional posts
    // (important when a page has a pinned post at the top).
    await page.keyboard.press('Escape').catch(() => {});
    await page
      .locator('[role="dialog"] [aria-label="關閉"], [role="dialog"] [aria-label="Close"]')
      .first()
      .click({ timeout: 1500 })
      .catch(() => {});
    await page.waitForTimeout(600);

    for (let i = 0; i < 2; i++) {
      await page.evaluate(() => window.scrollBy(0, 1800)).catch(() => {});
      await page.waitForTimeout(1800);
    }

    const pageData = await page.evaluate(extractPageData);
    for (const raw of pageData.scriptPayloads) {
      try {
        extractStoriesFromJson(JSON.parse(raw), stories);
      } catch {}
    }

    const pageName = cleanPageTitle(pageData.title);
    let items = [...stories.values()].map((s) => ({
      code: s.code,
      user: target,
      author: s.author || pageName || target,
      ts: s.ts,
      text: s.text.slice(0, 1500),
      image: s.image,
      url: cleanFbUrl(s.url, s.code),
      replyTo: '',
    }));

    // Fallback to DOM articles if Relay JSON yielded nothing.
    if (!items.length && pageData.domItems.length) {
      items = pageData.domItems.map((d) => ({
        code: d.code,
        user: target,
        author: pageName || target,
        ts: d.ts,
        text: d.text.slice(0, 1500),
        image: d.image,
        url: cleanFbUrl(d.url, d.code),
        replyTo: '',
      }));
    }

    const redirectedLogin = /\/(login|checkpoint)/i.test(pageData.href || '');
    const loginWall = items.length === 0 && (redirectedLogin || (pageData.hasPassword && !pageName));
    return { items, loginWall, title: pageData.title, pageName, source: 'direct' };
  } finally {
    await ctx.close().catch(() => {});
  }
}

// Runs inside the browser page. Must be self-contained.
function extractPageData() {
  const scriptPayloads = [];
  for (const s of document.querySelectorAll('script[type="application/json"]')) {
    const t = s.textContent || '';
    if (t.includes('post_id')) scriptPayloads.push(t);
  }

  // Lightweight DOM fallback in case embedded Relay JSON changes shape.
  const domItems = [];
  const seen = new Set();
  for (const art of document.querySelectorAll('[role="article"]')) {
    // Skip nested comment articles.
    if (art.parentElement && art.parentElement.closest('[role="article"]')) continue;
    let postHref = '';
    let code = '';
    for (const a of art.querySelectorAll('a[href]')) {
      const h = a.getAttribute('href') || '';
      if (h.includes('comment_id=')) continue;
      let m = h.match(/\/posts\/(pfbid[A-Za-z0-9]+|\d+)/);
      if (!m) m = h.match(/\/(?:reel|videos)\/(\d+)/);
      if (!m) m = h.match(/[?&]story_fbid=([A-Za-z0-9]+)/);
      if (m) {
        postHref = h;
        code = m[1];
        break;
      }
    }
    if (!code || seen.has(code)) continue;
    seen.add(code);
    const text = (art.innerText || '').trim().slice(0, 1500);
    let image = '';
    for (const img of art.querySelectorAll('img')) {
      const src = img.getAttribute('src') || '';
      if (src.startsWith('http') && /scontent|fbcdn/.test(src)) {
        image = src;
        break;
      }
    }
    domItems.push({ code, ts: 0, text, image, url: postHref });
  }

  return {
    title: document.title,
    href: location.href,
    hasPassword: !!document.querySelector('input[type="password"]'),
    scriptPayloads,
    domItems,
  };
}

function findImage(obj, depth = 0) {
  if (!obj || typeof obj !== 'object' || depth > 12) return '';
  if (Array.isArray(obj)) {
    for (const x of obj) {
      const r = findImage(x, depth + 1);
      if (r) return r;
    }
    return '';
  }
  if (typeof obj.uri === 'string' && obj.uri.startsWith('http') && /scontent|fbcdn/.test(obj.uri)) {
    if ((obj.width || 0) >= 200 || (obj.height || 0) >= 200) return obj.uri;
  }
  for (const k of [
    'photo_image',
    'image',
    'preferred_thumbnail',
    'media',
    'subattachments',
    'styles',
    'attachment',
    'attachments',
  ]) {
    if (obj[k]) {
      const r = findImage(obj[k], depth + 1);
      if (r) return r;
    }
  }
  return '';
}

function findStoryText(story) {
  const own = [
    story.comet_sections?.content?.story?.message?.text,
    story.comet_sections?.content?.story?.comet_sections?.message?.story?.message?.text,
    story.comet_sections?.content?.story?.comet_sections?.message_container?.story?.message?.text,
    story.message?.text,
  ];
  for (const c of own) {
    if (typeof c === 'string' && c.trim()) return c.trim();
  }
  const shared =
    story.attached_story?.message?.text ||
    story.comet_sections?.content?.story?.attached_story?.message?.text ||
    story.comet_sections?.content?.story?.attached_story?.comet_sections?.message?.story?.message?.text ||
    '';
  if (typeof shared === 'string' && shared.trim()) {
    const sharedAuthor =
      story.attached_story?.actors?.[0]?.name ||
      story.comet_sections?.content?.story?.attached_story?.actors?.[0]?.name ||
      '';
    return (sharedAuthor ? `轉貼 ${sharedAuthor}：\n` : '轉貼：\n') + shared.trim();
  }
  const attTitle =
    story.attachments?.[0]?.styles?.attachment?.title_with_entities?.text ||
    story.comet_sections?.content?.story?.attachments?.[0]?.styles?.attachment?.title_with_entities?.text ||
    '';
  return String(attTitle || '').trim();
}

function findStoryUrl(story) {
  const direct = story.wwwURL || story.url || story.permalink_url;
  if (typeof direct === 'string' && direct.startsWith('http')) return direct;
  const meta = story.comet_sections?.context_layout?.story?.comet_sections?.metadata;
  if (Array.isArray(meta)) {
    for (const m of meta) {
      if (typeof m?.story?.url === 'string' && m.story.url.startsWith('http')) return m.story.url;
    }
  }
  const tsUrl = story.comet_sections?.timestamp?.story?.url;
  if (typeof tsUrl === 'string' && tsUrl.startsWith('http')) return tsUrl;
  return '';
}

function findStoryTime(story) {
  if (typeof story.creation_time === 'number' && story.creation_time > 1_000_000_000) {
    return story.creation_time * 1000;
  }
  const meta = story.comet_sections?.context_layout?.story?.comet_sections?.metadata;
  if (Array.isArray(meta)) {
    for (const m of meta) {
      if (typeof m?.story?.creation_time === 'number' && m.story.creation_time > 1_000_000_000) {
        return m.story.creation_time * 1000;
      }
    }
  }
  const ts = story.comet_sections?.timestamp?.story?.creation_time;
  if (typeof ts === 'number' && ts > 1_000_000_000) return ts * 1000;
  return 0;
}

function findStoryAuthor(story) {
  return (
    story.actors?.[0]?.name ||
    story.comet_sections?.context_layout?.story?.comet_sections?.actor_photo?.story?.actors?.[0]?.name ||
    story.comet_sections?.context_layout?.story?.comet_sections?.title?.story?.actors?.[0]?.name ||
    ''
  );
}

function extractStoriesFromJson(root, outMap) {
  function walk(obj, depth = 0) {
    if (!obj || typeof obj !== 'object' || depth > 35) return;
    if (Array.isArray(obj)) {
      for (const x of obj) walk(x, depth + 1);
      return;
    }
    if (obj.post_id && (obj.__typename === 'Story' || obj.comet_sections || typeof obj.creation_time === 'number')) {
      const id = String(obj.post_id);
      const ts = findStoryTime(obj);
      const url = findStoryUrl(obj);
      const text = findStoryText(obj);
      const image =
        findImage(obj.attachments || obj.comet_sections?.content?.story?.attachments) ||
        findImage(obj.attached_story?.attachments || obj.comet_sections?.content?.story?.attached_story?.attachments);
      const author = findStoryAuthor(obj);
      const prev = outMap.get(id);
      if (!prev || (!prev.ts && ts) || (!prev.text && text) || (!prev.url && url) || (!prev.image && image) || (!prev.author && author)) {
        outMap.set(id, {
          code: id,
          ts: ts || prev?.ts || 0,
          url: url || prev?.url || '',
          text: text || prev?.text || '',
          image: image || prev?.image || '',
          author: author || prev?.author || '',
        });
      }
      // Do not recurse into attached_story or feedback comments of this story.
      return;
    }
    for (const k of Object.keys(obj)) {
      if (k === 'attached_story' || k === 'feedback') continue;
      walk(obj[k], depth + 1);
    }
  }
  walk(root);
}
