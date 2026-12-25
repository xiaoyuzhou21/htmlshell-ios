# 内容能力 API `window.StarDock`（版本化规范）

星坞为导入的 HTML 内容注入 `window.StarDock`，让页面调用宿主能力。
三端（iOS / Android / 桌面）**同形**：同一方法名、同一返回约定，
平台不支持的能力如实降级（返回 `false`），不抛错、不假装成功。
局域网联机是另一套 API：`window.StarDockLAN`，见 [lan-protocol.md](lan-protocol.md) §6。
权限模型与审计设计见 [permission-audit.md](permission-audit.md) 与
[stardock-package.md](stardock-package.md)「权限模型」。

> English summary at the end.
>
> **状态标注约定**：本文每项能力标注「已实现 / 部分 / 未实现 / 不适用」。
> 未实现项是**规范预留**（名称、语义、降级先定死），不是已交付功能；
> 页面必须以 `capabilities()` 探测结果为准，不得假设存在。

## 版本与 capability 协商

| 字段 | 含义 |
|---|---|
| `StarDock.available` | `true` 表示注入成功（普通浏览器/PWA 里没有这个对象，页面须自行判空） |
| `StarDock.version` | API 版本。iOS/桌面为数字 `1`；**Android 现状为应用版本字符串**（如 `'1.12.2'`，历史漂移，见下「已知漂移」） |
| `StarDock.appVersion` | 宿主应用版本字符串（iOS/Android 提供；桌面现状未提供，属漂移） |
| `StarDock.platform` | `'ios' \| 'android' \| 'desktop'` |
| `StarDock.capabilities()` | 能力清单：键为能力名，值为 boolean。**协商的唯一依据** |

协商规则（v1 起生效，v2 沿用）：

1. **只增不改**：已发布的方法名、参数、返回类型永不变更或删除；
   新能力以新键加入 `capabilities()`、以新方法加入对象。
2. **探测先行**：页面调用任何能力前先查 `capabilities()[name] === true`；
   键缺失与 `false` 等价（未实现/不支持/被权限拒绝均可表现为缺失或 `false`）。
3. **不靠版本号分支**：`version` 只用于日志与粗粒度兼容判断；
   功能判断一律走 `capabilities()`，因为同一 API 版本在不同平台/权限下
   可用集不同。
4. **权限即能力**：某能力需要 manifest 权限而包未声明（或用户已撤销）时，
   `capabilities()` 对应键应为 `false`，调用返回 `false`/`Promise<false>`，
   不弹系统权限框、不静默提权（现状差距见 permission-audit.md）。
5. **降级语义统一**：不支持 = 返回 `false`（同步）或 `Promise<false>`（异步），
   永不抛错、永不假装成功；异步方法 3 秒无宿主回执按失败处理。

### v1（已实现）能力清单

`haptics` · `vibrate` · `keepAwake` · `share` · `openExternal` · `device`
（局域网联机走 `StarDockLAN`，不在本清单内。）

### v2（规范预留，未实现）

下表「能力全集」中标「未实现」者为 v2 候选。v2 发布时 `version` 升为 `2`，
`capabilities()` 增键，v1 页面不受影响。v2 方法形态约定（先定死，避免各端自创）：

- 异步一律 `Promise<result|false>`，失败 `false`，不 reject；
- 订阅型能力（传感器/定位 watch/蓝牙/NFC/局域网发现）统一
  `onX(cb) -> unsubscribe()`，页面隐藏/退出时宿主自动退订并释放硬件；
- 每次调用宿主侧限频 + 主框架校验（沿用 v1 的 rate-limit 与 main-frame 门）；
- 敏感能力（相机/麦克风/定位/相册/文件/蓝牙/NFC/加密存储）必须先过
  manifest 权限闸（见 permission-audit.md），无声明即 `capabilities()` 为 `false`。

## v1 方法

