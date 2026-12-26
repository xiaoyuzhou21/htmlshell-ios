# StarDock API v2（原生能力统一接口）

> 规范性标准（表面/能力协商/权限分级/错误模型/四端一致性）见
> [stardock-api-standard.md](stardock-api-standard.md)；本文是逐方法
> 用法与四端能力矩阵。真机自测：[examples/api-conformance](../examples/api-conformance)。

内容页面通过 `window.StarDock` 调用宿主能力：文件、相册、相机、
麦克风、定位、传感器、震动、通知、快捷指令、小组件、分享、蓝牙、
NFC、局域网发现、本地数据库、加密存储、后台同步。四端（iOS /
Android / 桌面 / PWA）同一套 JS 实现（仓库 `api/stardock-api.js`，
同步副本进各端），差异只在宿主适配器；**不支持或未授权一律如实
返回 `false` / `Promise<false>`，永不抛错、永不假装成功**。

权限模型见 [permission-audit.md](permission-audit.md) 与
[stardock-package.md](stardock-package.md)：能力调用先过细粒度
权限闸（声明 ∩ 用户开关、授权时效、域名白名单），未声明/已撤销
直接返回 `false`。

> English summary at the end.

## 基本约定

```js
const SD = window.StarDock;
SD.available;            // true（注入成功）
SD.version;              // 2（API 版本，数字）
SD.appVersion;           // 宿主应用版本字符串，如 "3.15.0"
SD.platform;             // 'ios' | 'android' | 'desktop' | 'pwa'
SD.capabilities();       // {haptics:true, widget:false, ...}
```

- **先探测再调用**：`capabilities()` 反映当前平台 + 当前有效权限
  集；权限被撤销后对应能力立即变 `false`。
- **永不抛错**：参数不合法、不支持、未授权、用户取消、超时都返回
  `false`（同步方法）或 resolve `false`（异步方法）。
- **数据形态**：文件/照片/录音以 `{name,size,type,dataUrl}` 返回；
  选取上限 10 MB，保存上限 50 MB（桥内 base64 回传）。
- **订阅型**（`watchLocation` / `onMotion` / `onOrientation`）
  返回取消订阅函数，失败返回 `false`。
- 旧 v1 方法（`haptics/vibrate/keepAwake/share/openExternal/device`）
  签名不变。注意两处迁移：Android 的 `version` 旧版是应用版本
  字符串，现为数字 `2`（应用版本看 `appVersion`）；Android
  `keepAwake/openExternal` 由同步 boolean 改为 Promise（`await`
  兼容，直接真值判断的旧代码需改）。

## 方法一览

| 方法 | 权限 | 说明 |
|---|---|---|
| `capabilities()` | — | 能力探测表 |
| `permissionState()` | — | Promise：`{declared,granted,effective,tiers,networkAllowlist}` |
| `requestPermission(perm)` | — | Promise<boolean>：预授权（触发时效确认弹窗） |
| `pickFile({accept,multiple})` | `files` | 系统文件选取，返回文件数组 |
| `saveFile({name,type,dataUrl})` | `files` | 系统保存对话框（与 `pickFile` 同属 `files`；`downloads` 管导航下载拦截） |
| `pickMedia({kind:'image'\|'video'})` | `photos` | 相册选取 |
| `takePhoto()` | `camera` | 拍照返回图片 |
| `recordAudio({maxSeconds})` | `microphone` | 定长录音 ≤60s，返回音频 |
| `getLocation()` / `watchLocation(cb)` | `location` | `{lat,lng,accuracy,timestamp}` |
| `onMotion(cb)` / `onOrientation(cb)` | `sensors` | 加速度/陀螺/方向事件 |
| `haptics(style)` / `vibrate(pattern)` | — | 同步触感/震动 |
| `keepAwake(on)` | — | 保持亮屏 |
| `notify({title,body})` | `notifications` | 系统通知 |
| `addShortcut({title,url,guide})` | — | 添加快捷方式（见下） |
| `updateWidget({title,text,url,pin})` | — | 小组件推送（见下） |
| `share({title,text,url})` | — | 系统分享面板 |
| `openExternal(url)` | — | 外部浏览器打开 http(s) |
| `clipboard.readText()` / `writeText(t)` | `clipboard` | 剪贴板读写 |
| `requestBluetooth()` | `bluetooth` | 扫描附近蓝牙设备，返回首个有名设备 |
| `readNFC()` / `writeNFC(text)` | `nfc` | NFC 标签读写（文本记录） |
| `discoverLAN()` | `lan` | 局域网发现，返回对等设备列表 |
| `db.put/get/delete/list/clear` | `storage` | 本地数据库（IndexedDB，配置隔离） |
| `secureStore.get/set/remove` | `secureStore` | 加密存储（见下） |
| `backgroundSync.register(tag, opts)` | `backgroundSync` | 系统级后台同步注册（见下） |
| `backgroundSync.unregister(tag)` / `list()` | `backgroundSync` | 注销 / 列出注册 |
| `backgroundSync.onSync(cb)` | `backgroundSync` | 订阅唤醒事件（先拉排队、后收实时） |
| `device()` | — | 平台/型号/屏幕/安全区/语言/深色模式 |

