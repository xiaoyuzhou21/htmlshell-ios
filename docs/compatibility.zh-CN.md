# 星坞 StarDock HTML/CSS/JS 兼容性清单

> 依据仓库源码只读核查（iOS `ios/main.m`，WKWebView，最低 iOS 15；Android `android/app/src/main/java/com/mystar/htmlshell/`，系统 WebView / Chromium 内核，最低 Android 9 / API 28）。判定分四档：✅ 支持 / ⚠️ 部分支持 / ❌ 不支持 / 🔍 需真机验证。标 🔍 的是代码层面无法定论、取决于引擎版本或系统策略的项，不代表已实测。
>
> 本文档可直接放入仓库 `docs/`。英文版见 `compatibility.en.md`。

## 0. 先看这一条：双端托管模型不对称

这是绝大多数兼容差异的根源，写页面/排查问题前先确认自己在哪一端：

| | iOS | Android |
| --- | --- | --- |
| 本地站点 origin | `app://p-<profile>/`，`WKURLSchemeHandler` 自定义 scheme（`main.m` LocalSchemeHandler，约 L889 起；`setURLSchemeHandler:forURLScheme:@"app"` 约 L2533） | `https://app.htmlshell.local/`，`shouldInterceptRequest` 拦截虚拟 HTTPS origin（`LocalSite.java` L19–L25，`MainActivity.java` 约 L589） |
| 安全上下文（secure context） | ⚠️ 自定义 scheme 通常**不被 WebKit 视为安全上下文**（注入脚本注释亦如此假设，约 L2446）。`window.isSecureContext`、依赖安全上下文的 API（原生 Clipboard、Service Worker、Web Crypto subtle 的部分行为等）需按「可能为 false」设计，🔍 真机确认 | ✅ `https://` origin 即安全上下文，localStorage / fetch / ES module / getUserMedia 等按安全上下文放行 |
| 注入脚本 | ✅ 有：`injectedScript`（约 L2425 起），`WKUserScript` 在 documentEnd 注入主框架+子框架，提供 viewport 兜底、安全区 CSS 变量、`navigator.share`、`navigator.clipboard`（文本）、`window.print`、定位门控、blob/data 下载拦截、全屏/视频/主题上报。敏感动作原生侧只认主框架（约 L5588 起） | ❌ **无任何页面注入**（无 `addJavascriptInterface`，仅一处数据落盘探针 `evaluateJavascript`，约 L524）。iOS 的全部 polyfill 在 Android 上都不存在 |
| 每配置数据隔离 | iOS 17+ 每配置独立 `WKWebsiteDataStore`（约 L2553）；iOS 15–16 回退默认 store，靠每配置不同 host 的 origin 分区，隔离强度较弱 | 每配置独立 WebView 数据目录 `setDataDirectorySuffix`（`ShellApp.java`），切换配置重启进程 |
| 引擎版本 | 随系统 iOS 版本走，下限 iOS 15 的 WebKit —— **新语法/CSS 的实际下限是 iOS 15**，不是用户当前系统 | 系统 WebView 经应用商店独立更新，通常接近最新 Chromium，但个别设备/ROM 可能长期停留在旧版 |

## 1. 语言与运行时

