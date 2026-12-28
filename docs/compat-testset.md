# 星坞 StarDock 公开兼容测试集规范

> 基线：v3.14.2（iOS 3.14.2 / Android 1.12.2 / 桌面 1.6.1）代码与既有文档核查。
> 本规范是**公开测试集**：任何人可按此在三端与 PWA 上复测并回传报告。
> 矩阵状态是「代码预期」，**不是真机实测结论**——真机矩阵尚未系统跑完，
> 标 🔍 的格子在收到回传报告前一律按未验证处理。回传一份报告，
> 就能把对应格子从 🔍 升级为实测。

配套自测页：[`examples/compat-lab/`](../examples/compat-lab/)（141 项：
核心 71 / 可选 59 / 手工 11，12 类目）。本集在 97 项基线之上
扩充现代构建产物（import.meta.url / JSON 模块 / @layer / SVG
asset / source map / modulepreload）、存储进阶（IndexedDB 索引 /
大值 / BroadcastChannel / Blob URL）、媒体进阶（离线音频渲染 /
MediaCapabilities / PiP 守卫 / 图片格式矩阵）与离线（本地资源
重取 / Cache API 真写读删）等项；新增项矩阵同为代码预期 🔍，
未经真机验证。一致性门禁：
`python3 tools/check-compat-lab.py`（注册表 ↔ 本规范矩阵 ↔
各处项数表述同集才通过）；
无头真运行门禁：`python3 tools/run-compat-lab.py`（本地静态服务 +
Chromium 无头 CDP 实时驱动，核心全 ✅、可选无 ❌ 才通过，CI 同跑）。

## 1. 原则：运行时无聊地可靠

1. **真运行，非存在性检测**。旧版 33 项多为「构造器存在」；本集自动项
   必须真加载、真计算、真回读（Worker 回传 42、WASM `add(20,22)=42`、
   IndexedDB 写读删、WebGL 像素回读……），存在但跑不通算失败。
2. **降级不崩**。可选项失败的正确形态是可特性检测的静默降级
   （⚠️），不是抛错中断整页；守卫项测的正是这一点。
3. **绝不自动弹权限**。相机/麦克风/定位/上传/下载/通知类一律手工
   触发（🖐），页面加载时不请求任何敏感能力。
4. **无外部依赖、断网可跑**。自测页不引用任何外部资源；
   唯一外联是手工断网项里用户主动点的探测请求。
5. **不凑兼容率**。核心/可选分开计分，手工项不计入自动率，
   ⚠️ 不算通过。首次埋点类（STO-02/LIFE-05）首次只报 ⚠️，
   重测变 ✅ 才算持久成立。
6. **报告可回传**。一键复制/下载 JSON（环境指纹 + 逐项状态），
   定位坐标等隐私数据不进报告。

## 2. 怎么跑

| 端 | 跑法 |
|---|---|
| iOS / Android | 把 `examples/compat-lab/` 整文件夹或打包 ZIP / `.stardock` 导入一个**新配置**打开；manifest 已声明全部相关权限，导入确认时逐项核对。自动项打开即跑；手工项按页面规程逐项做；再建第二个配置复测 STO-09 隔离 |
| 桌面 | 同上导入桌面版；另在窗口缩放/多开两配置下各跑一遍 |
| PWA 轻量版 | PWA 只支持单文件 HTML（整站/ZIP 请用原生版，见其页面说明）。把 `index.html` 单文件导入的预期结果见矩阵 PWA 列——多文件项（模块/Worker/fetch 本地文件/构建产物）预期失败，这正是要如实记录的差距，不要把 PWA 列的 ❌ 当 bug 报 |
| 普通浏览器 | 对照组：整文件夹用本地静态服务器打开（`python3 -m http.server`）。`file://` 直开时 fetch/模块/Worker 预期失败，不算星坞问题 |
| CI 无头 | `python3 tools/run-compat-lab.py`：自带静态服务（SPA 回退/Range/wasm MIME）+ 无头 Chromium 跑两遍（第二遍验持久项），核心全 ✅ 才过。注意不用虚拟时间——它会让 IndexedDB/rAF 假超时，脚本走 CDP 实时等待 |

跑完点「复制 JSON 报告」回传，并注明：机型、系统版本、星坞版本、
导入方式（文件夹/ZIP/.stardock/单文件）、是否新配置。

## 3. 结果语义与计分

| 状态 | 含义 |
|---|---|
| ✅ pass | 真运行达到通过标准 |
| ⚠️ warn | 降级可用 / 需复测（首次埋点）/ 守卫成立但能力本身缺失 |
| ❌ fail | 核心能力真失败，或可选能力以抛错/挂死形态失败 |
| 🖐 pending | 手工项未判定，不计分 |

- **核心通过率** = 核心 ✅ / 核心总数。这是「普通 HTML 内容能不能
  无聊地跑起来」的唯一头条数字。
- 可选通过率单列；手工项报「过/不过/待判」三数。
- 一项核心 ❌ 即视为该端兼容缺陷，按 §9 格式报 Issue；
  可选 ❌（非 ⚠️ 形态）同样报——降级形态错了也是 bug。

## 4. 类目总览（12 类 / 141 项）

