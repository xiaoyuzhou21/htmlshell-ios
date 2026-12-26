#!/usr/bin/env node
// 60 秒首玩度量：模拟分享落地页链路（拉目录→下载包→验 sha256），
// 镜像优先、源站对冲口径与 docs/share/index.html 一致。
// 用法：node docs/share/first-play-bench.mjs [--local <stardock-games 仓库路径>]
//   默认走真实镜像/源站网络；--local 用本地 catalog+packages 计时
//   （无网络环境验链路下限，不代表真实网速）。
// 输出 JSON；任一旗舰全链路 >60s 或校验失败退出码 1，网络全断退出码 2。
import {readFileSync, existsSync} from 'node:fs';
import {createHash} from 'node:crypto';
import {join} from 'node:path';

const MIRROR = 'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/catalog.json';
const RAW = 'https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/catalog.json';
const BUDGET_MS = 60000;
const localIdx = process.argv.indexOf('--local');
const localRoot = localIdx >= 0 ? process.argv[localIdx + 1] : null;

const sha256 = (buf) => createHash('sha256').update(buf).digest('hex');
async function timedFetch(url, ms) {
  const t0 = performance.now();
  const r = await fetch(url, {cache: 'no-store',
    signal: AbortSignal.timeout(ms)});
  if (!r.ok) throw new Error('http-' + r.status);
  const buf = Buffer.from(await r.arrayBuffer());
  return {buf, ms: performance.now() - t0};
}
const mirrorURL = (u) => u.replace(
  'https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/',
  'https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/');

async function main() {
  const report = {mode: localRoot ? 'local' : 'network',
    at: new Date().toISOString(), budgetMs: BUDGET_MS, titles: []};
  let catalog, catalogMs;
  if (localRoot) {
    const t0 = performance.now();
    catalog = JSON.parse(readFileSync(join(localRoot, 'catalog.json'), 'utf8'));
    catalogMs = performance.now() - t0;
  } else {
    // 与落地页同口径：镜像先行，1.2s 未决对冲源站，先到者胜
    const t0 = performance.now();
    const attempt = (url) => timedFetch(url, 4000)
      .then(({buf}) => JSON.parse(buf.toString('utf8')));
    catalog = await Promise.any([
      attempt(MIRROR),
      new Promise((res, rej) => setTimeout(
        () => attempt(RAW).then(res, rej), 1200)),
    ]).catch(() => null);
    catalogMs = performance.now() - t0;
    if (!catalog) {
      report.error = 'catalog unreachable from mirror and raw';
      console.log(JSON.stringify(report, null, 1));
      process.exit(2);
    }
  }
  report.catalogMs = Math.round(catalogMs);
  report.catalogApps = catalog.apps.length;
  const flagships = catalog.apps.filter(a => a.flagship)
    .sort((x, y) => x.flagship.rank - y.flagship.rank);
  let fail = 0;
  for (const app of flagships) {
    const t0 = performance.now();
    let ok = false, source = null, error = null;
    try {
      let buf;
      if (localRoot) {
        const path = join(localRoot, 'packages', app.slug + '.stardock');
        if (!existsSync(path)) throw new Error('package missing');
        buf = readFileSync(path); source = 'local';
      } else {
        try {
          ({buf} = await timedFetch(mirrorURL(app.downloadURL), 15000));
          source = 'mirror';
          if (buf.length !== app.size || sha256(buf) !== app.sha256)
            throw new Error('mirror verify failed');
        } catch (e) {
          ({buf} = await timedFetch(app.downloadURL, 15000));
          source = 'raw';
        }
      }
      ok = buf.length === app.size && sha256(buf) === app.sha256;
      if (!ok) error = 'size/sha256 mismatch';
    } catch (e) { error = String(e.message || e); }
    const totalMs = Math.round(catalogMs + (performance.now() - t0));
    if (!ok || totalMs > BUDGET_MS) fail++;
    report.titles.push({rank: app.flagship.rank, slug: app.slug,
      name: app.name, size: app.size, source, ok, error, totalMs});
  }
  const totals = report.titles.map(t => t.totalMs).sort((a, b) => a - b);
  report.medianMs = totals[Math.floor(totals.length / 2)] ?? null;
  report.maxMs = totals[totals.length - 1] ?? null;
  report.pass = fail === 0 && report.titles.length === 10;
  console.log(JSON.stringify(report, null, 1));
  process.exit(report.pass ? 0 : 1);
}
main();