| 方法 | 返回 | 说明 |
|---|---|---|
| `capabilities()` | object | 各能力在当前平台/权限下是否可用，调用前先查 |
| `haptics(style?)` | `boolean` | 触觉反馈；`style` 可选 `'light' \| 'medium' \| 'heavy' \| 'success' \| 'warning' \| 'error'`。不支持返回 `false` |
| `vibrate(pattern?)` | `boolean` | 振动，`pattern` 为毫秒数或数组（同 `navigator.vibrate`）。不支持返回 `false` |
| `keepAwake(on)` | `Promise<boolean>` | 屏幕常亮开关。页面关闭/挂起时宿主自动释放，不会永久常亮 |
| `device()` | object | 设备信息快照（见下） |
| `share({title, text, url})` | `Promise<boolean>` | 分享文案/链接；`url` 只接受 http/https。用户取消或失败返回 `false` |
| `openExternal(url)` | `Promise<boolean>` | 用系统浏览器打开链接；**只放行 http/https**，其余返回 `false` |

约定：

- 所有方法永不抛错；失败一律以 `false` / `Promise<false>` 表示
  （Android 现状偏差见「已知漂移」，`await` 两种形态都兼容）。
- `share` / `openExternal` 的 URL 在注入层与宿主层双重校验协议，
  `javascript:`、`file:`、自定义 scheme 一律拒绝。
- `haptics`/`vibrate`/`keepAwake` 无需 manifest 权限，但宿主限频防滥用，
  页面退出/切后台自动复位（keepAwake 释放、振动脉冲取消）。

`device()` 返回（各端字段为超集关系，页面只依赖公共子集）：

```js
{
  platform: 'desktop',          // ios | android | desktop
  userAgent: '…',
  language: 'zh-CN',
  screen: { width, height, devicePixelRatio },
  touch: true,                  // 是否支持触摸
  maxTouchPoints: 5
  // iOS 额外: model, os, locale, dark, safeArea{top,bottom,left,right},
  //           screen.scale; Android 以原生 deviceInfo 为准
}
```

## 能力全集与四端支持矩阵

图例：✅ 已实现 · 🟡 部分（Web 标准/宿主功能代偿，非 StarDock API）·
❌ 未实现 · — 不适用。PWA 指 `docs/pwa/` 轻量版（浏览器内运行，
**不注入** `window.StarDock`，只能用 Web 标准且受浏览器权限体系约束）。