| 类目 | 项数 | 覆盖 |
|---|---|---|
| A 运行时与模块 ESM | 10 | 静态/动态 import、import maps、现代语法、顶层 await、structuredClone、观察器、matchMedia、Intl、Promise.withResolvers 守卫 |
| B Worker 与并行 | 6 | 经典/Module/Shared Worker、跨源隔离与 SAB、Transferable 与错误隔离、Worker 内 fetch |
| C WebAssembly | 5 | 字节实例化、流式实例化（MIME）、compile/validate、Memory 增长、SIMD 校验守卫 |
| D 图形 WebGL/WebGPU | 8 | Canvas2D、WebGL1/2、WebGPU adapter+device、OffscreenCanvas、rAF 帧率、内联 SVG 几何 |
| E 存储与隔离 | 17 | localStorage 持久与大值、session、IndexedDB 升级与索引、OPFS 嵌套、Cookie 属性、配额与 persist 守卫、Cache、BroadcastChannel、Blob URL、双配置隔离 |
| F 网络与文件 | 13 | fetch 相对/绝对/Range/Abort/流式、SPA 回退、上传体、上传、下载、WebSocket、断网、离线本地重取、Cache API 真写读删 |
| G 媒体 | 11 | 视频/音频/图片格式矩阵、AudioContext 与离线渲染、音频解码、MSE、captureStream、HLS、MediaCapabilities、PiP 守卫 |
| H 设备能力 | 14 | 定位/相机/麦克风、设备枚举、方向、分享、剪贴板、通知、振动、全屏、常亮、方向锁、Gamepad 守卫 |
| I 构建产物 | 35 | Vite hashed asset、代码分割、React/Vue/Three 模式夹具、SPA 路由、中文文件名、图片/SVG asset、CSS @import 链与 :has/@layer、import.meta.url、JSON 模块、modulepreload、source map |
| J 规模与低内存 | 6 | 5MB Blob、1000 DOM、并发 fetch+大 JSON、内存档位报告、低内存探针、大包分档 |
| K 生命周期与恢复 | 7 | visibility/pagehide、后台、在线状态、杀进程恢复、重载恢复、bfcache/pageshow、冻结/丢弃状态守卫 |
| L 宿主与安全上下文 | 9 | isSecureContext、subtle、随机数、StarDock API、安全区、SW 守卫、origin 报告、子帧错误隔离、输入形态报告 |

## 5. 全项矩阵

状态图例：✅ 代码预期通过 · ⚠️ 部分/降级预期 · ❌ 预期不支持 ·
🔍 未真机验证（与前符号组合，如 ✅🔍 = 已实现但未实测）· — 不适用。
PWA 列指「compat-lab 整站/单文件塞进 PWA 轻量版」的预期（见 §2）。