| 特性 | iOS | Android | 依据与降级建议 |
| --- | --- | --- | --- |
| ES module（`<script type="module">`、相对 import） | ✅ | ✅ | 双端 `.js`/`.mjs` 均以 `text/javascript` 托管（iOS MIME 表约 L831；Android `LocalSite.mimeOf`）。注意 iOS 自定义 scheme 下模块的 CORS 模式请求由 scheme handler 的 `Access-Control-Allow-Origin: *` 放行（约 L1150） |
| import maps | ⚠️ iOS 16.4+ 才有，iOS 15–16.3 ❌ | ✅（新版 Chromium WebView；旧 WebView 🔍） | 降级：打包时把裸导入（bare specifier）预解析为相对路径，或提供 `nomodule`/打包版兜底 |
| 动态 `import()`、顶层 await | ⚠️ 顶层 await 需 iOS 15+（满足下限），旧设备即下限本身 | ✅ | — |
| Web Worker（经典） | ✅🔍 | ✅ | 本地 worker 脚本经各自托管通道加载；跨源 worker 仍受同源限制。iOS 自定义 scheme 下 worker 的 origin 行为建议真机验证 |
| Module Worker / SharedWorker | ⚠️ Module Worker 需较新 WebKit（iOS 15 下限不保证）；SharedWorker ❌（WebKit 未实现） | ⚠️ Module Worker ✅（新版 Chromium）；SharedWorker 在 Android WebView 中通常 ❌🔍 | 降级：经典 Worker + postMessage 自行分发 |
| WebAssembly | ✅ | ✅ | 双端 `.wasm` 均以 `application/wasm` 托管，可用 `instantiateStreaming` |
| WASM 线程 / SharedArrayBuffer / 跨源隔离 | ⚠️ 设置里有「跨源隔离（WASM 线程）」开关（默认关，`kCrossOriginIsolation` 约 L1714/L1735），开启后本地响应下发 COOP/COEP/CORP 头（约 L1155）；开启可能拦截外链资源。`crossOriginIsolated` 在自定义 scheme 下是否成立 🔍 | ❌ 本地响应无 COOP/COEP 头，无对应开关，`crossOriginIsolated` 为 false，SharedArrayBuffer 不可用 | 需要多线程 WASM 的页面：iOS 提示用户开开关并真机验证；Android 目前无解，降级单线程 |
| Web Crypto（`crypto.subtle`） | ⚠️🔍 安全上下文存疑（见 §0）；`getRandomValues` ✅ | ✅ 安全上下文成立 | iOS 上做特性检测，失败时降级到 JS 实现或提示 |
| `structuredClone`、可选链等现代语法 | ⚠️ 以 iOS 15 WebKit 为下限逐项检测 | ✅ 多数 | 建议构建目标定为 Safari 15 / Chrome 90 左右并带 polyfill |

## 2. 存储

| 特性 | iOS | Android | 依据与降级建议 |
| --- | --- | --- | --- |
| localStorage | ✅ 持久化，每配置独立（iOS 17+ 独立 dataStore；15–16 靠 origin 分区）。退出/切配置/后台时有落盘探针+表单快照（约 L2689 起） | ✅ `setDomStorageEnabled(true)`（约 L569），每配置独立数据目录，退出时 flush cookie+探针 | 配额与淘汰策略由引擎决定，🔍；大体积数据请用 IndexedDB 并做导出备份 |
| sessionStorage | ✅ | ✅ | 随页面会话；`window.open` 弹窗的继承行为双端不同（见 §6） |
| IndexedDB | ✅（清除站点数据文案明确包含 IndexedDB，约 L6511） | ✅ `setDatabaseEnabled(true)`（约 L570）+ DomStorage | 双端均无配额管理 UI；`navigator.storage.estimate/persist` 行为 🔍，不要假设持久化已授予 |
| Cookie | ✅ 持久化 store + 落盘时触碰 cookie store | ✅ `setAcceptCookie(true)` + 第三方 cookie 允许（约 L584–585） | iOS 无第三方 cookie 显式配置，跨站 iframe 的 cookie 行为按 WebKit 默认（偏严），🔍 |
| Cache API（`caches`） | ⚠️🔍 与 Service Worker/安全上下文绑定，本地站点大概率不可用 | ⚠️ 安全上下文成立，但无 SW 拦截通道（见 §4），单独用 Cache API 🔍 | 不要把离线缓存押在 Cache API 上；本地文件本身已在设备上 |
| OPFS（Origin Private File System） | ⚠️🔍 WebKit 已实现但自定义 scheme 下未知 | ⚠️🔍 Chromium WebView 支持度随版本 | 特性检测后降级 IndexedDB |

## 3. 网络

