# 内容能力 API `window.StarDock`（规范）

星坞为导入的 HTML 内容注入 `window.StarDock`，让页面调用宿主能力。
三端（iOS / Android / 桌面）**同形**：同一方法名、同一返回约定，
平台不支持的能力如实降级（返回 `false`），不抛错、不假装成功。
局域网联机是另一套 API：`window.StarDockLAN`，见 [lan-protocol.md](lan-protocol.md) §6。

> English summary at the end.

## 探测

```js
if (window.StarDock && window.StarDock.available) {
  const caps = window.StarDock.capabilities();
  // caps: { haptics, vibrate, keepAwake, share, openExternal, device } 全为 boolean
}
```

- `StarDock.available` — `true` 表示注入成功（普通浏览器里没有这个对象，页面须自行判空）。
- `StarDock.version` — API 版本，当前 `1`，只增不改。
- `StarDock.platform` — `'ios' | 'android' | 'desktop'`。

## 方法

| 方法 | 返回 | 说明 |
|---|---|---|
| `capabilities()` | object | 各能力在当前平台是否可用，调用前先查 |
| `haptics(style?)` | `boolean` | 触觉反馈；`style` 可选 `'light' \| 'medium' \| 'heavy' \| 'success' \| 'warning' \| 'error'`。不支持返回 `false` |
| `vibrate(pattern?)` | `boolean` | 振动，`pattern` 为毫秒数或数组（同 `navigator.vibrate`）。不支持返回 `false` |
| `keepAwake(on)` | `Promise<boolean>` | 屏幕常亮开关。页面关闭/挂起时宿主自动释放，不会永久常亮 |
| `device()` | object | 设备信息快照（见下） |
| `share({title, text, url})` | `Promise<boolean>` | 分享文案/链接；`url` 只接受 http/https。用户取消或失败返回 `false` |
| `openExternal(url)` | `Promise<boolean>` | 用系统浏览器打开链接；**只放行 http/https**，其余返回 `false` |

约定：

- 所有方法永不抛错；失败一律以 `false` / `Promise<false>` 表示。
- 异步方法 3 秒无宿主回执按失败处理，页面不要无限等。
- `share` / `openExternal` 的 URL 在注入层与宿主层双重校验协议，
  `javascript:`、`file:`、自定义 scheme 一律拒绝。

`device()` 返回：

```js
{
  platform: 'desktop',          // ios | android | desktop
  userAgent: '…',
  language: 'zh-CN',
  screen: { width, height, devicePixelRatio },
  touch: true,                  // 是否支持触摸
  maxTouchPoints: 5
}
```

## 各端实现状态

| 能力 | iOS | Android | 桌面 |
|---|---|---|---|
| haptics | 原生触觉 | 原生振动反馈 | ❌ 无硬件，no-op 返回 `false` |
| vibrate | ❌ WebKit 无振动，返回 `false` | 原生振动（需权限声明） | ❌ no-op 返回 `false` |
| keepAwake | 原生常亮 | 原生常亮 | ✅ `powerSaveBlocker`（prevent-display-sleep） |
| share | 系统分享面板 | 系统分享面板 | 降级：复制分享文案到剪贴板并提示 |
| openExternal | 系统浏览器 | 系统浏览器 | ✅ `shell.openExternal`（仅 http/https） |
| device | ✅ | ✅ | ✅ |

桌面实现：`desktop/guest-preload.js` 注入 → 宿主渲染层转发 →
主进程 `capability:action` IPC 做最终校验与执行。页面拿不到
IPC 本体、文件系统或 Node。

## 示例

```html
<button id="win">过关</button>
<script>
document.getElementById('win').onclick = async () => {
  const sd = window.StarDock;
  if (!sd) return;                       // 普通浏览器：静默降级
  sd.haptics('success');                 // 桌面返回 false，无副作用
  await sd.keepAwake(true);              // 展示页常亮
  await sd.share({ title: '我过关了', url: location.href });
};
</script>
```

---

## English summary

StarDock injects `window.StarDock` into imported HTML on iOS, Android
and desktop with one shared shape. Probe with `StarDock.available` and
`StarDock.capabilities()` first; unsupported capabilities return
`false` (never throw). `haptics(style?)` and `vibrate(pattern?)` are
synchronous booleans; `keepAwake(on)`, `share({title,text,url})` and
`openExternal(url)` return `Promise<boolean>` (3s host timeout =
`false`). `share`/`openExternal` accept http/https URLs only, checked
in both the injected layer and the host. Desktop has no vibration
hardware (`haptics`/`vibrate` are no-ops), implements `keepAwake` via
Electron `powerSaveBlocker`, degrades `share` to copy-to-clipboard,
and opens external links via `shell.openExternal`. LAN multiplayer is
the separate `window.StarDockLAN` API (see lan-protocol.md §6).
