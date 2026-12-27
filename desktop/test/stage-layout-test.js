// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
'use strict';
/*
 * 舞台布局回归测试（无 GUI）：node test/stage-layout-test.js
 *
 * 背景 bug：打开配置后空状态遮罩未隐藏、手机窗格内容偏移。
 * 根因是新建窗格时 layoutPane → injectSafeVars 在 webview dom-ready
 * 之前调用 executeJavaScript，Electron 对此同步抛错（不是 rejected
 * Promise），异常中断 openProfile，activate() 没执行：遮罩不隐藏、
 * layoutPanes 没跑、窗格未缩放。另多窗格时窗格头自然宽度撑宽整列，
 * 实际总宽超过缩放计算，居中溢出导致偏移/裁切。
 *
 * 本测试用最小假 DOM 真正执行 renderer/app.js，并按 Electron 语义
 * 模拟 webview（dom-ready 前调用方法同步抛错），驱动
 * 打开 → 加屏 → 旋转 → 移除 → 切换 → 关闭 → 挂起/恢复 全流程，
 * 断言遮罩显隐与窗格几何；另对 styles.css 做静态断言。
 */
const assert = require('assert');
const fs = require('fs');
const path = require('path');
const vm = require('vm');
const shared = require('../shared.js');
const perfCore = require('../perf-core.js');
const workspaceCore = require('../workspace-core.js');

const ROOT = path.join(__dirname, '..');
let passed = 0;
function ok(name, cond, extra) {
  assert.ok(cond, name + (extra ? '（' + extra + '）' : ''));
  passed++;
  console.log('  ✓ ' + name);
}