| 特性 | iOS | Android | 依据与降级建议 |
| --- | --- | --- | --- |
| `fetch` / XHR 读本地文件（相对路径） | ✅ scheme handler 托管，支持 Range、ETag/304、SPA 路由回退（默认开）、目录 301 | ✅ 拦截托管，支持 Range、SPA 回退（无扩展名路径回入口页） | Android 无 ETag/条件请求，`Cache-Control: no-cache` 全量下发；本地文件更新后靠 no-cache 生效 |
| `fetch` 本地文件带 POST/自定义头（伪 API） | ⚠️ handler 只处理 OPTIONS 预检（回 `Access-Control-Allow-*`，约 L956），其余方法忽略请求体、照常返回文件内容 | ⚠️ 拦截同样忽略方法与请求体，返回文件 | 本地没有真服务器：POST 到 `/api/x` 只会拿到同名文件或 404/SPA 回退页。需要 mock 时在页面内拦截，不要指望托管层 |
| 跨域请求远程接口（CORS） | ✅ 引擎标准行为，是否放行看对方服务器的 CORS 头；ATS 允许任意加载+局域网（`Info.plist` NSAllowsArbitraryLoads/NSAllowsLocalNetworking），http 外链默认允许（设置可关，`kAllowHTTP`） | ✅ 混合内容全放行 `MIXED_CONTENT_ALWAYS_ALLOW`（约 L575），`usesCleartextTraffic=true`，http 明文可用 | 两端都比普通浏览器宽松；但 CORS 本身不被绕过——对方不给 `Access-Control-Allow-Origin` 依然失败，需对方配合或走自己的代理 |
| 本地资源被跨源页面读取 | ✅ 本地响应带 `Access-Control-Allow-Origin: *` | ❌ 本地响应**无任何 CORS 头**（`LocalSite.fileResponse` 只给 Accept-Ranges/Cache-Control/Content-Length） | Android 上远程页面/跨源 iframe fetch 本地文件、跨源字体加载本地字体会被 CORS 拦。建议补头（见 §8） |
| WebSocket（远程 `wss://`） | ✅ 引擎标准 | ✅ 引擎标准 | `ws://` 明文：iOS ATS 宽松但引擎混合内容策略 🔍；Android cleartext 放行。从本地 origin 连远程 WS 不受 CORS 限制（WS 无 CORS），但对方可能校验 Origin 头（iOS 为 `app://p-…`，Android 为 `https://app.htmlshell.local`），服务端白名单需放行 |
| WebSocket 连本地 | ❌ 无本地 WS 服务器 | ❌ 同左 | 局域网开发服务器的 WS（如 Vite HMR）是远程地址，可连；纯本地包内无此能力 |
| Server-Sent Events / EventSource | ✅ 远程 | ✅ 远程 | 本地文件同 fetch 说明 |
| HTTP 基本认证 / 证书挑战 | ✅ 有认证挑战处理（约 L5011 起，含自签证书放行与账号密码弹窗） | ⚠️ 无 `onReceivedHttpAuthRequest`/`onReceivedSslError` 处理，默认行为（自签证书大概率直接失败）🔍 | Android 打开自签 HTTPS 站点/需 Basic Auth 的站点可能白屏，建议补处理（见 §8） |
| GBK 等非 UTF-8 页面 | ✅ charset 嗅探：BOM > meta 声明 > UTF-8 嗅探 > gb18030 回退（约 L855 起） | ❌ 文本类一律强制 UTF-8 编码声明（`LocalSite.fileResponse`），GBK 页面会乱码 | Android 导入前转 UTF-8；建议托管层补嗅探对齐 iOS |

## 4. PWA：manifest 与 Service Worker