| 能力 | 入口 | 权限 | iOS | Android | 桌面 | PWA | 降级语义 |
|---|---|---|---|---|---|---|---|
| 文件（选取/保存） | Web 标准 `input[type=file]` + `downloads` | `downloads`（保存） | 🟡 系统文件选取；保存走下载闸 | 🟡 同左 | 🟡 同左 | 🟡 浏览器文件选取/下载 | 无 StarDock API；保存未声明 `downloads` 时拦截。v2 预留 `pickFile()`/`saveFile()` |
| 相册（图片/视频选取） | `input accept="image/*"` | 无（系统选取器代偿） | 🟡 系统照片选取器 | 🟡 系统选取器 | 🟡 文件对话框 | 🟡 浏览器选取 | 选取器即授权边界，页面拿不到相册库枚举。v2 预留 `pickMedia()` |
| 相机 | Web 标准 `getUserMedia` | `camera` | 🟡 已声明才放行；本地包个别引擎策略需真机验证 | 🟡 已声明 + 系统授权 | 🟡 已声明 + 系统授权 | 🟡 浏览器授权 | 未声明默认拒绝。v2 不另造 API，继续以 Web 标准为入口、宿主做闸 |
| 麦克风 | Web 标准 `getUserMedia` | `microphone` | 🟡 同相机 | 🟡 同相机 | 🟡 同相机 | 🟡 浏览器授权 | 同相机 |
| 定位 | Web 标准 `geolocation` | `location` | 🟡 已声明 + 系统授权 | 🟡 已声明 + 系统授权（首次授权后可能需重试） | 🟡 已声明 + 系统授权 | 🟡 浏览器授权 | 未声明默认拒绝。精度/持续定位语义随 Web 标准 |
| 传感器（陀螺/加速度/方向） | Web 标准 `DeviceMotion/Orientation` | **无对应枚举（差距）** | 🟡 引擎提供即可用，未纳入 manifest 闸 | 🟡 同左 | 🟡 多数无硬件，事件不触发 | 🟡 浏览器授权/提供 | 现状：不经权限声明即可读（见 permission-audit.md 差距 P-6）。v2 预留 `sensors` 权限 + `onMotion(cb)` 统一订阅 |
| 震动/触觉 | `StarDock.haptics/vibrate` | 无（限频） | ✅ 原生触觉 + 振动脉冲模拟 | ✅ 原生振动（`VIBRATE` 系统权限） | ❌ 无硬件，no-op 返回 `false` | ❌ 无注入（`navigator.vibrate` 视浏览器） | 不支持返回 `false`，无副作用 |
| 通知 | Web 标准 `Notification` | `notifications` | ❌ 无原生能力，API 为拒绝桩 | ❌ 同左 | ✅ 已声明才放行 | 🟡 浏览器通知（需站点授权） | 移动端恒 `denied`。v2 预留 `notify({title,body})` 走原生本地通知 |
| 快捷指令 | 宿主功能（主屏快捷方式） | 无 | 🟡 配置主屏快捷方式（宿主侧） | 🟡 同左 | — | 🟡 浏览器「添加到主屏幕」 | 页面无 API，不可编程创建。v2 预留 `addShortcut()` 须用户确认 |
| 小组件 | — | — | ❌ | ❌ | ❌ | ❌ | 未实现。WidgetKit/AppWidget 需原生扩展，属长期项，v2 不承诺 |
| 分享 | `StarDock.share` + `navigator.share` 垫片 | 无（系统面板确认） | ✅ 系统分享面板 | ✅ 系统分享面板 | 🟡 降级：复制文案到剪贴板并提示 | 🟡 `navigator.share` 视浏览器 | 用户取消/失败返回 `false`；URL 仅 http/https |
| 蓝牙 | —（Web Bluetooth 在 WKWebView/Android WebView 不可用） | 无对应枚举 | ❌ | ❌ | ❌（Electron 未启用） | 🟡 Chrome 系浏览器可用 | 未实现。v2 候选：原生桥 + `bluetooth` 权限 + 设备选取器代偿 |
| NFC | —（Web NFC 仅 Chrome/Android，非 WebView） | 无对应枚举 | ❌ | ❌ | — | ❌（PWA 场景基本不可用） | 未实现。v2 候选：Android 原生桥优先，iOS 受 CoreNFC 签名/能力限制 |
| 局域网发现/联机 | `window.StarDockLAN`（独立 API） | `lan` | ✅ 发现与配对在宿主层，页面只见 peers | ✅ 同左 | ✅ 同左 | ❌ 浏览器无局域网发现 | 未声明 `lan` 默认拒绝；页面不接触 socket/IP/配对码。见 lan-protocol.md §6 |
| 本地数据库 | Web 标准 IndexedDB / localStorage | `storage` | 🟡 按配置隔离；拒绝时无法完全禁用网页存储 | 🟡 按配置隔离；拒绝可关 DOM 存储/cookie | 🟡 按配置隔离；拒绝无法完全禁用 | 🟡 浏览器站点存储 | 基线能力（未声明内容亦有）。配额/持久化语义随引擎 |
| 加密存储 | — | 无对应枚举 | ❌ | ❌ | ❌ | ❌ | 未实现（包加密是分发加密，非运行时 KV）。v2 预留 `secureStore.get/set/remove`：Keychain/Keystore/DPAPI 背书，键按配置隔离 |
| 后台同步 | —（Service Worker 在壳内受限） | 无对应枚举 | ❌ | ❌ | ❌ | 🟡 浏览器 SW/Background Sync 视支持 | 未实现；仅 LAN 断线补发（replay）属联机层语义。v2 预留 `backgroundSync.register(tag)`，须声明 + 用户可见 |
| 屏幕常亮 | `StarDock.keepAwake` + `navigator.wakeLock` 垫片（Android） | 无 | ✅ 原生常亮 | ✅ 原生常亮 | ✅ `powerSaveBlocker` | 🟡 `navigator.wakeLock` 视浏览器 | 页面退出/挂起自动释放 |
| 打开外链 | `StarDock.openExternal` | 无（协议闸） | ✅ 系统浏览器（确认后） | ✅ 系统浏览器 | ✅ `shell.openExternal` | 🟡 普通导航/`window.open` | 仅 http/https，其余 `false` |
| 设备信息 | `StarDock.device()` | 无 | ✅ | ✅ | ✅ | ❌ 无注入（自读 `navigator`） | 同步快照，不含唯一标识符 |

### 降级语义总则

