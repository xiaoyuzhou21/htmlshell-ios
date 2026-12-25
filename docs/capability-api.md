# StarDock API v2（原生能力统一接口）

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
| `saveFile({name,type,dataUrl})` | `downloads` | 系统保存对话框 |
| `pickMedia({kind:'image'\|'video'})` | `photos` | 相册选取 |
| `takePhoto()` | `camera` | 拍照返回图片 |
| `recordAudio({maxSeconds})` | `microphone` | 定长录音 ≤60s，返回音频 |
| `getLocation()` / `watchLocation(cb)` | `location` | `{lat,lng,accuracy,timestamp}` |
| `onMotion(cb)` / `onOrientation(cb)` | `sensors` | 加速度/陀螺/方向事件 |
| `haptics(style)` / `vibrate(pattern)` | — | 同步触感/震动 |
| `keepAwake(on)` | — | 保持亮屏 |
| `notify({title,body})` | `notifications` | 系统通知 |
| `addShortcut({name,url})` | — | 添加桌面/主屏幕快捷方式 |
| `updateWidget(data)` | — | 小组件（**四端均未实现，恒 false**） |
| `share({title,text,url})` | — | 系统分享面板 |
| `openExternal(url)` | — | 外部浏览器打开 http(s) |
| `clipboard.readText()` / `writeText(t)` | `clipboard` | 剪贴板读写 |
| `requestBluetooth()` | `bluetooth` | 扫描附近蓝牙设备，返回首个有名设备 |
| `readNFC()` / `writeNFC(text)` | `nfc` | NFC 标签读写（文本记录） |
| `discoverLAN()` | `lan` | 局域网发现，返回对等设备列表 |
| `db.put/get/delete/list/clear` | `storage` | 本地数据库（IndexedDB，配置隔离） |
| `secureStore.get/set/remove` | `secureStore` | 加密存储（见下） |
| `backgroundSync.register(tag)` | `backgroundSync` | 后台同步登记（见下） |
| `device()` | — | 平台/型号/屏幕/安全区/语言/深色模式 |

`secureStore` 后端如实标注：`secureStore.backing` 为
`'keychain'`（iOS）/ `'keystore'`（Android）/ `'os-safe-storage'`
（桌面，系统钥匙串不可用时拒绝写入、不明文落盘）/ `'webcrypto'`
（PWA，AES-GCM + 不可导出密钥）。按配置命名空间隔离。

`backgroundSync`：PWA 外壳走 Service Worker 真同步；三端原生
为**部分实现**——登记 tag，下次启动/联网时派发，不假装系统级
排期。沙箱 iframe 内的 PWA 内容页无法注册，返回 `false`。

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
| 快捷指令 | ❌ 无公开 API | ✅ | ✅ .lnk/.webloc/.desktop | ❌ |
| 小组件 | ❌ 无扩展 | ❌ 无扩展 | ❌ | ❌ |
| 分享 | ✅ | ✅ | 🟡 剪贴板降级 | 🟡 Web Share |
| 蓝牙扫描 | ✅ CoreBluetooth | ✅ BLE 扫描 | 🟡 Web Bluetooth | 🟡 Web Bluetooth |
| NFC | ❌ 无 entitlement | ✅ 读/写文本 | 🟡 Web NFC | 🟡 Web NFC |
| 局域网发现 | ✅ | ✅ | ✅ | ❌ |
| 本地数据库 | 🟡 IndexedDB | 🟡 IndexedDB | 🟡 IndexedDB | 🟡 IndexedDB |
| 加密存储 | ✅ Keychain | ✅ Keystore | ✅ safeStorage | 🟡 WebCrypto |
| 后台同步 | 🟡 登记派发 | 🟡 登记派发 | 🟡 登记派发 | ✅ SW（仅外壳） |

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
Probe with `capabilities()` first. Widgets are unimplemented on
all platforms; iOS shortcuts/NFC have no public API/entitlement;
native background sync is register-and-dispatch on next launch,
while the PWA shell uses real Service Worker sync.