| 特性 | iOS | Android | 依据与降级建议 |
| --- | --- | --- | --- |
| `<link rel="manifest">` 能否取到 | ✅ `.webmanifest` 以 `application/manifest+json` 托管（约 L850） | ⚠️ `mimeOf` 无 webmanifest，落 `application/octet-stream`；manifest 解析是否容忍 🔍 | 建议 Android 补 MIME（见 §8） |
| manifest 的实际作用 | ⚠️ 仅 `theme-color` 被注入脚本读取用于状态栏/背景（约 L2473）；`display`、图标、shortcuts、share_target、安装提示均不生效——星坞本身就是容器，无「安装」概念 | ⚠️ manifest 基本被忽略（无注入读取 theme-color） | 不要依赖 manifest 做全屏/方向/主题；全屏与方向见 §6，主题色 iOS 可用、Android 无效 |
| Service Worker（本地站点） | ❌ 自定义 scheme 不满足 SW 注册条件（需 http/https 安全上下文），且无任何 SW 通道代码；仅在清数据时包含 `WKWebsiteDataTypeServiceWorkerRegistrations` 类型（约 L2202） | ❌ 未设置 `ServiceWorkerController.setServiceWorkerClient`，SW 脚本请求不经 `shouldInterceptRequest`，会去真实网络解析 `app.htmlshell.local` 而失败 | 本地包不要注册 SW，或注册前特性检测+catch，失败静默。离线能力由「文件已在本地」天然提供 |
| Service Worker（远程 https 站点） | ⚠️🔍 WKWebView 对远程站 SW 的支持随 iOS 版本变化，代码无特殊处理 | ⚠️🔍 Android WebView 支持 SW，但拦截通道未接，远程站 SW 行为未验证 | 远程 PWA 在星坞里打开时按「可能无 SW」降级 |
| Web Push / 通知订阅 | ❌ 无推送通道、无通知权限声明 | ❌ 无 `POST_NOTIFICATIONS` 权限、无推送通道 | 见 §6 通知行 |

## 5. 图形与媒体

| 特性 | iOS | Android | 依据与降级建议 |
| --- | --- | --- | --- |
| Canvas 2D | ✅ | ✅ | — |
| WebGL 1 / 2 | ✅（iOS 15 起 WebGL2 可用） | ✅ Chromium WebView | 性能与显存上限随设备；`powerPreference` 等提示的实际效果 🔍 |
| WebGPU | ❌（WKWebView 当前普遍不可用）🔍随系统版本 | ⚠️🔍 Chromium WebView 中通常未默认开启 | 特性检测，降级 WebGL2 |
| 视频格式 | ✅ MP4/H.264、MOV、HEVC（设备支持时）、HLS（`.m3u8` 原生，MIME 已托管）；⚠️ WebM/VP9 支持有限且随 iOS 版本，AV1 需新设备；❌ MKV 容器基本不可播（MIME 有托管但引擎不解） | ✅ MP4/H.264、WebM/VP8/VP9；⚠️ HEVC/AV1 随设备解码器；❌ HLS 无原生支持（需 hls.js + MSE）；MKV ❌ | 双端通吃选 MP4/H.264 + AAC；流媒体双端通吃需「iOS 原生 HLS / Android hls.js」双路，或直接 MP4 文件 + Range（双端托管均支持 Range 拖动） |
| 音频格式 | ✅ MP3、AAC/M4A、WAV、FLAC；❌ Ogg/Opus（MIME 有托管但引擎不解） | ✅ MP3、AAC/M4A、WAV、Ogg/Opus、FLAC | 双端通吃选 MP3 或 M4A |
| 自动播放（video/audio） | ✅ `mediaTypesRequiringUserActionForPlayback = None` + 内联播放 + 画中画允许（约 L2534–2538）；`Info.plist` 声明后台音频模式，视频播放时激活音频会话 | ✅ `setMediaPlaybackRequiresUserGesture(false)`（约 L573）；⚠️ 无前台服务，切后台大概率暂停 🔍 | 双端均可无手势自动播放（含带声音）。仍建议处理 `play()` 的 Promise 拒绝做兜底 |
| Web Audio（AudioContext） | ⚠️ 引擎策略：上下文通常以 suspended 起步，需用户手势 `resume()`；静音开关影响 🔍 | ⚠️ 同样需手势 resume（媒体自动播放放行不等于 AudioContext 放行） | 首次点击/触摸时 resume，不要假设 load 即出声 |
| MSE（MediaSource Extensions） | ⚠️🔍 iPhone 上 WKWebView 的 MSE/ManagedMediaSource 随 iOS 版本（17+ 改善），旧版可能无 | ✅ Chromium WebView 支持 | iOS 侧流媒体优先原生 HLS；用 MSE 的播放器在 iOS 做特性检测降级 |
| 字体 `@font-face` 本地 | ✅ woff/woff2/ttf/otf MIME 齐全（约 L845） | ✅ 同左 | 本地字体同源加载，无 CORS 问题 |
| 字体 `@font-face` 远程 | ✅ 看对方 CORS 头 | ✅ 同左 | 远程字体必须对方给 CORS；无网时降级系统字体，写好 `font-family` 回退链 |
| 图片格式 | ✅ PNG/JPG/GIF/WebP/SVG/ICO/BMP/HEIC/HEIF/AVIF（MIME 齐全，解码随系统） | ⚠️ PNG/JPG/GIF/WebP/SVG/ICO/AVIF 有 MIME；BMP/HEIC/HEIF/TIFF 无 MIME 落 octet-stream，`<img>` 靠嗅探可能仍显示 🔍，HEIC 解码随设备 | 双端通吃 PNG/JPG/WebP；HEIC 只在 iOS 可靠 |

