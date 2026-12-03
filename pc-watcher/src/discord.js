// Sends alerts to a Discord channel webhook, retrying on rate limits.

const COLOR_THREADS = 0xe0245e;
const COLOR_FB = 0x1877f2;

export async function sendDiscord(webhookUrl, payload, attempt = 0) {
  if (!webhookUrl) return { ok: false, skipped: true };
  const res = await fetch(webhookUrl, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ username: 'Threads / FB 追蹤警報', ...payload }),
  });
  if (res.status === 429 && attempt < 3) {
    const body = await res.json().catch(() => ({}));
    await new Promise((r) => setTimeout(r, Math.ceil((body.retry_after || 1) * 1000) + 250));
    return sendDiscord(webhookUrl, payload, attempt + 1);
  }
  if (!res.ok) {
    const text = await res.text().catch(() => '');
    throw new Error(`Discord ${res.status}: ${text.slice(0, 200)}`);
  }
  return { ok: true };
}

export function postPayload(ev, mention) {
  const isFb = ev.platform === 'facebook';
  const kind = isFb ? '文章' : (ev.kind === 'reply' ? '留言' : '串文');
  const who = isFb ? (ev.author || ev.user) : `@${ev.user}`;
  const prefix = isFb ? '[FB] ' : '';
  const embed = {
    title: `${prefix}${who} 發了新${kind}`,
    url: ev.url,
    description: (ev.replyTo ? `↪ 回覆 ${ev.replyTo}\n\n` : '') + (ev.text || '（沒有文字，點標題查看）').slice(0, 3500),
    color: isFb ? COLOR_FB : COLOR_THREADS,
    timestamp: new Date(ev.ts || Date.now()).toISOString(),
    footer: { text: isFb ? 'Facebook · 文章' : `Threads · ${kind}` },
  };
  if (ev.image) embed.image = { url: ev.image };
  return {
    username: isFb ? 'Facebook 追蹤警報' : 'Threads 追蹤警報',
    content: `${mention ? mention + ' ' : ''}🔔 **${prefix}${who}** 有新${kind}：${ev.url}`,
    embeds: [embed],
    allowed_mentions: { parse: ['everyone', 'users', 'roles'] },
  };
}

export function textPayload(text) {
  return { content: text, allowed_mentions: { parse: [] } };
}
