#!/usr/bin/env node
// 分享零门槛链路静态自测（零依赖）：对冲竞速/超时/重试/校验不绕过/
// 深链带 sha256/沙箱无 allow-same-origin/外链不自动播放。
import {readFileSync} from 'node:fs';
import {dirname, join} from 'node:path';
import {fileURLToPath} from 'node:url';

const DOCS = join(dirname(fileURLToPath(import.meta.url)), '..');
const share = readFileSync(join(DOCS, 'share/index.html'), 'utf8');
const pwa = readFileSync(join(DOCS, 'pwa/index.html'), 'utf8');
let fail = 0;
const check = (ok, msg) => { console.log((ok ? '  ✓ ' : '  ✗ ') + msg); if (!ok) fail++; };

for (const [name, s] of [['share', share], ['pwa', pwa]]) {
  console.log(name + ':');
  const scripts = [...s.matchAll(/<script>([\s\S]*?)<\/script>/g)].map(x => x[1]);
  let syntax = scripts.length > 0;
  for (const sc of scripts) { try { new Function(sc); } catch { syntax = false; } }
  check(syntax, `内联脚本语法通过（${scripts.length} 段）`);
  check(s.includes('AbortController') && s.includes('ctl.abort()'),
    '下载/目录带超时中止');
  check(s.includes('fetchCatalogRound') && s.includes('1200'),
    '目录镜像先行+1.2s 对冲源站');
  check(s.includes('2500'), '包下载镜像先行+2.5s 对冲源站');
  check(s.includes("kind === 'blocked'") || s.includes("kind==='blocked'"),
    '被拦截来源不胜出');
  check(s.includes('__sdFirstPlay'), '首玩分阶段计时打点');
  check(s.includes('stardock://import?url=') && s.includes('sha256='),
    '深链导入带 sha256（App 内确认，不静默安装）');
  check(!/\.innerHTML\s*=\s*[^'\s]/.test(s) && !/\.innerHTML\s*=\s*'[^']/.test(s),
    '无非空 innerHTML 赋值（参数 textContent 渲染）');
}
console.log('share 专属:');
check(share.includes('rel="preload" as="script" href="../stardock-play.js"'),
  '试玩核心预加载（与拉目录并行）');
check(share.includes("t('retry')") && share.includes('playAttempts'),
  '试玩失败可重试（按钮变重试）');
check(share.includes('sandbox="allow-scripts allow-modals allow-forms"') &&
  !share.includes('allow-same-origin'), '沙箱 iframe 无 allow-same-origin');
check(share.includes("qs.get('autoplay') !== '0'"),
  '仅官方精选自动开玩（外链分支无 autoplay）');
check(share.includes('catalogCache = null'), '目录失败不缓存，可重试');
console.log('pwa 专属:');
check(pwa.includes('重试加载'), '目录失败有重试按钮');
check(pwa.includes('正在校验完整性'), '校验阶段状态可见');

console.log(fail ? `\n分享自测失败 ${fail} 项` : '\n分享自测全部通过');
process.exit(fail ? 1 : 0);