## 6. 设备与系统 API

| 特性 | iOS | Android | 依据与降级建议 |
| --- | --- | --- | --- |
| 剪贴板写入 `navigator.clipboard.writeText` | ✅ polyfill（原生缺失时注入，约 L2447）：经桥写系统剪贴板；⚠️ 仅文本、无 `ClipboardItem` 图片；仅主框架；Promise 立即 resolve（不等原生确认，写失败无感知） | ⚠️🔍 无 polyfill；安全上下文下 Chromium WebView 的原生 writeText 可能可用（需手势），未验证 | 双端都保留 `document.execCommand('copy')` 兜底；Android 建议补桥（见 §8） |
| 剪贴板读取 `readText` | ✅ polyfill：原生先弹确认框（约 L5630），用户同意才回填；15 秒超时拒绝；仅主框架 | ❌🔍 无 polyfill，原生读取通常需权限提示通道（未实现），大概率拒绝 | 读取功能在 Android 按不可用设计，改手动粘贴输入框 |
| 文件上传 `<input type="file">` | ✅ WKWebView 默认文件选择器（代码未覆写 open panel）；`accept`、多选按系统选择器行为；`capture` 调相机 🔍；`Info.plist` 有相册权限声明 | ⚠️ 有 `onShowFileChooser`（约 L689）但**忽略 `accept` 类型与 `capture`**：一律 `*/*` 全文件选择，多选支持（`MODE_OPEN_MULTIPLE`），无相机直达 | Android 上传体验降级：选错类型靠页面校验；扫码/拍照上传在 Android 需用户先拍照再选文件。建议补 accept/capture（见 §8） |
| 文件下载（http/https 链接、`download` 属性、附件响应） | ✅ `WKDownload` 全链路（约 L4870/L4936/L5433）：存 Documents/Downloads 并弹分享面板；不可显示的 MIME 与 `Content-Disposition: attachment` 自动转下载 | ⚠️ `DownloadListener`（约 L766）仅 http/https 交系统 DownloadManager 到公共 Downloads；**不转发 Cookie/请求头**，需登录态的下载会失败；本地站点文件（虚拟 https）会被当真实网络下载而失败 🔍 | Android 需登录下载、本地文件下载按不可用设计 |
| blob:/data: 下载（导出图片、生成文件） | ✅ 注入拦截 `a[download]` 的 blob/data 链接（约 L2496），≤50MB 经桥保存并弹分享；⚠️ 仅主框架、仅点击链接路径（JS 主动 `location.href = blob:` 不拦截） | ❌ `startDownload` 对非 http/https 直接提示不支持（约 L804）——**导出类功能在 Android 全灭** | 这是双端差异最大的一项之一，见 §8 优先补 |
| 地理定位 `navigator.geolocation` | ✅ 注入门控先走原生 `CLLocationManager` 授权（约 L2481/L5357），再放行引擎定位；⚠️ `watchPosition` 恒返回 0，`clearWatch` 失效；子框架调用会等 12 秒超时后才放行；`Info.plist` 有定位声明 | ⚠️ 有提示框+运行时权限（约 L711），但**回调在运行时权限授予前就已 `invoke(origin, true)`**，且权限结果与相机/麦克风共用请求码、定位结果无人接收——首次使用大概率失败、授权后重试才行；不保留授权（retain=false），每次都问 | 双端都做定位失败降级（手动选点）；Android 提示用户「首次失败请重试」 |
| 相机/麦克风 `getUserMedia` | ⚠️ 有媒体捕获权限 delegate+按 origin 记住选择（约 L5325），`Info.plist` 有相机/麦克风声明；但本地站点在自定义 scheme 下引擎是否放行 getUserMedia 🔍（远程 https 站点 ✅） | ✅ `onPermissionRequest` 映射运行时权限（约 L728），Manifest 有 CAMERA/RECORD_AUDIO，本地 https origin 为安全上下文 | iOS 本地包用摄像头（扫码类）必须先真机验证；不行则降级为拍照上传 |
| 动作/方向传感器（DeviceOrientation/Motion） | ✅ 有权限 delegate（约 L5344）+ `NSMotionUsageDescription`；页面仍需按 iOS 惯例调用 `requestPermission()` | ⚠️🔍 无特殊处理，Chromium WebView 默认行为，传感器权限随版本 | 做特性检测与权限按钮 |
| 通知 `Notification` | ❌ WKWebView 不提供，代码无通知桥、无权限声明 | ❌ WebView 不提供，Manifest 无 `POST_NOTIFICATIONS`，无桥 | 双端均不可用；降级为页面内提醒。补桥需原生通知+权限（见 §8） |
| 振动 `navigator.vibrate` | ❌ WebKit 未实现，无桥 | ❌ Manifest 无 `VIBRATE` 权限，调用无效果 | 双端不可用；游戏/反馈类页面不要依赖 |
| 屏幕方向 `screen.orientation.lock` | ❌🔍 WKWebView 通常不支持；星坞设置里有原生方向锁（自由/竖屏/横屏，约 L1707/L1778）供用户手动设 | ⚠️🔍 无 `setRequestedOrientation` 处理，Activity 声明 `configChanges` 自行处理旋转；页面 lock 在全屏下是否生效未验证 | 横屏游戏提示用户用系统/星坞方向设置，不要假设 lock 成功（记得 catch Promise 拒绝） |
| 全屏 `requestFullscreen`（元素全屏） | ⚠️ 私有偏好 `elementFullscreenEnabled` 已开启（约 L2545），注入上报 fullscreenchange 并隐藏悬窗；视频全屏另有原生检测 | ⚠️ `onShowCustomView/onHideCustomView` 已实现（约 L746），主要服务视频全屏；元素全屏走同一通道 🔍；未做沉浸式系统栏隐藏，全屏时状态栏/导航栏可能仍在 | 双端全屏都做失败兜底（纯 CSS 铺满）；Android 全屏沉浸感弱于 iOS |
| `navigator.share` | ✅ polyfill（原生缺失时，约 L2440）弹系统分享；⚠️ 仅 title/text/url，不支持分享文件（`files` 被忽略）；仅主框架；Promise 立即 resolve，用户取消无感知 | ❌🔍 无 polyfill，原生 Web Share 在 WebView 中通常不可用 | Android 分享按钮做「复制链接」降级 |
| `window.print` | ✅ 注入桥接系统打印（约 L2459/L5621） | ❌ 无处理，调用大概率无反应 🔍 | Android 打印类功能降级为生成 PDF/图片下载（但下载亦受限，见上） |
| `window.open` / `target="_blank"` | ✅ 模态弹窗保留 opener（约 L5095），可关闭回主页面 | ⚠️ `setSupportMultipleWindows(false)`（约 L582）且无 `onCreateWindow`：新窗口大概率在当前视图打开或被吞 🔍，`window.opener` 通信不可靠 | 支付/登录弹窗流在 Android 按同页跳转设计 |
| alert/confirm/prompt | ✅ 原生弹窗（约 L5170 起） | ✅ 原生弹窗（约 L650 起） | — |
| 外部 App 链接（tel:/sms:/自定义 scheme） | ✅ 拦截并弹确认，显示完整目标（约 L4895） | ✅ `promptExternal` 弹确认后 Intent 打开（约 L813） | — |
| Wake Lock（屏幕常亮） | ⚠️🔍 引擎支持随 iOS 版本；星坞设置有原生「保持常亮」类开关可替代（`kKeepAwake`） | ❌🔍 无处理，WebView 中通常不可用 | 长阅读/展示页提示用户开星坞常亮设置 |
| 蓝牙/USB/串口/NFC、WebAuthn、支付（Payment Request） | ❌ WKWebView 不提供（WebAuthn 仅特定条件 🔍）；蓝牙/NFC 可走 StarDock API（NFC 需签名带 entitlement） | ❌ WebView 不提供；蓝牙/NFC 可走 StarDock API | 硬件与支付类页面走 `window.StarDock`（见 capability-api.md），Web 标准入口不可用 |

