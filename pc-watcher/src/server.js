// Web dashboard: serves public/index.html, a Server-Sent Events stream and a small JSON API.
import { createServer } from 'node:http';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import { ROOT } from './config.js';

const LOOPBACK = new Set(['127.0.0.1', '::1', '::ffff:127.0.0.1']);

export function startServer({ getConfig, setConfig, getStatus, getEvents, onTestAlert, onTestDiscord, onCheckNow }) {
  const clients = new Set();

  const server = createServer(async (req, res) => {
    const url = new URL(req.url, 'http://x');
    const local = LOOPBACK.has(req.socket.remoteAddress);
    try {
      if (req.method === 'GET' && (url.pathname === '/' || url.pathname === '/index.html')) {
        // Re-read each time so edits to the page show up without a restart.
        const html = readFileSync(join(ROOT, 'public', 'index.html'));
        res.writeHead(200, { 'content-type': 'text/html; charset=utf-8', 'cache-control': 'no-store' });
        return res.end(html);
      }
      if (req.method === 'GET' && url.pathname === '/api/state') {
        return json(res, 200, snapshot(local));
      }
      if (req.method === 'GET' && url.pathname === '/stream') {
        res.writeHead(200, {
          'content-type': 'text/event-stream; charset=utf-8',
          'cache-control': 'no-store',
          connection: 'keep-alive',
        });
        res.write(`event: state\ndata: ${JSON.stringify(snapshot(local))}\n\n`);
        const client = { res, local };
        clients.add(client);
        req.on('close', () => clients.delete(client));
        return;
      }

      if (req.method === 'POST') {
        // Custom header forces a CORS preflight, so other websites cannot drive this API.
        if (req.headers['x-threads-watcher'] !== '1') return json(res, 403, { error: 'forbidden' });
        const body = await readJson(req);
        if (url.pathname === '/api/test-alert') {
          onTestAlert();
          return json(res, 200, { ok: true });
        }
        if (url.pathname === '/api/check-now') {
          onCheckNow();
          return json(res, 200, { ok: true });
        }
        if (!local) return json(res, 403, { error: '只能在執行監控的這台電腦上修改設定' });
        if (url.pathname === '/api/config') {
          const cfg = setConfig(body);
          broadcast('state', snapshot(true), true);
          broadcast('state', snapshot(false), false);
          return json(res, 200, { ok: true, config: cfg });
        }
        if (url.pathname === '/api/test-discord') {
          await onTestDiscord();
          return json(res, 200, { ok: true });
        }
      }
      json(res, 404, { error: 'not found' });
    } catch (e) {
      json(res, 500, { error: e.message });
    }
  });

  function snapshot(local) {
    const cfg = { ...getConfig() };
    if (!local) cfg.discordWebhookUrl = cfg.discordWebhookUrl ? '（已設定）' : '';
    return { config: cfg, status: getStatus(), events: getEvents(), canEdit: local };
  }

  function broadcast(event, data, onlyLocal) {
    const line = `event: ${event}\ndata: ${JSON.stringify(data)}\n\n`;
    for (const c of clients) {
      if (onlyLocal === true && !c.local) continue;
      if (onlyLocal === false && c.local) continue;
      c.res.write(line);
    }
  }

  // Keep proxies and phones from dropping idle streams.
  setInterval(() => {
    for (const c of clients) c.res.write(': ping\n\n');
  }, 25_000).unref();

  const cfg = getConfig();
  server.listen(cfg.port, cfg.host);
  return { server, broadcast, clientCount: () => clients.size };
}

function json(res, code, obj) {
  res.writeHead(code, { 'content-type': 'application/json; charset=utf-8', 'cache-control': 'no-store' });
  res.end(JSON.stringify(obj));
}

function readJson(req) {
  return new Promise((resolve, reject) => {
    let data = '';
    req.on('data', (c) => {
      data += c;
      if (data.length > 100_000) reject(new Error('body too large'));
    });
    req.on('end', () => {
      try {
        resolve(data ? JSON.parse(data) : {});
      } catch (e) {
        reject(e);
      }
    });
  });
}
