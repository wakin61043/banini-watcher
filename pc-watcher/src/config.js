// Loads and saves config.json (created with defaults on first run).
import { readFileSync, writeFileSync, existsSync, mkdirSync, renameSync } from 'node:fs';
import { dirname, join } from 'node:path';
import { fileURLToPath } from 'node:url';

export const ROOT = join(dirname(fileURLToPath(import.meta.url)), '..');
export const DATA_DIR = join(ROOT, 'data');
const CONFIG_PATH = join(ROOT, 'config.json');

const DEFAULTS = {
  accounts: [],             // Threads usernames without @
  fbAccounts: [],           // Public Facebook pages/profiles (username, URL, or profile.php?id=...)
  checkReplies: true,       // also watch Threads "replies" tab (comments)
  intervalSec: 60,          // pause between check rounds
  concurrency: 2,           // profiles loaded at the same time
  maxAgeMinutes: 180,       // ignore "new" items older than this (feed rendering quirks, long downtime)
  discordWebhookUrl: '',    // Discord channel webhook; empty = off
  discordMention: '',       // e.g. "@everyone" or "<@123456789>" to force a phone push
  port: 8787,
  host: '127.0.0.1',        // "0.0.0.0" to open the dashboard from a phone on the same Wi-Fi
  headless: true,
};

export function normalizeAccounts(list) {
  const arr = Array.isArray(list) ? list : String(list || '').split(/[\s,，]+/);
  return [...new Set(arr.map((s) => String(s).trim().replace(/^@/, '').toLowerCase())
    .filter((s) => /^[a-z0-9._]{1,30}$/.test(s)))];
}

export function normalizeFbAccount(raw) {
  let s = String(raw || '').trim();
  if (!s) return '';
  if (/^https?:\/\//i.test(s) || /^(?:www\.|m\.|mbasic\.|web\.)?(?:facebook|fb)\.com\//i.test(s)) {
    try {
      const u = new URL(/^https?:\/\//i.test(s) ? s : 'https://' + s);
      if (!/(^|\.)(facebook|fb)\.com$/i.test(u.hostname)) return '';
      const path = u.pathname.replace(/^\/+|\/+$/g, '');
      if (path.toLowerCase() === 'profile.php') {
        const id = (u.searchParams.get('id') || '').trim();
        return /^\d{5,30}$/.test(id) ? `profile.php?id=${id}` : '';
      }
      const parts = path.split('/').filter(Boolean);
      if (!parts.length) return '';
      if (parts[0].toLowerCase() === 'p' && parts[1]) {
        return `p/${parts[1]}`;
      }
      if (parts[0].toLowerCase() === 'people' && parts[1] && /^\d{5,30}$/.test(parts[2] || '')) {
        return `people/${parts[1]}/${parts[2]}`;
      }
      if (parts[0].toLowerCase() === 'pg' && parts[1]) {
        s = parts[1];
      } else {
        s = parts[0];
      }
    } catch {
      return '';
    }
  }
  const prof = s.match(/^\/?profile\.php\?.*?\bid=(\d{5,30})\b/i);
  if (prof) return `profile.php?id=${prof[1]}`;
  if (/^\/?p\/[^/?#\s]+$/i.test(s)) return s.replace(/^\/+/, '');
  if (/^\/?people\/[^/?#\s]+\/\d{5,30}$/i.test(s)) return s.replace(/^\/+/, '');
  s = s.replace(/^[@/]+|\/+$/g, '');
  if (/^\d{6,30}$/.test(s)) return `profile.php?id=${s}`;
  const lower = s.toLowerCase();
  if (/^[a-z0-9._-]{1,80}$/.test(lower)) return lower;
  return '';
}

export function normalizeFbAccounts(list) {
  const arr = Array.isArray(list) ? list : String(list || '').split(/[\s,，]+/);
  return [...new Set(arr.map(normalizeFbAccount).filter(Boolean))];
}

function sanitize(c) {
  const out = { ...DEFAULTS, ...c };
  out.accounts = normalizeAccounts(out.accounts);
  out.fbAccounts = normalizeFbAccounts(out.fbAccounts);
  out.checkReplies = !!out.checkReplies;
  out.intervalSec = Math.max(20, Math.min(3600, Number(out.intervalSec) || DEFAULTS.intervalSec));
  out.concurrency = Math.max(1, Math.min(4, Number(out.concurrency) || 1));
  out.maxAgeMinutes = Math.max(5, Number(out.maxAgeMinutes) || DEFAULTS.maxAgeMinutes);
  out.discordWebhookUrl = String(out.discordWebhookUrl || '').trim();
  out.discordMention = String(out.discordMention || '').trim();
  out.port = Number(out.port) || DEFAULTS.port;
  out.host = String(out.host || DEFAULTS.host);
  out.headless = out.headless !== false;
  return out;
}

export function loadConfig() {
  if (!existsSync(CONFIG_PATH)) {
    writeFileSync(CONFIG_PATH, JSON.stringify(DEFAULTS, null, 2));
    return { ...DEFAULTS };
  }
  return sanitize(JSON.parse(readFileSync(CONFIG_PATH, 'utf8')));
}

export function saveConfig(cfg) {
  const clean = sanitize(cfg);
  writeFileSync(CONFIG_PATH + '.tmp', JSON.stringify(clean, null, 2));
  renameSync(CONFIG_PATH + '.tmp', CONFIG_PATH);
  return clean;
}

export function ensureDataDir() {
  if (!existsSync(DATA_DIR)) mkdirSync(DATA_DIR, { recursive: true });
}