## 7. CSS

| 特性 | iOS | Android | 说明 |
| --- | --- | --- | --- |
| `backdrop-filter` | ⚠️ 需 `-webkit-backdrop-filter` 前缀（新版 WebKit 逐步免前缀）；只写无前缀在旧 iOS 上失效 | ✅ 无前缀（Chromium） | 双写：`-webkit-backdrop-filter` + `backdrop-filter`。注意大面积毛玻璃的性能开销 |
| 安全区 `env(safe-area-inset-*)` | ✅ 注入提供 `--shell-safe-*` 变量（约 L2436），原生 env 亦可用；viewport 兜底含 `viewport-fit=cover` | ⚠️ 无注入、无 viewport 兜底；页面自带 viewport meta 时按 Chromium 行为，`env()` 安全区在 WebView 中 🔍 | Android 页面务必自带 `<meta name="viewport">`；刘海/挖孔避让双端都留内边距兜底 |
| 现代布局（flex/grid/gap、`:has()`、容器查询、嵌套、dvh/svh、color-mix、oklch） | ⚠️ 下限 iOS 15：grid/flex ✅；dvh 需 15.4+；容器查询 16+；`:has()` 16.4+；嵌套 17.2+；color-mix/oklch 16.2+ 左右 | ✅ 新版 Chromium 基本全有，旧 WebView 逐项 🔍 | 用 `@supports` 分层；关键布局不要只靠 `:has()`/容器查询 |
| 滚动吸附、overscroll、sticky | ✅ | ✅ | iOS 橡皮筋与悬窗边缘手势已做隔离（关闭前进/后退边缘手势，约 L2585） |
| 深色模式 `prefers-color-scheme` | ✅ 随系统 | ✅ 随系统（WebView 暗色策略默认跟随）🔍 | 星坞自身界面有深/浅，页面按媒体查询自适应 |
| 减少动态 `prefers-reduced-motion` | ✅ | ✅ | — |
| 桌面 UA / 桌面布局 | ⚠️ 设置有「桌面版网站」开关：桌面 content mode + 桌面 Safari UA（约 L2540/L2596） | ❌ 无桌面 UA 开关，UA 为默认 WebView UA | 依赖 UA 判断的站点在 Android 只能按移动版走 |