`secureStore` 后端如实标注：`secureStore.backing` 为
`'keychain'`（iOS）/ `'keystore'`（Android）/ `'os-safe-storage'`
（桌面，系统钥匙串不可用时拒绝写入、不明文落盘）/ `'webcrypto'`
（PWA，AES-GCM + 不可导出密钥）。按配置命名空间隔离。

### 小组件 `updateWidget({title, text, url, pin})`

- **Android**：真 AppWidget。推送存宿主并刷新所有已放置小组件；
  点按打开 `url`（http(s)）或直达推送配置。还没放置时数据先存，
  用户添加后即显示。`pin:true` 另请求系统钉到主屏幕（系统弹窗，
  用户决定；启动器不支持时返回 `false`）。一个小组件面显示
  最近一次推送，不区分配置实例。
- **桌面**：置顶小窗（320×150，可拖动、记住位置），「打开」
  直达推送配置或 `url`，可关闭；关主窗口后小窗与托盘常驻。
- **PWA**：manifest `widgets` + Service Worker
  `widgets.updateByTag`，仅 Edge / Windows 小组件板支持；
  其他浏览器 `capabilities().widget === false`，调用返回 `false`。
- **iOS**：WidgetKit 扩展源码在 `ios/Widget/`，需 macOS/Xcode
  Swift 工具链构建（`ios/build.sh` 在 macOS 自动嵌入，Linux
  链跳过）且签名带 App Group entitlement，宿主才报告
  `widget:true` 并把推送写进共享容器；时间线 15 分钟策略
  刷新（宿主为 ObjC，调不了 Swift-only 的 WidgetCenter）。
  Linux 构建的未签名 IPA 如实 `widget:false`。

### 快捷方式 `addShortcut({title, url, guide})`

- **Android**：请求固定主屏幕图标直达当前配置（系统确认）。
- **桌面**：在桌面生成 .lnk / .webloc / .desktop。
- **iOS**：系统不给 App 静默放主屏幕图标的 API。宿主做满
  能做的：动态长按菜单（quick action）、`NSUserActivity`
  捐赠（Siri/快捷指令建议，用户可添加）、以及现有
  「快捷指令」引导（复制直达链接 → 打开 URL → 添加到
  主屏幕；`guide:false` 可跳过引导，30 秒内不重复弹）。
  返回 `true` = 已注册 + 引导已展示，不表示图标已生成。
  App Intents 动作源码在 `ios/AppIntents/`（Swift-only，
  需加入 Xcode 主 App target；当前 ObjC 构建不含）。
- **PWA**：manifest `shortcuts`（长按图标直达打开/导入）；
  `addShortcut` 触发浏览器安装提示，无提示时展示手动
  添加引导（返回 `true` = 引导已展示）。

### NFC `readNFC()` / `writeNFC({records})`

- **Android**：reader mode 读写 NDEF 文本/URI 记录。
- **iOS**：CoreNFC `NFCNDEFReaderSession` 真实现，但需要
  签名 profile 带
  `com.apple.developer.nfc.readersession.formats = [NDEF]`
  entitlement（模板 `ios/StarDock.entitlements`；免费个人
  团队 profile 一般带不了）。宿主读内嵌 profile 判断，
  无 entitlement 时 `capabilities().nfc === false`。
- **桌面/PWA**：Web NFC（`NDEFReader`），引擎支持才为真。

### 后台同步 `backgroundSync`

```js
await SD.backgroundSync.register('daily', {
  minIntervalMinutes: 720,        // 15–1440，默认 60
  requiresNetwork: true,          // 默认 true
  requiresCharging: false,
  url: 'https://api.example.com/sync', // 可选 https 端点
  runAtLogin: false               // 仅桌面
});
const off = SD.backgroundSync.onSync(({tag, firedAt, source, status}) => {});
await SD.backgroundSync.list();
await SD.backgroundSync.unregister('daily');
```

系统唤醒的是**宿主**，页面 JS 不在后台运行：宿主可选地
GET `url`（须过 `network` 权限与域名白名单，触发时复核，
撤销后停发），并把 `{tag, firedAt, source, status}` 排队；
页面 `onSync` 订阅时先拉排队事件、之后收实时事件
（`stardock-sync` 窗口事件同形）。周期是下限不是承诺，
系统可能晚很多。

- **iOS**：`BGTaskScheduler` 真排期（`BGAppRefreshTask`，
  充电/联网约束时 `BGProcessingTask`），标识符声明在
  Info.plist，无需 entitlement。
- **Android**：平台 `JobScheduler` 周期任务（持久化、
  重启后系统重排、进程被杀也能唤醒）。构建链无 AndroidX/
  Gradle，链接不了 WorkManager 库；JobScheduler 是
  WorkManager 在现代 Android 上委托的同一系统服务。