/* ---------------- 最小假 DOM ---------------- */
const VOID = new Set(['META', 'LINK', 'IMG', 'INPUT', 'BR', 'HR']);
function decodeEntities(s) {
  return String(s).replace(/&quot;/g, '"').replace(/&#39;/g, "'")
    .replace(/&lt;/g, '<').replace(/&gt;/g, '>').replace(/&amp;/g, '&');
}
function datasetKey(attr) {
  return attr.slice(5).replace(/-([a-z])/g, (_, c) => c.toUpperCase());
}

class El {
  constructor(tag) {
    this.tagName = String(tag).toUpperCase();
    this.children = [];
    this.parent = null;
    this.attributes = {};
    this.dataset = {};
    this.style = {};
    this._classes = new Set();
    this._text = '';
    this._listeners = {};
    this._value = undefined;
    this.hidden = false;
    this.disabled = false;
    this.checked = false;
    this.clientWidth = 0;
    this.clientHeight = 0;
    this.scrollTop = 0;
    this.scrollHeight = 0;
    const self = this;
    this.classList = {
      add: (...cs) => cs.forEach((c) => self._classes.add(c)),
      remove: (...cs) => cs.forEach((c) => self._classes.delete(c)),
      contains: (c) => self._classes.has(c),
      toggle: (c, force) => {
        const on = force === undefined ? !self._classes.has(c) : !!force;
        if (on) self._classes.add(c); else self._classes.delete(c);
        return on;
      }
    };
    if (this.tagName === 'WEBVIEW') makeWebview(this);
  }
  get className() { return Array.from(this._classes).join(' '); }
  set className(v) { this._classes = new Set(String(v).split(/\s+/).filter(Boolean)); }
  get id() { return this.attributes.id || ''; }
  set id(v) { this.attributes.id = String(v); }
  get firstChild() { return this.children[0] || null; }
  /* 假布局：窗格头在列宽 < 600 时换成两行（72px），否则单行（36px） */
  get offsetHeight() {
    if (this._classes.has('pane-head')) {
      const w = this.parent ? parseFloat(this.parent.style.width) : NaN;
      return Number.isFinite(w) && w < 600 ? 72 : 36;
    }
    return 0;
  }
  get offsetWidth() { return parseFloat(this.style.width) || 0; }
  get value() {
    if (this.tagName === 'SELECT') {
      const options = this.children.filter((c) => c.tagName === 'OPTION');
      if (this._value !== undefined && options.some((o) => o.value === this._value)) return this._value;
      const selected = options.find((o) => o.attributes.selected !== undefined);
      if (selected) return selected.value;
      return options.length ? options[0].value : '';
    }
    return this._value !== undefined ? this._value : (this.attributes.value || '');
  }
  set value(v) { this._value = String(v); }
  get textContent() { return this._text + this.children.map((c) => c.textContent).join(''); }
  set textContent(v) { this.children = []; this._text = String(v); }
  set innerHTML(html) {
    this.children = [];
    this._text = '';
    parseInto(String(html), this);
  }
  get innerHTML() { return this._text; }
  setAttribute(name, value) {
    this.attributes[name] = String(value);
    if (name === 'class') this.className = value;
    else if (name === 'hidden') this.hidden = true;
    else if (name === 'checked') this.checked = true;
    else if (name.startsWith('data-')) this.dataset[datasetKey(name)] = String(value);
    else if (name === 'src') this.src = String(value);
  }
  getAttribute(name) { return name in this.attributes ? this.attributes[name] : null; }
  appendChild(child) {
    if (child.parent) child.remove();
    child.parent = this;
    this.children.push(child);
    return child;
  }
  remove() {
    if (this.parent) {
      this.parent.children = this.parent.children.filter((c) => c !== this);
      this.parent = null;
    }
  }
  replaceChildren(...nodes) {
    this.children = [];
    this._text = '';
    nodes.forEach((n) => this.appendChild(n));
  }
  addEventListener(type, fn) { (this._listeners[type] = this._listeners[type] || []).push(fn); }
  dispatch(type, props) {
    if (this.tagName === 'WEBVIEW' && type === 'dom-ready') this._domReady = true;
    const event = Object.assign({
      type, target: this, currentTarget: this,
      preventDefault() {}, stopPropagation() { this._stopped = true; }
    }, props || {});
    let node = this;
    while (node) {
      event.currentTarget = node;
      (node._listeners[type] || []).slice().forEach((fn) => fn(event));
      if (event._stopped) break;
      node = node.parent;
    }
    return event;
  }
  click() { if (!this.disabled) this.dispatch('click'); }
  focus() {}
  select() {}
  matches(selector) {
    return selector.split(',').some((part) => {
      const m = part.trim().match(/^([a-zA-Z][\w-]*)?((?:\.[\w-]+|\[[^\]]+\])*)$/);
      if (!m) return false;
      if (m[1] && this.tagName !== m[1].toUpperCase()) return false;
      const rest = m[2] || '';
      for (const cls of rest.matchAll(/\.([\w-]+)/g)) {
        if (!this._classes.has(cls[1])) return false;
      }
      for (const attr of rest.matchAll(/\[([\w-]+)(?:="([^"]*)")?\]/g)) {
        const actual = attr[1] === 'class' ? this.className : this.attributes[attr[1]];
        if (actual === undefined) return false;
        if (attr[2] !== undefined && String(actual) !== attr[2]) return false;
      }
      return true;
    });
  }
  querySelectorAll(selector) {
    const out = [];
    const walk = (node) => node.children.forEach((child) => {
      if (child.matches(selector)) out.push(child);
      walk(child);
    });
    walk(this);
    return out;
  }
  querySelector(selector) { return this.querySelectorAll(selector)[0] || null; }
  closest(selector) {
    let node = this;
    while (node) {
      if (node.matches && node.matches(selector)) return node;
      node = node.parent;
    }
    return null;
  }
}

function makeWebview(el) {
  el._domReady = false;
  el._execAttempts = 0;
  el._execCalls = [];
  const guard = () => {
    if (!el._domReady) {
      throw new Error('The WebView must be attached to the DOM and the dom-ready event emitted before this method can be called.');
    }
  };
  el.executeJavaScript = (code) => {
    el._execAttempts++;
    guard();
    el._execCalls.push(code);
    return Promise.resolve();
  };
  el.capturePage = async () => {
    guard();
    return {
      resize: () => ({ toDataURL: () => 'data:image/png;base64,AAAA' }),
      toDataURL: () => 'data:image/png;base64,AAAA'
    };
  };
  el.reload = () => guard();
  el.loadURL = () => guard();
  el.send = () => guard();
  el.canGoBack = () => { guard(); return false; };
  el.canGoForward = () => { guard(); return false; };
  el.goBack = () => guard();
  el.goForward = () => guard();
  el.openDevTools = () => guard();
}

function parseInto(html, root) {
  const stack = [root];
  let skipping = null;
  const tokens = html.match(/<!--[\s\S]*?-->|<!DOCTYPE[^>]*>|<\/?[a-zA-Z][^>]*>|[^<]+/g) || [];
  for (const token of tokens) {
    if (skipping) {
      if (new RegExp('^</' + skipping + '\\s*>$', 'i').test(token)) skipping = null;
      continue;
    }
    if (token.startsWith('<!--') || /^<!DOCTYPE/i.test(token)) continue;
    if (!token.startsWith('<')) {
      stack[stack.length - 1]._text += decodeEntities(token);
      continue;
    }
    const close = token.match(/^<\/([a-zA-Z][\w-]*)\s*>$/);
    if (close) {
      const name = close[1].toUpperCase();
      for (let i = stack.length - 1; i > 0; i--) {
        if (stack[i].tagName === name) { stack.length = i; break; }
      }
      continue;
    }
    const open = token.match(/^<([a-zA-Z][\w-]*)((?:\s+[\w-]+(?:\s*=\s*(?:"[^"]*"|'[^']*'|[^\s>]+))?)*)\s*(\/?)>$/);
    if (!open) continue;
    const el = new El(open[1]);
    for (const attr of (open[2] || '').matchAll(/([\w-]+)(?:\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s>]+)))?/g)) {
      el.setAttribute(attr[1], decodeEntities(attr[2] ?? attr[3] ?? attr[4] ?? ''));
    }
    stack[stack.length - 1].appendChild(el);
    if (el.tagName === 'SCRIPT' || el.tagName === 'STYLE') { skipping = el.tagName; continue; }
    if (!VOID.has(el.tagName) && open[3] !== '/') stack.push(el);
  }
  return root;
}

/* ---------------- 装载 renderer ---------------- */
const html = fs.readFileSync(path.join(ROOT, 'renderer', 'index.html'), 'utf8');
const docRoot = parseInto(html, new El('#root'));
const documentElement = docRoot.children.find((c) => c.tagName === 'HTML') || docRoot;
const document = {
  documentElement,
  createElement: (tag) => new El(tag),
  getElementById: (id) => docRoot.querySelectorAll('[id]').find((el) => el.id === id) || null,
  querySelectorAll: (sel) => docRoot.querySelectorAll(sel),
  querySelector: (sel) => docRoot.querySelector(sel),
  addEventListener: () => {}
};
const $ = (id) => document.getElementById(id);

const profiles = [
  { id: 'p1', name: '配置一', entry: 'index.html', entryUrl: 'file:///p1/index.html', partition: 'persist:stardock-p1', updatedAt: 1700000000000 },
  { id: 'p2', name: '配置二', entry: 'index.html', entryUrl: 'file:///p2/index.html', partition: 'persist:stardock-p2', updatedAt: 1700000000000 }
];
const settings = {
  language: 'zh', theme: 'dark', defaultDevice: 'iphone-17-pro-max',
  deviceName: '测试机', autoReload: true, updateCheck: false
};
const api = {
  invoke: async (channel) => {
    switch (channel) {
      case 'app:info': return { version: '0.0.0-test', systemLocale: 'zh-CN', systemDark: true, guestPreloadUrl: 'file:///guest-preload.js' };
      case 'settings:get': return Object.assign({}, settings);
      case 'settings:set': return Object.assign({}, settings);
      case 'profiles:list': return JSON.parse(JSON.stringify(profiles));
      case 'lan:snapshot': return { available: true, state: { connected: false, role: 'none', room: '', selfId: '', peerCount: 0 }, peers: [], code: '' };
      default: return null;
    }
  },
  on: () => {},
  pathForFile: () => null
};
const rafQueue = [];
const windowObj = {
  StarDockShared: shared,
  StarDockPerfCore: perfCore,
  StarDockWorkspace: workspaceCore,
  stardock: api,
  addEventListener: () => {},
  matchMedia: () => ({ matches: false })
};
const sandbox = {
  window: windowObj,
  document,
  console,
  setTimeout,
  clearTimeout,
  setInterval: () => 0,
  clearInterval: () => {},
  confirm: () => true,
  localStorage: { _m: {}, getItem(k) { return this._m[k] ?? null; }, setItem(k, v) { this._m[k] = String(v); } },
  requestAnimationFrame: (cb) => { rafQueue.push(cb); return rafQueue.length; }
};
vm.createContext(sandbox);

/* 舞台尺寸：模拟 1440×920 窗口下右侧舞台 */
const STAGE_W = 1100, STAGE_H = 760;
$('stage-wrap').clientWidth = STAGE_W;
$('stage-wrap').clientHeight = STAGE_H;

const flush = async () => { for (let i = 0; i < 5; i++) await new Promise((r) => setImmediate(r)); };
const flushRaf = () => { while (rafQueue.length) rafQueue.shift()(); };
const cardOf = (id) => document.querySelectorAll('.profile-card').find((c) => c.dataset.id === id);
const cardBtn = (id, act) => cardOf(id).querySelectorAll('button[data-act]').find((b) => b.dataset.act === act);
const visiblePanes = () => document.querySelectorAll('.device-pane')
  .filter((pane) => pane.parent && pane.parent.style.display !== 'none');
const paneWidth = (pane) => parseFloat(pane.style.width);
const scaleBoxOf = (pane) => pane.querySelector('.pane-scale');
function assertPanesFit(label) {
  const panes = visiblePanes();
  const total = panes.reduce((sum, p) => sum + paneWidth(p), 0) + 28 * Math.max(0, panes.length - 1) + 52;
  ok(label + '：窗格总宽不溢出舞台', total <= STAGE_W + 1, 'total=' + total);
  panes.forEach((pane, i) => {
    ok(label + '：窗格' + (i + 1) + '列宽 == 缩放后机身宽（窗格头不撑列）',
      pane.style.width === scaleBoxOf(pane).style.width,
      'col=' + pane.style.width + ' box=' + scaleBoxOf(pane).style.width);
    const usedH = parseFloat(scaleBoxOf(pane).style.height) +
      pane.querySelector('.pane-head').offsetHeight + 10 + 52;
    ok(label + '：窗格' + (i + 1) + '整体高度落在舞台内', usedH <= STAGE_H + 1, 'usedH=' + usedH);
  });
}

async function main() {
  vm.runInContext(fs.readFileSync(path.join(ROOT, 'renderer', 'app.js'), 'utf8'), sandbox, { filename: 'app.js' });
  await flush();

  console.log('冷启动空状态');
  ok('无激活配置时遮罩显示', $('stage-empty').hidden === false);
  ok('初始无窗格', visiblePanes().length === 0);

  console.log('首次打开配置（原 bug 场景）');
  cardBtn('p1', 'open').click();
  await flush();
  ok('打开后遮罩隐藏', $('stage-empty').hidden === true);
  ok('打开未报错（toast 无 dom-ready 异常）', !$('toast').textContent.includes('dom-ready'), $('toast').textContent);
  ok('一个窗格可见', visiblePanes().length === 1);
  const pane1 = visiblePanes()[0];
  const wv1 = pane1.querySelector('webview');
  ok('dom-ready 前未调用 executeJavaScript（不触发同步抛错）', wv1._execAttempts === 0);
  ok('首帧已同步缩放（不等 rAF）', parseFloat(scaleBoxOf(pane1).style.width) > 0 &&
    pane1.querySelector('.device-frame').style.transform.startsWith('scale('));
  assertPanesFit('单窗格');
  const widthBeforeRaf = pane1.style.width;
  flushRaf();
  ok('rAF 补布局后尺寸不变（无二次偏移）', pane1.style.width === widthBeforeRaf);
  ok('工具栏可用', $('btn-add-pane').disabled === false);
  ok('当前配置名显示', $('current-name').textContent === '配置一');

  console.log('dom-ready 后注入安全区');
  wv1.dispatch('dom-ready');
  await flush();
  ok('dom-ready 后注入了安全区变量', wv1._execCalls.some((c) => c.includes('--stardock-safe-top:59px')));
  ok('注入后遮罩仍隐藏', $('stage-empty').hidden === true);

  console.log('加一屏（多窗格）');
  $('btn-add-pane').click();
  await flush();
  ok('两个窗格可见', visiblePanes().length === 2);
  ok('遮罩仍隐藏', $('stage-empty').hidden === true);
  const wv2 = visiblePanes()[1].querySelector('webview');
  ok('新窗格 dom-ready 前未调用 executeJavaScript', wv2._execAttempts === 0);
  assertPanesFit('双窗格');
  flushRaf();

  console.log('旋转 + 移除窗格');
  visiblePanes()[0].querySelector('.pane-rotate').click();
  await flush();
  ok('横屏后遮罩仍隐藏', $('stage-empty').hidden === true);
  assertPanesFit('横屏双窗格');
  visiblePanes()[0].querySelector('.pane-rotate').click();
  visiblePanes()[1].querySelector('.pane-remove').click();
  await flush();
  ok('移除后剩一个窗格', visiblePanes().length === 1);
  ok('移除后遮罩仍隐藏', $('stage-empty').hidden === true);
  assertPanesFit('移除后单窗格');
  flushRaf();

  console.log('切换配置');
  cardBtn('p2', 'open').click();
  await flush();
  ok('打开第二个配置后遮罩隐藏', $('stage-empty').hidden === true);
  ok('只显示第二个配置的窗格', visiblePanes().length === 1 &&
    visiblePanes()[0].querySelector('webview').src.includes('/p2/'));
  ok('切换后首帧已缩放', parseFloat(scaleBoxOf(visiblePanes()[0]).style.width) > 0);
  assertPanesFit('切换后');
  cardOf('p1').click();
  await flush();
  ok('点卡片切回第一个配置', visiblePanes().length === 1 &&
    visiblePanes()[0].querySelector('webview').src.includes('/p1/'));
  ok('切回后遮罩隐藏', $('stage-empty').hidden === true);
  flushRaf();

  console.log('关闭回退与回空状态');
  cardBtn('p1', 'close').click();
  await flush();
  ok('关闭激活配置后回退到另一个运行配置', visiblePanes().length === 1 &&
    visiblePanes()[0].querySelector('webview').src.includes('/p2/'));
  ok('回退后遮罩仍隐藏', $('stage-empty').hidden === true);
  cardBtn('p2', 'close').click();
  await flush();
  ok('全部关闭后遮罩重新显示', $('stage-empty').hidden === false);
  ok('全部关闭后无窗格', visiblePanes().length === 0);
  ok('全部关闭后当前名清空', $('current-name').textContent === '');

  console.log('挂起 / 恢复');
  cardBtn('p1', 'open').click();
  await flush();
  visiblePanes()[0].querySelector('webview').dispatch('dom-ready');
  $('btn-suspend').click();
  await flush();
  ok('挂起后遮罩显示', $('stage-empty').hidden === false);
  ok('挂起坞显示', $('suspended-dock').hidden === false);
  const resumeBtn = $('suspended-cards').querySelectorAll('button')
    .find((b) => b.dataset.act === 'resume');
  resumeBtn.click();
  await flush();
  ok('恢复后遮罩隐藏', $('stage-empty').hidden === true);
  ok('恢复后窗格可见且已缩放', visiblePanes().length === 1 &&
    parseFloat(scaleBoxOf(visiblePanes()[0]).style.width) > 0);
  assertPanesFit('恢复后');
  cardBtn('p1', 'close').click();
  await flush();
  ok('最终关闭后回空状态', $('stage-empty').hidden === false);

  console.log('styles.css 静态断言');
  const css = fs.readFileSync(path.join(ROOT, 'renderer', 'styles.css'), 'utf8');
  ok('[hidden] 全局压过 display:flex', /\[hidden\]\s*\{\s*display:\s*none\s*!important/.test(css));
  ok('空状态遮罩不挡点击', /\.stage-empty\s*\{[^}]*pointer-events:\s*none/.test(css));
  ok('窗格头在列宽内换行', /\.pane-head\s*\{[^}]*flex-wrap:\s*wrap/.test(css));
  ok('舞台溢出时 safe center 不裁左侧', /justify-content:\s*safe center/.test(css));
  ok('缩放盒不被列 flex 压缩', /\.pane-scale\s*\{\s*flex:\s*none/.test(css));

  console.log('\n全部通过：' + passed + ' 项');
}

main().catch((err) => {
  console.error('\nFAIL:', err && err.message);
  process.exit(1);
});
