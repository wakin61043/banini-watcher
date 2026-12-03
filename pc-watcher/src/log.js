export function log(...args) {
  const t = new Date().toLocaleString('zh-TW', { hour12: false });
  console.log(`[${t}]`, ...args);
}