- **桌面**：主进程常驻调度（30 秒检查 + 系统唤醒补查），
  关主窗口后托盘常驻继续跑；`runAtLogin:true` 时另设
  登录隐藏启动（macOS/Windows；Linux 如实不设，
  `list()` 的 `runAtLoginEffective` 可查）。从托盘退出后
  不再触发，下次启动逾期补跑一次。桌面忽略
  `requiresCharging`（无可靠电源状态 API）。
- **PWA**：Service Worker one-off sync，授权时 periodic
  sync；内容页经外壳宿主通道注册。one-off sync 浏览器
  不给注销 API，`unregister` 如实返回 `false`（已删
  注册记录，触发时不再请求 `url`）。

## 四端能力矩阵（如实）

✅ 原生实现 · 🟡 Web 标准/部分实现 · ❌ 不支持（恒 false）

| 能力 | iOS | Android | 桌面 | PWA |
|---|---|---|---|---|
| 文件选取/保存 | ✅ | ✅ | ✅ | 🟡 Web 选取器/下载 |
| 相册选取 | ✅ PHPicker | ✅ | ✅ 对话框 | 🟡 Web 选取器 |
| 相机拍照 | ✅ | ✅ | 🟡 getUserMedia | 🟡 getUserMedia |
| 麦克风录音 | 🟡 MediaRecorder | 🟡 MediaRecorder | 🟡 MediaRecorder | 🟡 MediaRecorder |
| 定位 | ✅ CoreLocation | ✅ | 🟡 浏览器定位 | 🟡 浏览器定位 |
| 传感器 | 🟡 Web 事件 | 🟡 Web 事件 | 🟡 Web 事件 | 🟡 Web 事件 |
| 震动/触感 | ✅ | ✅ | ❌ | 🟡 navigator.vibrate |
| 通知 | ✅ | ✅ | ✅ | 🟡 Notification |
| 快捷方式 | 🟡 长按菜单+活动捐赠+引导（无静默放图标 API） | ✅ 固定图标 | ✅ .lnk/.webloc/.desktop | 🟡 manifest shortcuts+安装提示/引导 |
| 小组件 | 🟡 WidgetKit 扩展（需 Xcode 构建+App Group，Linux 包为 ❌） | ✅ AppWidget | ✅ 置顶小窗 | 🟡 manifest widgets（仅 Edge/Windows） |
| 分享 | ✅ | ✅ | 🟡 剪贴板降级 | 🟡 Web Share |
| 蓝牙扫描 | ✅ CoreBluetooth | ✅ BLE 扫描 | 🟡 Web Bluetooth | 🟡 Web Bluetooth |
| NFC | 🟡 CoreNFC（需签名带 NFC entitlement，否则 ❌） | ✅ 读/写文本 | 🟡 Web NFC | 🟡 Web NFC |
| 局域网发现 | ✅ | ✅ | ✅ | ❌ |
| 本地数据库 | 🟡 IndexedDB | 🟡 IndexedDB | 🟡 IndexedDB | 🟡 IndexedDB |
| 加密存储 | ✅ Keychain | ✅ Keystore | ✅ safeStorage | 🟡 WebCrypto |
| 后台同步 | ✅ BGTaskScheduler | ✅ JobScheduler 周期任务 | 🟡 主进程常驻+托盘（退出即停） | ✅ SW sync/periodic |

Web 标准入口（`getUserMedia`、浏览器定位等）仍受宿主权限闸的
有效权限集约束；「仅一次/本次运行」的时效确认弹窗只在 StarDock
API 授权路径出现，直用 Web 标准不弹时效确认，可用
`requestPermission()` 预授权。传感器同理：`onMotion` 走授权，
页面直读 `DeviceMotionEvent` 在移动 WebView 无原生闸可拦（已知
残余，见 permission-audit.md）。

## English summary

StarDock API v2 is one shared JS layer (`api/stardock-api.js`)
injected on iOS, Android, desktop and the PWA, with per-host
adapters. Every call is permission-gated and never throws:
unsupported, undeclared, revoked or cancelled all resolve `false`.
Probe with `capabilities()` first. Widgets: Android AppWidget,
desktop always-on-top mini window, PWA manifest widgets
(Edge/Windows only), and an iOS WidgetKit extension that needs
an Xcode build plus an App Group entitlement (the Linux-built
IPA honestly reports `widget:false`). iOS shortcuts combine a
dynamic quick action, NSUserActivity donation and a Shortcuts
guide (no silent home-screen icon API exists); iOS NFC is real
CoreNFC gated on the signing profile's NFC entitlement.
Background sync is system-scheduled on iOS (BGTaskScheduler)
and Android (JobScheduler, the platform service WorkManager
delegates to), resident-main-process + tray on desktop, and
Service Worker sync/periodic sync in the PWA. The host wakes,
not page JS: an optional https `url` is fetched host-side and
fired events queue for `backgroundSync.onSync()`.