## 8. 补齐建议清单（交优化线/总协调决定是否落地）

### 8.1 小而安全（注入式 polyfill / 托管头，低风险）

1. **Android 本地响应补头与 MIME**（`LocalSite.java`）：加 `Access-Control-Allow-Origin: *`；MIME 补 `webmanifest→application/manifest+json`、`aac→audio/aac`、`opus→audio/opus`、`mkv→video/x-matroska`、`glb/gltf`、`bmp/heic/heif/tiff`、`xhtml/md/csv`，与 iOS MIME 表对齐。纯增量，不改变现有行为。
2. **Android 注入脚本与 iOS 对齐（第一批，纯 JS 部分）**：viewport 兜底、安全区变量、主题色上报可先行；share/clipboard/print/blob 下载需要原生桥，见 8.2。注入时机建议 `onPageFinished` 或用 `WebViewCompat.addDocumentStartJavaScript`（需 androidx.webkit 依赖，当前无 Gradle 构建需评估引入方式）。
3. **双端统一的特性守卫片段**（可注入，也可写进给页面作者的文档）：让老页面在不支持 SW/通知/振动时静默降级而不是报错中断：

```js
// StarDock feature guards — safe no-ops where the shell has no channel.
(function () {
  try {
    if ('serviceWorker' in navigator) {
      var register = navigator.serviceWorker.register.bind(navigator.serviceWorker);
      navigator.serviceWorker.register = function () {
        return register.apply(null, arguments).catch(function () {
          return undefined; // local site: files are already on-device
        });
      };
    }
  } catch (e) {}
  try {
    if (!('Notification' in window)) {
      window.Notification = { permission: 'denied',
        requestPermission: function () { return Promise.resolve('denied'); } };
    }
  } catch (e) {}
  try {
    if (navigator.vibrate) {
      var vibrate = navigator.vibrate.bind(navigator);
      navigator.vibrate = function (p) { try { return vibrate(p); } catch (e) { return false; } };
    }
  } catch (e) {}
})();
```