1. **如实**：不支持就 `false`/`denied`/不触发事件，绝不伪造成功
   （桌面 `share` 复制到剪贴板是明示降级，宿主会提示用户）。
2. **可探测**：StarDock API 走 `capabilities()`；Web 标准入口走其自身
   探测（`'geolocation' in navigator`、权限状态查询等），宿主闸拒绝时
   表现为标准错误/拒绝态，页面按 Web 语义处理即可。
3. **无副作用**：降级调用不弹系统框、不改状态、不留常亮/订阅残留。
4. **PWA 即普通网页**：无 `window.StarDock` 时页面应静默降级为纯 Web
   体验；同一份内容在三端与 PWA 共用一份代码，靠探测分支。

## 已知漂移（现状与规范的差距，如实记录）

| # | 漂移 | 现状 | 规范 | 处置 |
|---|---|---|---|---|
| D-1 | Android `version` 语义 | 应用版本字符串（如 `'1.12.2'`） | API 版本数字 `1`，应用版本走 `appVersion` | 已补 `appVersion`（与现 `version` 同值）；`version` 改义会破坏已依赖页面，待 v2 一并迁移，页面勿用 `version` 做功能判断 |
| D-2 | Android 缺 `capabilities()` | 无此方法（iOS/桌面有） | 三端同形 | **已修复**：注入层补齐 v1 清单（全 `true`），有 JS 测试覆盖 |
| D-3 | Android 异步形态 | `keepAwake`/`openExternal` 同步返回 boolean；`share` 恒 `Promise<true>`（发出即成功，不等用户） | `Promise<boolean>`，取消/失败为 `false` | `await` 兼容两种形态；改 Promise 会让真值判断型旧页面误判，故暂保留并记录，v2 统一 |
| D-4 | 桌面缺 `appVersion` | 无 | 三端提供 | 待补（低风险增量，桌面线处理） |
| D-5 | iOS `vibrate` 文档口径 | 旧文档写「❌ 返回 false」，实际已原生脉冲模拟实现且 `capabilities().vibrate === true` | 以实现为准 | **本文已修正** |
| D-6 | `device()` 字段集 | iOS 超集（model/os/safeArea/dark…），桌面最小集，Android 原生为准 | 公共子集为契约，超集允许 | 规范已明示，页面只依赖公共子集 |

## 示例

```html
<button id="win">过关</button>
<script>
document.getElementById('win').onclick = async () => {
  const sd = window.StarDock;
  if (!sd || !sd.available) return;      // 普通浏览器/PWA：静默降级
  const caps = sd.capabilities();        // 协商：先探测再调用
  if (caps.haptics) sd.haptics('success'); // 桌面为 false，自动跳过
  if (caps.keepAwake) await sd.keepAwake(true);
  if (caps.share) await sd.share({ title: '我过关了', url: location.href });
};
</script>
```

---

## English summary

StarDock injects `window.StarDock` into imported HTML on iOS, Android
and desktop with one shared shape; the PWA lite build injects nothing
(pure web standards, page must null-check). Negotiation rule: probe
`StarDock.capabilities()` before calling — missing key equals `false`;
never branch on `version` for features. API v1 (implemented) is
`haptics`/`vibrate` (sync boolean), `keepAwake`/`share`/`openExternal`
(`Promise<boolean>`, 3s host timeout = `false`), `device()` and
`capabilities()`; unsupported or undeclared-permission capabilities
return `false`, never throw, never fake success. `share`/`openExternal`
accept http/https only, checked in both the injected layer and the
host. The full capability matrix above covers files, photo library,
camera, microphone, location, sensors, vibration, notifications,
shortcuts, widgets, sharing, Bluetooth, NFC, LAN discovery
(`window.StarDockLAN`, separate API), local database, encrypted
storage and background sync across iOS/Android/desktop/PWA, marking
each implemented / partial (web-standard entry with host gating) /
not implemented (v2 reserved names and semantics) / N/A. Known drift
is recorded honestly: Android `version` is the app-version string
(`appVersion` now also provided), Android `keepAwake`/`openExternal`
are synchronous booleans and `share` resolves `true` on dispatch,
desktop lacks `appVersion`, and iOS `vibrate` is in fact implemented
via native pulses (older docs said otherwise). Permission gating and
audit design live in permission-audit.md.
