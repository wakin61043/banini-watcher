// Persists which posts were already seen, and the recent alert history, in data/state.json.
import { readFileSync, writeFileSync, existsSync, renameSync } from 'node:fs';
import { join } from 'node:path';
import { DATA_DIR, ensureDataDir } from './config.js';

const STATE_PATH = join(DATA_DIR, 'state.json');
const MAX_SEEN_PER_USER = 1000;
const MAX_EVENTS = 300;

let state = { seen: {}, seeded: {}, newest: {}, events: [] };

export function loadState() {
  ensureDataDir();
  if (existsSync(STATE_PATH)) {
    try {
      state = { seen: {}, seeded: {}, newest: {}, events: [], ...JSON.parse(readFileSync(STATE_PATH, 'utf8')) };
    } catch (e) {
      console.error('state.json unreadable, starting fresh:', e.message);
    }
  }
}

let saveTimer = null;
function scheduleSave() {
  if (saveTimer) return;
  saveTimer = setTimeout(() => {
    saveTimer = null;
    writeFileSync(STATE_PATH + '.tmp', JSON.stringify(state));
    renameSync(STATE_PATH + '.tmp', STATE_PATH);
  }, 500);
}

function userKey(user, platform = 'threads') {
  return platform === 'facebook' ? `fb:${user}` : user;
}

function tabKey(user, tab, platform = 'threads') {
  return `${userKey(user, platform)}/${tab || 'posts'}`;
}

export function isSeeded(user, tab, platform = 'threads') {
  return !!state.seeded[tabKey(user, tab, platform)];
}

export function markSeeded(user, tab, platform = 'threads') {
  state.seeded[tabKey(user, tab, platform)] = Date.now();
  scheduleSave();
}

/** Newest post time (epoch ms) ever seen on a profile tab. */
export function newestTs(user, tab, platform = 'threads') {
  return state.newest[tabKey(user, tab, platform)] || 0;
}

export function updateNewestTs(user, tab, ts, platform = 'threads') {
  const k = tabKey(user, tab, platform);
  if (ts > (state.newest[k] || 0)) {
    state.newest[k] = ts;
    scheduleSave();
  }
}

export function hasSeen(user, code, platform = 'threads') {
  return (state.seen[userKey(user, platform)] || []).includes(code);
}

export function addSeen(user, codes, platform = 'threads') {
  const k = userKey(user, platform);
  const list = state.seen[k] || [];
  for (const c of codes) if (!list.includes(c)) list.push(c);
  state.seen[k] = list.slice(-MAX_SEEN_PER_USER);
  scheduleSave();
}

export function addEvent(ev) {
  state.events.unshift(ev);
  state.events = state.events.slice(0, MAX_EVENTS);
  scheduleSave();
}

export function recentEvents(n = 100) {
  return state.events.slice(0, n);
}