4. **iOS `watchPosition` 返回真实 id**：注入脚本现恒返回 0（约 L2491），`clearWatch` 失效。改为门控通过后把真实 id 存入映射表并返回占位 id，`clearWatch` 转发。纯注入脚本改动。
5. **iOS clipboard write 回执**：现 Promise 立即 resolve。改为等原生回消息再 resolve/reject（与 readText 的 pending 模式一致），页面才能感知失败。

### 8.2 需要原生改动（按价值排序）

1. **Android blob/data/本地文件下载**（价值最高，见 §6）：`addJavascriptInterface` 桥 + 注入拦截 `a[download]`（复用 iOS 逻辑，≤50MB base64 分片或写文件后分享），本地文件下载直接读 www 目录存公共 Downloads。示意骨架：

```java
// MainActivity.buildWebView() — sketch only, needs origin checks like iOS main-frame rule
w.addJavascriptInterface(new Object() {
    @android.webkit.JavascriptInterface
    public void saveBase64(String name, String mime, String base64) {
        // decode, write to MediaStore Downloads, toast; cap size; sanitize name
    }
}, "shellBridge");
```

2. **Android 文件选择器补 `accept`/`capture`**：`params.getAcceptTypes()` → `EXTRA_MIME_TYPES`；`params.isCaptureEnabled()` 时走相机 Intent。约几十行。
3. **Android 定位授权时序修复**：先申请运行时权限、拿到结果后再 `callback.invoke`，且定位与媒体权限分开请求码。
4. **Android `onReceivedSslError`/`onReceivedHttpAuthRequest`**：与 iOS 对齐（自签证书需用户确认，不要静默放行）。
5. **通知/振动桥**：iOS `UNUserNotificationCenter` + Android `POST_NOTIFICATIONS`/`VIBRATE` 权限与通知渠道，注入 `Notification`/`navigator.vibrate` polyfill。涉及权限文案与审核口径，需总协调拍板。
6. **Service Worker 通道**：Android 设 `ServiceWorkerController.setServiceWorkerClient` 把 SW 请求转 `LocalSite.serve`；iOS 本地 SW 受自定义 scheme 根本限制，如需支持要评估本地 HTTP 服务器方案（大改动，涉及 origin 迁移与数据搬家），建议先只做 Android 并在文档标注不对称。
7. **Android 桌面 UA 开关、全屏沉浸式（隐藏系统栏）、`window.open` 弹窗**：与 iOS 体验对齐项，优先级低于上面。

### 8.3 需真机验证清单（🔍 汇总）

- iOS：`window.isSecureContext` 实际值；本地站点 getUserMedia、crypto.subtle、OPFS、Cache API、Module Worker、WASM 线程（开跨源隔离开关后 `crossOriginIsolated`）；远程 https 站 SW；`capture` 上传；WebM/VP9 与 MSE 播放。
- Android：原生 clipboard writeText/readText；`window.open` 实际行为；元素全屏与 `screen.orientation.lock`；后台音频；本地文件经 DownloadManager 的失败形态；自签 HTTPS/Basic Auth；旧 WebView 设备上的 import maps/SharedWorker；`env(safe-area-inset-*)`。

## 9. 给页面作者的一句话版

双端通吃的安全区：相对路径整站、ES module（裸导入预打包）、localStorage/IndexedDB、fetch 远程 API（对方给 CORS）、Canvas/WebGL2、MP4(H.264+AAC)/MP3、本地 woff2 字体、flex/grid + `@supports` 分层的新 CSS。慎用/必做降级：Service Worker、通知、振动、WebGPU、SharedArrayBuffer、Ogg/Opus 与 WebM（iOS）、HLS（Android）、blob 导出与剪贴板读取（Android）、摄像头（iOS 本地包先验证）、`window.open` 弹窗流（Android）。