| id | 项目 | 级别 | 通过标准 | iOS | Android | 桌面 | PWA |
|---|---|---|---|---|---|---|---|
| `ESM-01` | 静态 ESM import（module.js） | 核心 | import 命名导出并调用函数得正确结果 | ✅🔍 | ✅ | ✅ | ❌ |
| `ESM-02` | 动态 import() | 核心 | 运行时 import() 懒模块并读到导出值 | ✅🔍 | ✅ | ✅ | ❌ |
| `ESM-03` | import maps | 可选 | importmap 裸导入可解析；不支持须可特性检测降级 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `ESM-04` | 现代语法（可选链/空合并/类字段） | 可选 | 引擎可解析并执行；旧引擎须构建降级 | ⚠️ | ✅🔍 | ✅ | ⚠️ |
| `RUN-01` | structuredClone 深拷贝 | 核心 | 嵌套对象克隆且与源互不影响 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `RUN-02` | Resize/IntersectionObserver | 核心 | 两类观察器构造并收到一次回调 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `RUN-03` | matchMedia（深色/减少动态） | 核心 | 媒体查询可求值不抛错 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `ESM-05` | 顶层 await（TLA）模块 | 核心 | 含顶层 await 的模块可 import 并读到导出值 | ⚠️🔍 | ✅🔍 | ✅ | ❌ |
| `RUN-04` | Intl 国际化格式化 | 核心 | Intl.DateTimeFormat/NumberFormat（zh-CN）格式化不抛错且结果非空 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `RUN-05` | Promise.withResolvers 守卫 | 可选 | 存在则 resolve 往返正确；无则可检测降级手写 executor | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `WRK-01` | 经典 Worker 往返计算 | 核心 | Worker 加载本地脚本并回传计算结果 | ✅🔍 | ✅ | ✅ | ❌ |
| `WRK-02` | Module Worker（import 共享模块） | 可选 | type:module Worker 内 import 成功并回传 | ⚠️🔍 | ✅🔍 | ✅ | ❌ |
| `WRK-03` | SharedWorker 守卫 | 可选 | 存在则可用，不存在须可检测、不崩页 | ❌ | ❌🔍 | ✅ | ⚠️ |
| `WRK-04` | crossOriginIsolated / SharedArrayBuffer | 可选 | 跨源隔离成立才可用；否则明确降级单线程 | ⚠️🔍 | ❌ | ⚠️🔍 | ⚠️ |
| `WRK-05` | Worker 传输+错误隔离 | 核心 | Transferable 零拷贝往返；Worker 抛错只触发 onerror 不崩页 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `WRK-06` | Worker 内 fetch 本地文件 | 可选 | Worker 相对自身脚本 URL fetch data.json 并回传；失败降级主线程 fetch | ⚠️🔍 | ✅🔍 | ✅ | ❌ |
| `WASM-01` | WASM 字节实例化并调用导出 | 核心 | instantiate 后 add(20,22)=42 | ✅🔍 | ✅ | ✅ | ❌ |
| `WASM-02` | WASM 流式实例化（MIME） | 核心 | instantiateStreaming 成功，托管 MIME 为 application/wasm | ✅🔍 | ✅ | ✅ | ❌ |
| `WASM-03` | WASM 编译/校验 API | 可选 | WebAssembly.compile/validate 可用 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `WASM-04` | WASM Memory 增长 | 可选 | WebAssembly.Memory 可创建并 grow 一页 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `WASM-05` | WASM SIMD 校验守卫 | 可选 | 含 v128 的模块 validate 为真；无 SIMD 须可检测并降级标量构建 | ⚠️🔍 | ⚠️🔍 | ✅ | ⚠️ |
| `GFX-01` | Canvas 2D 绘制+回读 | 核心 | 填充后 getImageData 读到预期像素 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `GFX-02` | WebGL1 上下文+清屏 | 核心 | 建上下文、clear、读像素正确 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `GFX-03` | WebGL2 绘制+readPixels | 核心 | WebGL2 三角形绘制并回读像素 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `GFX-04` | WebGPU adapter | 可选 | navigator.gpu.requestAdapter 返回适配器；无则降级 WebGL | ❌🔍 | ⚠️🔍 | ⚠️🔍 | ⚠️ |
| `GFX-05` | OffscreenCanvas | 可选 | 离屏画布 2D 绘制可用；无则降级普通 Canvas | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `GFX-06` | requestAnimationFrame 帧率采样 | 核心 | 连续帧回调且帧间隔中位数 ≤50ms | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `GFX-07` | WebGPU device+buffer 往返 | 可选 | requestDevice 后建 buffer 写读回；无则降级 WebGL | ❌🔍 | ⚠️🔍 | ⚠️🔍 | ⚠️ |
| `GFX-08` | 内联 SVG 渲染+几何回读 | 核心 | 内联 SVG 插入 DOM 后 getBBox 返回非零几何 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `STO-01` | localStorage 读写删 | 核心 | set/get/remove 全程正确 | ✅ | ✅ | ✅ | ❌ |
| `STO-02` | localStorage 重载持久 | 核心 | 埋点后重载/重开仍在（首次为埋点提示） | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `STO-03` | sessionStorage 读写 | 核心 | 同会话读写正确 | ✅ | ✅ | ✅ | ❌ |
| `STO-04` | IndexedDB 事务读写删 | 核心 | 建库、写、读回、删除全程成功 | ✅🔍 | ✅ | ✅ | ❌ |
| `STO-05` | OPFS 文件读写 | 可选 | getDirectory 写文件并读回；无则降级 IndexedDB | ⚠️🔍 | ⚠️🔍 | ✅ | ❌ |
| `STO-06` | Cookie 读写 | 核心 | document.cookie 写入后可读回 | ✅🔍 | ✅ | ✅ | ❌ |
| `STO-07` | storage.estimate/persist | 可选 | 配额估算可读；persist 结果如实报告 | ⚠️🔍 | ⚠️🔍 | ✅ | ❌ |
| `STO-08` | Cache API 守卫 | 可选 | caches 可用或可检测降级，不崩页 | ⚠️🔍 | ⚠️🔍 | ⚠️🔍 | ❌ |
| `STO-09` | 双配置数据隔离 | 手工 | 两配置互写标记互不可见（规程见规范） | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `STO-10` | IndexedDB 版本升级 | 核心 | v1→v2 onupgradeneeded 建新 store 且旧数据保留 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `STO-11` | OPFS 嵌套目录 | 可选 | OPFS 建子目录写文件、枚举、删除；无则降级 IndexedDB | ⚠️🔍 | ⚠️🔍 | ✅ | ❌ |
| `STO-12` | Cookie 属性隔离 | 可选 | 不同 path 的同名 Cookie 互不覆盖、删除干净 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `STO-13` | IndexedDB 索引查询 | 核心 | 建索引后按索引 getAll 范围查询返回正确子集 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `STO-14` | localStorage 大值往返 | 核心 | 256KB 字符串写读回长度与校验和正确，删后干净 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `STO-15` | BroadcastChannel 跨上下文 | 可选 | 同页双通道消息往返；无则降级 storage 事件 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `STO-16` | storage.persist 形态守卫 | 可选 | persist/persisted 存在且 persisted() 返回布尔；不自动调用 persist() 弹授权 | ⚠️🔍 | ⚠️🔍 | ✅ | ❌ |
| `STO-17` | Blob URL 往返 | 核心 | createObjectURL 后 fetch blob: 读回内容，revoke 后失效形态明确 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `NET-01` | fetch 相对路径本地文件 | 核心 | fetch data.json 成功且内容正确 | ✅ | ✅ | ✅ | ❌ |
| `NET-02` | fetch 绝对路径（根托管） | 核心 | fetch /data.json 成功（构建产物绝对路径前提） | ⚠️🔍 | ✅ | ✅ | ❌ |
| `NET-03` | fetch Range 分段 | 可选 | Range 请求返回 206 或可识别的整文件降级 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `NET-04` | fetch AbortController | 核心 | 中止请求以 AbortError 拒绝、不挂死 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `NET-05` | SPA 路由回退 fetch | 可选 | 无扩展名路径回退入口页或明确 404 不崩 | ✅🔍 | ✅ | ✅ | ❌ |
| `NET-06` | 文件上传 input | 手工 | 选文件后页面读到名称/大小/内容 | ✅🔍 | ⚠️🔍 | ✅ | ✅ |
| `NET-07` | blob 下载导出 | 手工 | 生成文件落到下载/分享面板且内容正确 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `NET-08` | WebSocket 构造器守卫 | 可选 | 构造器存在；不自动连接外部地址 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `NET-09` | 断网 fetch 失败不崩 | 手工 | 断网后本地页可用、远程请求明确失败可重试 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `NET-10` | fetch 流式读取 | 核心 | response.body.getReader 分块读完本地文件 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `NET-11` | FormData/上传体构造 | 核心 | FormData+File 构造并经 data URL fetch 往返 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `NET-12` | 离线本地资源重取 | 核心 | 本地文件以 no-store 与 force-cache 两种缓存模式均可重取（断网本地可用前提） | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `NET-13` | Cache API 真写读删 | 可选 | caches.open 后 put/match/delete 全程成功；无则降级直读本地文件 | ⚠️🔍 | ⚠️🔍 | ⚠️🔍 | ❌ |
| `MED-01` | 视频格式 canPlayType 矩阵 | 核心 | MP4/H.264 优先；无 H.264 编解码的测试浏览器以 WebM 可播降级 ⚠️，全不可播才 ❌ | ✅ | ✅ | ✅ | ⚠️ |
| `MED-02` | 音频格式 canPlayType 矩阵 | 核心 | MP3 或 M4A 至少 maybe | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `MED-03` | AudioContext 创建 | 核心 | 上下文可建；suspended 须手势 resume 提示 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `MED-04` | MediaSource / ManagedMediaSource | 可选 | MSE 存在或可检测降级原生播放 | ⚠️🔍 | ✅ | ✅ | ⚠️ |
| `MED-05` | canvas.captureStream→video | 可选 | 画布流进 video 并开始播放 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `MED-06` | HLS 原生支持 | 可选 | canPlayType m3u8 非空或降级 hls.js/MP4 | ✅ | ❌ | ❌ | ⚠️ |
| `MED-07` | 音频解码 decodeAudioData | 可选 | 生成 WAV 经 decodeAudioData 解出正确时长 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `MED-08` | OfflineAudioContext 渲染 | 核心 | 离线渲染振荡器得到非静音样本（WebAudio 合成前提） | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `MED-09` | MediaCapabilities 查询 | 可选 | decodingInfo 查询返回 supported 字段；无则降级 canPlayType | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `MED-10` | 画中画 PiP 守卫 | 可选 | pictureInPictureEnabled/requestPictureInPicture 存在或可检测降级，不自动弹出 | ⚠️🔍 | ⚠️🔍 | ⚠️ | ⚠️ |
| `MED-11` | 图片格式解码矩阵 | 核心 | SVG/PNG 可解码；WebP/AVIF 如实报告（现代构建图片格式前提） | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `DEV-01` | 地理定位 | 手工 | 授权后拿到坐标；拒绝时明确报错不挂死 | ✅🔍 | ⚠️🔍 | ⚠️ | ❌ |
| `DEV-02` | 相机 getUserMedia | 手工 | 授权后预览出画；拒绝时明确报错 | ⚠️🔍 | ✅🔍 | ⚠️ | ❌ |
| `DEV-03` | 麦克风 getUserMedia | 手工 | 授权后拿到音轨；拒绝时明确报错 | ⚠️🔍 | ✅🔍 | ⚠️ | ❌ |
| `DEV-04` | DeviceOrientation 守卫 | 可选 | 事件类型存在或可检测降级 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `DEV-05` | navigator.share/canShare 守卫 | 可选 | 存在则形状正确；无则复制链接降级 | ✅ | ⚠️🔍 | ⚠️ | ⚠️ |
| `DEV-06` | clipboard.writeText 守卫 | 可选 | 存在；真写须手势（手工复核） | ✅ | ✅🔍 | ✅ | ⚠️ |
| `DEV-07` | clipboard.readText 守卫 | 可选 | 存在；真读须授权确认 | ✅ | ⚠️🔍 | ✅ | ⚠️ |
| `DEV-08` | Notification 守卫 | 可选 | 存在或守卫静默降级，不抛错中断 | ⚠️ | ⚠️ | ✅ | ⚠️ |
| `DEV-09` | navigator.vibrate 守卫 | 可选 | 存在或静默无-op，不抛错 | ⚠️ | ✅🔍 | ❌ | ⚠️ |
| `DEV-10` | requestFullscreen 守卫 | 可选 | 元素全屏 API 存在或 CSS 铺满降级 | ⚠️🔍 | ⚠️🔍 | ✅ | ⚠️ |
| `DEV-11` | wakeLock 守卫 | 可选 | 存在或宿主常亮设置替代 | ⚠️🔍 | ⚠️🔍 | ✅ | ⚠️ |
| `DEV-12` | screen.orientation 守卫 | 可选 | 存在；lock 失败须 catch 降级 | ⚠️🔍 | ⚠️🔍 | ⚠️ | ⚠️ |
| `DEV-13` | enumerateDevices 守卫 | 可选 | 不授权枚举设备不抛错、不泄露标签 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `DEV-14` | Gamepad 守卫 | 可选 | navigator.getGamepads 调用不抛错；无手柄返回空槽位 | ⚠️🔍 | ⚠️🔍 | ✅ | ⚠️ |
| `BLD-01` | Vite hashed JS asset 加载 | 核心 | assets/app-<hash>.js 加载并执行 | ✅🔍 | ✅ | ✅ | ❌ |
| `BLD-02` | Vite hashed CSS asset 生效 | 核心 | assets/app-<hash>.css 加载且样式生效 | ✅🔍 | ✅ | ✅ | ❌ |
| `BLD-03` | 代码分割懒 chunk | 核心 | 动态 import 懒 chunk 成功（React.lazy/Vue 异步组件模式） | ✅🔍 | ✅ | ✅ | ❌ |
| `BLD-04` | React 模式夹具（root 挂载+事件） | 核心 | 根节点挂载、状态更新、事件委托工作（模式夹具非真 React） | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `BLD-05` | Vue 模式夹具（Proxy 响应式） | 核心 | Proxy 响应式触发副作用更新（模式夹具非真 Vue） | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `BLD-06` | Three 模式夹具（WebGL 场景循环） | 核心 | WebGL 场景连续渲染多帧不丢上下文（模式夹具非真 Three） | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `BLD-07` | SPA history 路由 | 核心 | pushState 改路由且可读回 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `BLD-08` | 中文/空格文件名资源 | 可选 | fetch 编码后的中文文件名成功 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `BLD-09` | 图片 asset 解码 | 核心 | fetch PNG asset 并 createImageBitmap 解码 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `BLD-10` | CSS @import 链 | 核心 | @import 链样式最终生效（构建产物常见形态） | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `BLD-11` | import.meta.url 资源解析 | 核心 | new URL(asset, import.meta.url) 解析并 fetch 成功（Vite asset 模式） | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `BLD-12` | JSON 模块导入 | 可选 | import data.json with type:json 读到内容；无则降级 fetch+JSON.parse | ⚠️🔍 | ✅🔍 | ✅ | ❌ |
| `BLD-13` | CSS :has() 现代选择器 | 可选 | :has() 选择器可匹配；无则降级 JS 加类 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `BLD-14` | CSS @layer+自定义属性 | 核心 | @layer 层叠顺序与 var() 自定义属性计算结果正确 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `BLD-15` | SVG asset fetch+解析 | 核心 | fetch SVG asset 并 DOMParser 解析出图形节点 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `BLD-16` | modulepreload 预加载 | 可选 | link rel=modulepreload 加载懒模块成功；无则降级动态 import | ⚠️🔍 | ✅🔍 | ✅ | ❌ |
| `BLD-17` | source map 文件可达 | 核心 | assets/*.js.map 可 fetch 且为合法 v3 source map JSON | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `CSS-01` | 根绝对路径样式表 | 核心 | /assets/*.css 根绝对引用加载且生效 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `CSS-02` | 查询串样式表 | 核心 | style.css?v=123 带版本查询串加载且生效 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `CSS-03` | 大小写不敏感样式表 | 可选 | 引用大小写与文件名不一致时仍能加载 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `CSS-04` | 相对上级路径样式表 | 核心 | 子目录页 ../assets/*.css 加载且生效 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `CSS-05` | 中文空格文件名样式表 | 核心 | percent-encoding 的中文+空格 CSS 文件名加载且生效 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `CSS-06` | 外链样式表失败可见 | 核心 | 外链 CSS 加载失败触发 error 事件（宿主据此提示） | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `CSS-07` | 现代 CSS 特性报告 | 可选 | dvh/backdrop-filter/color-mix/nesting/container queries 支持度如实报告 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `CSS-08` | 缺失样式表 404 | 核心 | 不存在的 .css 返回 404 而非 SPA 回退 HTML | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `JS-01` | ES module .mjs 加载 | 核心 | module script 加载 .mjs 并执行（严格 MIME） | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `JS-02` | dynamic import | 核心 | import() 动态加载本地模块 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `JS-03` | top-level await | 可选 | 模块顶层 await；无则降级 async IIFE | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `JS-04` | classic Worker | 核心 | Worker 加载本地脚本并往返消息 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `JS-05` | blob Worker | 可选 | blob: Worker；无则降级主线程 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `JS-06` | eval/Function | 核心 | eval 与 new Function 可执行（壳不注入 CSP） | ✅🔍 | ✅🔍 | ✅ | ✅ |
| `JS-07` | WASM 流式实例化 | 核心 | instantiateStreaming 本地 .wasm 并调用导出 | ✅🔍 | ✅🔍 | ✅ | ❌ |
| `JS-08` | importmap 裸说明符 | 可选 | importmap 映射裸说明符；无则降级相对路径 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `JS-09` | 外链脚本失败可见 | 核心 | 外链 script 失败触发 error 事件 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `JS-10` | secure context/API 报告 | 可选 | isSecureContext/clipboard/subtle/share/SW 如实报告 | ⚠️🔍 | ✅🔍 | ✅ | ⚠️ |
| `PERF-01` | 5MB Blob 生成+读取 | 核心 | 生成 5MB 并读回校验长度 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `PERF-02` | 1000 DOM 节点渲染 | 核心 | 批量建节点并完成一帧布局 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `PERF-03` | deviceMemory/硬件并发报告 | 可选 | 如实报告设备内存档位与逻辑核数（无则未知） | ⚠️ | ⚠️🔍 | ⚠️ | ⚠️ |
| `PERF-04` | 低内存分配探针 | 手工 | 分步分配至上限不崩、释放后可继续（封顶规程） | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `PERF-05` | 大包导入分档 | 手工 | 10/50/200MB 分档导入打开计时（规程见规范） | ⚠️🔍 | ⚠️🔍 | ⚠️🔍 | ❌ |
| `PERF-06` | 并发 fetch+大 JSON 解析 | 核心 | 20 路并发本地 fetch 全成功且 2MB JSON 可解析 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `LIFE-01` | visibility/pagehide 埋点 | 核心 | 生命周期监听可注册且状态可读 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `LIFE-02` | 切后台再回前台 | 手工 | 后台 1 分钟回前台页面状态不丢 | ⚠️🔍 | ⚠️🔍 | ✅ | ⚠️ |
| `LIFE-03` | online/offline 状态 | 核心 | navigator.onLine 可读且事件可监听 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `LIFE-04` | 杀进程/崩溃恢复 | 手工 | 埋点后杀 App 重开标记仍在、页面可恢复 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `LIFE-05` | 重载会话恢复 | 核心 | sessionStorage 标记跨重载保留 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `LIFE-06` | bfcache/pageshow 守卫 | 可选 | pageshow 可监听且 persisted 字段可读 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `LIFE-07` | 页面冻结/丢弃状态守卫 | 可选 | document.wasDiscarded 可读、freeze/resume 可监听或可检测降级 | ⚠️🔍 | ⚠️🔍 | ✅ | ⚠️ |
| `HOST-01` | isSecureContext | 核心 | 安全上下文为 true（敏感 API 前提） | ⚠️🔍 | ✅ | ✅ | ✅ |
| `HOST-02` | crypto.subtle.digest | 可选 | SHA-256 摘要计算成功 | ⚠️🔍 | ✅ | ✅ | ✅ |
| `HOST-03` | crypto.getRandomValues | 核心 | 随机数填充成功 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `HOST-04` | StarDock 能力 API 形状 | 可选 | window.StarDock 存在且 capabilities 形状正确；浏览器降级 | ✅ | ✅ | ✅ | ❌ |
| `HOST-05` | 安全区 CSS 变量 | 可选 | --stardock-safe-top 等变量有值或 env() 降级 | ✅ | ⚠️🔍 | ⚠️ | ⚠️ |
| `HOST-06` | Service Worker 注册守卫 | 可选 | 注册成功或失败静默降级，不二次抛错 | ⚠️ | ⚠️ | ⚠️🔍 | ⚠️ |
| `HOST-07` | origin/scheme 报告 | 核心 | 如实报告 origin 与 scheme 供矩阵归档 | ✅ | ✅ | ✅ | ⚠️ |
| `HOST-08` | 子帧错误隔离 | 核心 | 沙箱 iframe 内抛错不中断宿主页脚本 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |
| `HOST-09` | 输入形态报告（pointer/hover） | 可选 | pointer:coarse 与 hover 媒体查询可求值，供触控/桌面形态适配 | ✅🔍 | ✅🔍 | ✅ | ⚠️ |

## 6. 现状矩阵要点（为什么是这个预期）

四端托管模型不同，是绝大多数差异的根源：

| | iOS | Android | 桌面 | PWA |
|---|---|---|---|---|
| 本地 origin | `app://p-<配置>/` 自定义 scheme | `https://app.htmlshell.local/` 虚拟 HTTPS | `sdock://p-<配置>/` 特权安全源（secure/fetch/CORS/stream） | `srcdoc` iframe，sandbox 无 `allow-same-origin`（不透明 origin） |
| 安全上下文 | ⚠️🔍 自定义 scheme 可能非安全上下文，HOST-01/02 待真机定论 | ✅ https origin | ✅ 特权 scheme 声明 secure | ✅ 页面本身 https；但内容 iframe 不透明 origin，存储类 API 受限 |
| 数据隔离 | iOS 17+ 每配置独立 dataStore；15–16 靠 origin 分区 | 每配置独立 WebView 数据目录 | 每配置独立 partition | 无多配置；页面存 localStorage，清浏览器数据即丢 |
| 引擎下限 | iOS 15 WebKit（import maps/:has/容器查询等新特性缺席） | 系统 WebView，旧内核 <105 分级提示；国行厂商 ROM 滞后是主风险 | Electron 33 / Chromium 130 内核冻结，需定期升级 | 用户浏览器本身 |
| Service Worker | ❌ 本地自定义 scheme 不满足注册条件（守卫静默降级） | ⚠️ 注册失败回假 registration 不二次抛错 | ⚠️🔍 sdock scheme 下预期不可注册，守卫降级 | ✅ 壳层 SW 缓存壳；❌ 内容无 SW |
| 权限模型 | 三端统一：`.stardock` 声明才给敏感权限，未声明内容仅 network+storage 基线（见 `stardock-package.md`） | 同左 | 同左（通知桌面可声明） | 浏览器权限模型，无星坞权限确认 |

要点：

- **桌面已补齐虚拟安全源**（v3.14.0 起）：ESM/fetch/Worker/WASM/
  绝对路径/SPA 回退不再白屏，是四端里预期最完整的一端；
  残余是 WebGPU/SAB/SW 三项 🔍 与 Intel Mac 无包。
- **iOS 最大未知数是安全上下文**：`isSecureContext` 若为 false，
  crypto.subtle、原生剪贴板、OPFS、本地 getUserMedia 连带受限；
  星坞已用注入桥补剪贴板/share/守卫，但不伪造安全上下文。
  HOST-01 一项的真机结果决定一串格子，优先回传。
- **Android 最大变量是 WebView 内核版本**：同一项在新内核 ✅、
  旧厂商内核可能 ⚠️/❌。报告务必带机型与 WebView 版本
  （UA 里可读），矩阵按「近最新内核」预期、旧内核单列复测。
- **PWA 是轻量版不是第四端对等实现**：单文件、无整站、无多开隔离、
  无 LAN；矩阵 PWA 列大面积 ❌ 是定位使然，如实标注防误报。

## 7. 构建产物专题（Vite / React / Vue / Three）

自测页 BLD-01…08 是**模式夹具**（hashed asset、懒 chunk、root 挂载、
Proxy 响应式、WebGL 场景循环），验证托管层对构建产物形态的支持，
**不等于真框架包已验证**。真包验收规程：

1. 分别用 Vite 建三个最小应用：React、Vue、Three.js 各一，
   含路由（history 模式）、懒加载路由、图片/字体 asset、CSS 代码分割。
2. 两档 `base` 各建一份：`base:'./'`（相对路径，推荐）与
   `base:'/'`（绝对路径，测 NET-02/BLD-01 的根托管前提）。
3. `dist/` 打 ZIP 导入新配置：首开无白屏、深链路由刷新可回退
   （NET-05）、懒 chunk 按需加载、Three 场景连续渲染 60 秒不丢上下文。
4. 记录：包体积、首开耗时、控制台报错（桌面可开 DevTools；
   移动端以白屏/功能缺失为判据并截图）。
5. 通过标准：相对 base 版三端全过；绝对 base 版桌面/Android 预期过、
   iOS 🔍（scheme handler 根路径行为待真机）；任一白屏按核心缺陷报。

残余缺口：仓库内尚无真 React/Vue/Three 构建产物夹具（引入需构建链
与体积预算），本集先以模式夹具 + 上述规程覆盖，待社区回传真包报告。

## 8. 手工规程（大包 / 低内存 / 断网 / 后台 / 崩溃恢复 / 隔离）

### 大包分档（PERF-05）
三档整站：10MB / 50MB / 200MB，每档两种形态——多小文件
（千级文件）与单大文件（单个媒体/数据文件占大头）。
逐档记录：导入耗时、导入是否原子完成（失败不毁旧站）、首开耗时、
滚动/交互是否卡死、杀 App 重开是否完好。
通过标准：10/50MB 档导入成功且首开 ≤10s（中端机）；200MB 档
允许慢但不崩、不白屏、不丢旧配置数据；任一档崩溃须能恢复到导入前。

### 低内存（PERF-04）
页面内探针封顶 64MB 分步分配（16→32→64MB 并触摸每页），
任一步失败即停。另在系统层面：开多个大配置来回切换、
后台放 10 分钟再回，页面应恢复或明确重载而非白屏僵死。
通过标准：探针不崩进程；释放后页面可继续；系统回收后状态可恢复
（靠 STO-02/LIFE-04 标记验证）。

### 断网（NET-09）
飞行模式下：本地页打开、自动项重跑（除 NET-09 本身）结果应与
联网一致；远程 fetch 明确失败可重试；恢复网络后重试成功。
通过标准：断网不影响本地内容与已存数据，失败形态是报错不是挂死。

### 后台（LIFE-02）
埋标记 → 切后台/锁屏 1 分钟 → 回前台：页面状态、滚动位置、
表单输入不丢；音视频按预期暂停或继续（记录实际行为）。
通过标准：状态不丢；若被系统回收重载，靠持久标记恢复到可用态。

### 崩溃/杀进程恢复（LIFE-04）
埋标记 → 从最近任务划掉/强杀 → 重开：标记仍在、页面可继续、
无数据损坏提示。再测导入中途杀进程：旧站应完好（原子提交）。
通过标准：数据不丢不坏；恢复路径明确，不白屏。

### 双配置隔离（STO-09）
配置甲埋隔离标记 → 配置乙打开本页标记应为「无」→ 乙写入自己的
标记 → 切回甲，甲标记不变、乙标记不可见。Cookie/IndexedDB/
localStorage 三者同法各验一次（页面自动项已验单配置读写，
隔离靠本规程跨配置比对）。
通过标准：三类存储跨配置互不可见；删配置后其数据随之清除。

## 9. 回传报告格式

优先回传自测页导出的 JSON。手工项判定后一并导出（报告含手工三数）。
报 Issue 时附：

```text
端：iOS / Android / 桌面 / PWA
机型与系统：<如 iPhone 15 / iOS 18.x；或 Pixel 8 / Android 15 / WebView 版本>
星坞版本：<设置页版本号>
导入方式：文件夹 / ZIP / .stardock / 单文件；新配置 / 覆盖
核心通过率：<报告 summary.core>
失败项 id：<如 HOST-01、WRK-02，附 detail 原文>
手工项：<过/不过/待判 + 不过项 id>
```

## 10. 残余缺口（诚实清单）

- **真机矩阵未系统跑**：本规范三端格子为代码预期（🔍），
  尚无一端有完整 141 项实测报告入库。这是本集当前最大缺口，
  也是它公开的原因。已实测的只有无头 Chromium 对照组
  （`tools/run-compat-lab.py`，核心 59/59），它证明自测页与
  夹具本身成立，不证明任何一端宿主。
- iOS：`isSecureContext` 真值、本地 getUserMedia、OPFS、Cache API、
  Module Worker、WASM 线程（开跨源隔离开关后）、WebGPU（iOS 26
  待验）、绝对路径根托管行为——均待真机。
- Android：旧 WebView（<105）与国行厂商 ROM 的逐项结果、
  元素全屏沉浸、后台音频、OPFS/WebGPU 随内核差异——待分机型回传。
- 桌面：WebGPU/SAB/SW 在 sdock scheme 下的实际行为、Intel Mac 无包、
  Chromium 内核冻结（Electron 33）的长期漂移。
- PWA：不透明 origin 下存储/设备能力的确切边界未逐项实测；
  若未来放宽 sandbox，矩阵 PWA 列须整列重测。
- 真框架构建产物（React/Vue/Three）尚无仓库内夹具，见 §7。
- 大包三档（10/50/200MB）尚无实测数据，§8 只有规程与通过标准，
  无已测结论。
- 通知真桥（移动端）、share files、ClipboardItem 图片仍是能力缺口，
  本集只测守卫形态（DEV-05…09），不假装能力存在。

## 11. 维护规则

- 新增/修改自测项必须同步改 `examples/compat-lab/index.html` 注册表
  与本规范矩阵，`tools/check-compat-lab.py` 不过不合并。
- id 只增不复用；改通过标准要在矩阵行内更新并注明。
- 收到真机报告后，把对应格子 🔍 改为实测状态并注明机型/系统/版本；
  与预期不符的格子优先于新功能排期。
- 本规范只描述兼容预期，不承诺排期；能力缺口的修复优先级
  由维护者按回传数据决定。

## 12. 宿主可靠性：独立存储 / 版本快照 / 回滚 / 数据导出 / 崩溃隔离

兼容不只是页面 API：每应用的数据与版本必须无聊地可靠。下表为
代码现状（🔍 = 未真机验证），缺口如实标注，不凑齐。

| 能力 | iOS | Android | 桌面 |
|---|---|---|---|
| 每应用独立存储 | ✅🔍 iOS 17+ 独立 dataStore；15–16 origin 分区 | ✅🔍 每配置 WebView 数据目录后缀（切换需重启进程） | ✅ 每配置 `persist:stardock-<id>` partition |
| 版本快照 | ⚠️ 单份 `backup-www`（上一版） | ❌ 尚无 | ✅ `versions/` 多版本快照（保留 5，更新前自动打，原子落位） |
| 回滚 | ✅🔍 与 backup 交换、可逆 | ❌ 尚无 | ✅ 交换语义，回滚前自动快照当前版，可反复回滚 |
| 数据导出 | ✅🔍 导出 `.htmlshell` 备份包（站点+元数据） | ❌ 尚无（仅分享卡） | ✅ 导出 ZIP（profile.json+www/+Cookie；localStorage/IndexedDB 本体无可移植格式，包内如实标注未导出） |
| 崩溃隔离 | ✅🔍 渲染进程终止自动重载（上限+退避，防崩溃循环） | ✅🔍 `onRenderProcessGone` 恢复 | ✅ 每配置独立 webview，`render-process-gone` 只影响该配置 |

桌面快照/回滚/导出实现 `desktop/profile-snapshots.js`，真文件系统
测试 `desktop/test/profile-snapshots-test.js`（原子落位、回滚可逆、
保留上限、符号链接不跟随、导出包自家 zip 读回、双配置隔离）。
残余缺口：Android 快照/回滚/导出未做；iOS 只有单份上一版备份、
导出不含 Web 存储本体；三端 localStorage/IndexedDB/OPFS 本体均无
可移植导出格式——这是平台限制，导出包内必须如实标注，禁止假装
全量备份。

---

English summary: This is StarDock's public compatibility test set —
141 cases in 12 categories (71 core / 59 optional / 11 manual), runnable
via `examples/compat-lab/` on iOS, Android, desktop and the PWA lite
edition. Automatic cases truly execute (worker/WASM/IndexedDB/WebGL
round-trips), permission-bound cases are manual-only, and core/optional/
manual scores are reported separately with an exportable JSON report.
The set was expanded beyond the original 97 cases with modern
build-output (import.meta.url, JSON modules, @layer, SVG assets,
source maps, modulepreload), storage (IndexedDB indexes, large
values, BroadcastChannel, Blob URLs), media (offline audio
rendering, MediaCapabilities, PiP guard, image format matrix) and
offline (local re-fetch, real Cache API round-trip) cases; the new
rows are likewise code-based expectations. The matrix states
code-based expectations as of v3.14.2; cells marked
🔍 are not yet verified on real devices, and community reports are how
they get upgraded to measured results.
