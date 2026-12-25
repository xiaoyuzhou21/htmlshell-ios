# 星坞 StarDock 第五版电脑版选型报告

> 📌 **历史快照（非当前状态）**：本文记录当时（2026-12-25 前后）的基线、调研与结论，其中版本 / 签名 / 加密口径均为当时状态，不代表当前；当前版本与口径以仓库根 `version.json`、README 与 `CHANGELOG.md` 为准。


> 调研日期：2026-12-25 · 范围：Mac DMG + Windows EXE、局域网组网（`docs/lan-protocol.md` v1：mDNS `_stardock._tcp` + TCP newline-JSON + 4 位配对码）、导入 HTML/ZIP、多开配置（存储隔离）、模拟手机界面预览。
> 约束：本机 Linux 有 Node 24 / Python 3.12，无 Rust/Go/Swift/.NET 工具链；出包靠 GitHub Actions macos/windows runner；项目源码开放（source-available，非商业许可 PolyForm Noncommercial，自用免费、商用需授权）、中文默认双语。
> 本报告只做选型，不写应用代码。版本/许可证/价格经 web 检索核实（来源见文末），包体积为各项目官方口径或公开空应用基准，非星坞实测，落地时须以 CI 实测为准。

## 结论先行

**推荐：Electron（主进程 Node.js + electron-builder 出 DMG/NSIS EXE）。专家投票 3:2。**

一句话理由：星坞电脑版的本质是「运行不可信用户 HTML 的空壳」，决定成败的不是包体积，而是**多开存储隔离、不可信内容沙箱、整站全解析兼容**——这三项 Electron 都有成熟一等公民机制（`session partition`、sandbox + contextIsolation、自带固定版 Chromium），且与本机现有 Node 24 工具链完全吻合，LAN 协议（mDNS+TCP NDJSON）可纯 JS 实现并在本机单测。代价是安装包约 115–160MB 量级、内存占用高、需跟随 Chromium 安全更新节奏——可接受，且有明确降级路径（见 §7）。

次选 Tauri 2：包体小一个数量级、安全模型优秀，但「壳 UI + 内嵌手机预览 + 每配置隔离存储」这一核心形态在 Tauri 上仍有硬伤（子 WebView 多视图仍是 unstable 特性；每 WebView 隔离 profile 是 2026-11-28 才发布的 2.13 新功能且 macOS 需 14+），加上本机无 Rust 工具链、调试全靠 CI 往返，第五版交付风险明显更高。**保留为降级/二期重评选项，并设触发条件（§7.3）。**

## 1. 候选与关键事实（2026-12-25 快照）

| 候选 | 当前版本（检索时） | 许可证 | 内核 | 后端语言 | 空应用包体量级 |
|---|---|---|---|---|---|
| Electron | 45.8.2（2026-12-18，Chromium 156 + Node 24） | MIT | 自带 Chromium（双平台同版） | Node.js | 官方口径「多数应用 >100MB」；45.6.1 运行时 zip 约 macOS 121MB / Windows 159MB |
| Tauri | 2.13.1（2026-12-12） | MIT 或 Apache-2.0 双选 | 系统 WebView：macOS WKWebView / Windows WebView2 | Rust | 官方称最小可 <600KB；公开基准空应用约 3–5MB |
| NW.js | 0.121.0（2026-11-28，Chromium 158 + Node 26） | MIT | 自带 Chromium | Node.js（页面上下文） | 自带 Chromium+Node，数十至上百 MB |
| Wails | v3.0.0（2026-10-26 转正，v2 仍维护） | MIT | 系统 WebView（同 Tauri） | Go（v3 需 Go 1.26+） | 官方称约 10–15MB 二进制 |
| 原生双写 | Swift/AppKit+WKWebView（Mac）+ WinUI 3+WebView2（Win） | 系统框架，无框架许可证问题 | WKWebView / WebView2 | Swift + C# 双份 | 最小（数 MB 级） |

许可证结论：五个候选全部与星坞 MIT 兼容（Tauri 选 MIT 一侧即可）；真正的许可证风险不在框架，而在后续引入的每个 npm/crate/Go 依赖，须逐个核并写入 THIRD_PARTY_NOTICES，沿用现有仓库做法。

## 2. 对比表（按星坞需求逐项）

| 维度 | Electron | Tauri 2 | NW.js | Wails v3 | 原生双写 |
|---|---|---|---|---|---|
| **多开配置隔离**（cookie/localStorage/IndexedDB 按配置分开） | ★★★★★ `partition: persist:<profileId>` 一等公民，成熟多年 | ★★★☆ 2.13 新增 `profileIdentifier`（macOS 14+ 映射 WKWebsiteDataStore、Windows 映射 WebView2 命名 profile）；功能刚满月，旧 macOS 无隔离 | ★★☆ 靠 `<webview partition>` 等 Chromium 机制拼凑，文档与生态弱 | ★★ Windows 有 WebviewUserDataPath，macOS 无对应旋钮（社区 issue 实证），隔离要自己绕 | ★★★★☆ WKWebsiteDataStore(forIdentifier:)（macOS 14+）+ WebView2 profile/UDF，原生最正，但双写 |
| **不可信 HTML 隔离**（导入的页面绝不能碰文件系统/Node/IPC） | ★★★★★ sandbox 默认开、contextIsolation 默认开、nodeIntegration 关、内容视图不挂 preload 或只挂极窄桥；官方安全清单成熟 | ★★★★☆ capability 默认拒绝、按窗口授权、远程内容默认无 API；但 Rust 侧无沙箱，命令写错即全权限 | ★★ Node frame 模型：页面默认可 require，靠 nwdisable/nwfaketop 逐帧关，漏一处即 RCE 级事故 | ★★★ 方法白名单+按窗口权限；但 v3 刚转正，桥暴露面有已知限制公告，历史包袱需逐条核 | ★★★★☆ 系统 WebView 天然无 Node，桥面自己定；风险在双份实现不一致 |
| **整站全解析兼容**（相对路径/fetch/媒体/弹窗/上传下载） | ★★★★★ 双平台同一 Chromium，用户 HTML 在 Mac/Win 行为一致；DevTools 设备模拟对「手机预览」是现成能力 | ★★★ Mac 是 WebKit、Win 是 Chromium，同一 HTML 双平台行为可分叉，排障矩阵翻倍；但 Mac 与 iPhone WKWebView 同源是加分 | ★★★★ Chromium 一致，但 API/打包生态老旧 | ★★★ 同 Tauri 的内核分叉问题 | ★★★ 同上，且双份排障 |
| **壳 UI + 内嵌预览形态**（悬窗/dock + 手机框预览同窗） | ★★★★★ WebContentsView 任意拼版，预览区尺寸/缩放/userAgent 可控 | ★★☆ 单窗口多子 WebView 仍在 `unstable` feature 后；主流做法是多窗口拼凑或 iframe（iframe 会共享壳的存储，破坏隔离） | ★★★ iframe/webview 可拼，但隔离弱 | ★★★ v3 多窗口一等公民，但同窗内嵌视图与 profile 隔离仍缺位 | ★★★★ 原生视图拼版自由，但双份 UI 代码 |
| **mDNS + TCP NDJSON**（`_stardock._tcp`、TXT v/room/host、4 位码、256KB/行） | ★★★★ Node `net` 做 TCP 轻而易举；mDNS 用纯 JS `bonjour-service`（MIT，publish/find 现成）；风险见 §7.2 | ★★★★ Rust `mdns-sd`（MIT/Apache-2.0，0.23.1，支持 Win/Mac/Linux，作者自称 beta）+ tokio TCP；但本机无 Rust，调试靠 CI | ★★★★ 同 Electron 的 Node 生态，但页面上下文混杂更易写错边界 | ★★★★☆ Go `net` + zeroconf 系纯 Go 库（grandcat/zeroconf 及其 fork，许可证需逐个核——检索显示 GitHub 识别为 NOASSERTION，**用前必须人工核 LICENSE**）；本机无 Go | ★★★ Mac 用 NWBrowser/NWListener（与 iOS 同 API）极佳；Windows 需 DnsService* API 或自带 mDNS 实现，双份 |
| **本机开发/测试**（Linux + Node 24） | ★★★★★ 主进程逻辑、LAN 协议、导入解包全部本机可跑可单测；只有最终 DMG/EXE 去 CI | ★★ 前端可本机，Rust 后端本机编不了（无工具链），每次改后端等 CI | ★★★★ Node 可本机，但打包工具链弱 | ★★ Go 后端本机编不了 | ★ 两边都编不了，纯靠 CI 往返 |
| **CI 出 DMG/EXE** | ★★★★★ electron-builder（MIT）：macos runner 出 DMG（arm64/x64/universal）、windows runner 出 NSIS EXE，签名/公证钩子齐全 | ★★★★☆ tauri-action 官方维护，universal DMG + NSIS EXE 成熟 | ★★ 无主流一站式打包器，DMG/NSIS/签名基本自拼 | ★★★ v3 `wails3 package` 出 NSIS/DMG，工具年轻 | ★★★ 两条独立流水线（xcodebuild / dotnet+MSIX 或 NSIS），维护双倍 |
| **包体积/内存** | ★★ >100MB 级；每渲染进程一份 Chromium 内存 | ★★★★★ MB 级；但 Windows 上 WebView2 本就是 Chromium 进程，内存优势在 Windows 上并不明显（公开基准甚至略高于 Electron） | ★★ 同 Electron 量级 | ★★★★ 10–15MB 级 | ★★★★★ 最小 |
| **维护成本/节奏** | ★★★★ 生态最大、招人/查资料最易；代价：约每 8 周一个大版本、只支持最近 3 个大版本，须季度级跟进升级吃 Chromium 安全修复 | ★★★★ 活跃、文档好；Rust 学习/审查成本对当前团队最高，2.13 的 profile 功能太新 | ★★ 核心团队极小、长期 0.x、打包/更新工具稀缺 | ★★☆ v3 刚转正即大改 API，生态与资料远少于 Tauri/Electron | ★ 双代码库、双排障、双发版，长期成本最高 |
| **自动更新**（可选） | electron-updater 成熟（macOS 更新要求签名） | 官方 updater 插件，强制更新签名 | 基本自理 | v3 新增内置 updater，年轻 | Sparkle（Mac）+ 自理（Win） |

## 3. 专家研讨（五席位）

> 席位为专家角色研讨，非真人专家。各自独立陈述后投票。

**架构席 → Electron。** 星坞的形态是「可信壳 + 多个不可信内容视图 + 每视图独立存储」。Electron 的 partition + WebContentsView 是为这个形态量身定做的；Tauri 要实现同形态必须踩 unstable 子 WebView 或多窗口拼凑，架构风险前置。LAN 核心应写成与框架无关的纯 TS 模块（协议状态机、NDJSON 编解码、限流），Electron 主进程只是宿主——这样将来真要迁 Tauri，核心资产可平移。

**性能席 → Tauri（异议保留）。** 150MB 级安装包对一个「空壳」观感差，下载与更新成本真实存在；Tauri/Wails 的 MB 级包体更配星坞的轻量品牌。但承认：Windows 上 WebView2 内存并不省，性能差距主要在包体与 Mac 内存；且性能不能以多开隔离打折为代价。若 Electron 中选，要求：按需创建内容视图、闲置配置挂起/销毁渲染进程、asar + 依赖瘦身、启动懒加载 LAN 模块，把内存与冷启动压到可测指标内。

**兼容席 → Electron。** 用户导入的 HTML 是未知兼容矩阵：同一整站在 Mac WebKit 与 Windows Chromium 上行为分叉，等于每个 bug 报两次、修两次；Electron 双平台同内核把矩阵砍半。手机预览本质是「模拟」，Chromium DevTools 的设备尺寸/UA/触摸模拟是现成且最强的；同时必须诚实标注：预览是 Chromium 模拟，不是 iPhone WKWebView 真机效果（见 §6 口径）。Tauri 在 Mac 上与 iOS 同 WebKit 是真优势，但救不了 Windows 侧分叉。

**安全席 → Tauri（异议保留）。** Tauri capability 默认拒绝 + 无 Node 运行时，攻击面先天更小；Electron 的历史事故多源于 nodeIntegration/contextIsolation 配置错误。**但**安全席确认：Electron 按 §5 硬化清单落地（sandbox、contextIsolation、内容视图零通用 IPC、StarDockLAN 极窄桥、sender 校验、自定义协议路径穿越防护）后，风险可降至可接受；且自带 Chromium 意味着安全修复节奏掌握在自己手里（代价是必须跟进升级）。NW.js 的 Node frame 模型对「运行陌生 HTML」是结构性不合格，直接排除。另：LAN v1 明文 + 4 位码的既有边界不变，桌面版 UI 必须沿用协议 §7 的试验性标注，不得暗示加密。

**维护席 → Electron。** 当前团队工具链是 Node 24 + GitHub Actions；Electron 是唯一能让 LAN 协议、导入、多开逻辑全部在本机开发单测、CI 只做打包的方案。Tauri/Wails/原生都意味着后端代码本机编不了、调试靠 CI 往返，迭代速度与排障质量都会打折。Electron 的维护税是季度升级大版本，须写进发版纪律（§7.1），不能像现在 iOS/Android 那样长期不升框架。

### 投票与加权评分

投票：**Electron 3（架构/兼容/维护） : Tauri 2（性能/安全）**，NW.js、Wails、原生双写 0 票。

加权评分（权重按第五版成败因素定，满分 100）：

| 指标（权重） | Electron | Tauri | NW.js | Wails | 原生双写 |
|---|---|---|---|---|---|
| 多开隔离+不可信内容沙箱（20） | 20 | 14 | 10 | 8 | 20 |
| 整站兼容+手机预览（20） | 20 | 12 | 18 | 12 | 14 |
| LAN mDNS+TCP 实现（15） | 12 | 12 | 12 | 13.5 | 12 |
| 本机工具链+CI 交付（15） | 15 | 7.5 | 10.5 | 7.5 | 3 |
| 包体积/性能（10） | 4 | 10 | 4 | 9 | 10 |
| 安全模型（10） | 8 | 9 | 4 | 6 | 9 |
| 维护生态（10） | 8 | 7 | 4 | 5 | 3 |
| **总分** | **87** | **71.5** | **62.5** | **61** | **71** |

## 4. 推荐方案（Electron）落地要点

仅定方向与边界，不写代码：

1. **进程划分**：主进程（Node）独占文件系统、导入解包、LAN（mDNS 发布/浏览、TCP host/peer、中继、心跳、配对码限流）；壳 UI 窗口为可信渲染进程，经 preload 暴露窄 IPC；每个多开配置的内容视图为独立 `WebContentsView`，`partition: persist:stardock-<profileUUID>`，与壳、与其他配置存储全隔离，删配置即清该 partition 数据。
2. **不可信内容硬化（硬性）**：内容视图 `sandbox: true`、`contextIsolation: true`、`nodeIntegration: false`、`webSecurity: true`；不挂通用 preload——`window.StarDockLAN` 由专用极窄桥注入（仅 send/broadcast/onMessage/peers/state，逐调用校验 sender 视图与所属配置，data 做 JSON 可序列化与 256KB 上限校验）；导航/新窗口/权限请求（相机/麦克风/定位/通知）默认拦截并按配置授权；外部链接交系统浏览器。
3. **整站服务**：导入 HTML/ZIP 沿用移动端语义（找 index.html、GBK 文件名、staging+回滚、路径穿越防护）；内容经自定义协议（如 `stardock-site://<profile>/<site>/...`）从配置目录供文件，保证相对路径/localStorage/fetch 语义稳定，不用 `file://` 直开。
4. **手机预览**：内容视图按目标机型逻辑尺寸布局 + 缩放适配窗口，注入移动 UA 与 viewport 处理，触摸模拟可选；UI 明示「Chromium 模拟预览，非 iPhone 真机效果」。
5. **LAN**：mDNS 用 `bonjour-service`（MIT）发布/浏览 `_stardock._tcp`，TXT 仅 `v=1/room/host`；TCP 用 Node `net`，NDJSON 按行缓冲、单行 ≤256KB、hello 5 秒超时、ping/pong 心跳、配对码失败限流冷却——全部按 `docs/lan-protocol.md` §3–§7 实现，核心逻辑抽纯 TS 模块并写协议单测（与 iOS/Android 互通为验收门：桌面建房手机加入、手机建房桌面加入各跑通示例 `examples/lan-party.html`）。
6. **双语**：中文默认 + English 跟随系统、其他语言回退中文，与移动端一致；所有系统弹窗文案（防火墙、Gatekeeper、SmartScreen 说明）双语齐备。
7. **CI**：GitHub Actions 矩阵——`macos-latest` 出 DMG（建议 arm64 + x64 分开两个 DMG，避免 universal 把本就大的包再翻倍；或按用户构成只先出 arm64 并明示），`windows-latest` 出 NSIS EXE（x64 先行，arm64 后置）；electron-builder 配置签名钩子但**无证书时也能出未签名包**（见 §6）；每版附 SHA-256 校验文件。

## 5. 被否方案的否决理由（留档）

- **Tauri**：不是不好，是时机与形态不合——子 WebView unstable、profile 隔离功能 2026-11-28 才发布且 macOS 14+ 才有、Rust 本机无工具链。设重评触发条件（§7.3），不关门。
- **NW.js**：Node frame 安全模型与「运行陌生 HTML」结构性冲突；打包/签名/更新生态弱；核心团队极小。排除。
- **Wails v3**：Go 写 LAN 很舒服，但 macOS 无 profile 隔离旋钮（多开是星坞核心功能）、v3 刚转正 API 大改、生态薄、本机无 Go。排除（若将来 macOS 隔离补齐可重评）。
- **原生双写**：体验上限最高，但双代码库 + 本机双平台都编不了，对当前团队是交付灾难。排除；仅当星坞桌面版成为主力产品且有人力投入时重议。

## 6. 签名/公证现实与标注口径

**框架不决定签名成本，五条路线签名现实完全相同：**

- **macOS**：无免费路线。Developer ID 签名 + Apple 公证需要 Apple Developer Program（**99 美元/年**）；免费 Apple ID 的开发证书不能用于公证分发。未签名/未公证的 DMG：macOS 15 Sequoia 起右键→打开的绕过已被 Apple 移除，用户须到「系统设置 → 隐私与安全性 → 仍要打开」手动放行，且每次换新版可能再拦。注意：现有 iOS 自签用的 p12 证书**不等于** Developer ID Application 证书，不能假设可复用，须先核证书类型（只核类型，不索要密码/私钥）。
- **Windows**：未签名 EXE 会触发 SmartScreen「Windows 已保护你的电脑」，用户点「更多信息 → 仍要运行」可装。签名路线三选一：① **SignPath Foundation 免费开源计划**——其资格要求 OSI 开源许可证；星坞现为源码开放的非商业许可（PolyForm Noncommercial，非 OSI 开源），**大概率不符合该计划资格，此路基本不通**（除非日后改回 OSI 许可证再评估）；② 传统 OV 证书（微软文档口径约 150–300 美元/年，价格随 CA 浮动，且密钥须放硬件 token 或云 HSM，CI 接入更麻烦）；③ Microsoft Artifact Signing 约 9.99 美元/月，但**个人开发者仅限美国/加拿大**，若维护者不在美加则此路不通（组织资格地区亦有限）。
- **自动更新与签名绑定**：macOS 自动更新要求签名；未签名阶段不要承诺自动更新，改为应用内提示新版 + 跳转下载页。

**标注口径（硬性，README/Release/官网下载区三处一致，中英双语）：**

- 未签名阶段必须明示，禁止用「已签名/安全认证/官方认证」等含糊词。推荐文案：
  - 中文：「⚠️ 电脑版为未签名构建（macOS 未经 Apple 公证、Windows 未经代码签名），首次打开时系统会弹出安全提示，属正常现象。macOS 请到『系统设置 → 隐私与安全性』点『仍要打开』；Windows 请点『更多信息 → 仍要运行』。请只从本仓库 Releases 下载，并核对 SHA-256 校验值。」
  - English: "⚠️ Desktop builds are unsigned (not notarized by Apple on macOS, not code-signed on Windows), so your OS will show a security prompt on first launch. On macOS, allow it via System Settings → Privacy & Security → Open Anyway; on Windows, choose More info → Run anyway. Download only from this repository's Releases and verify the SHA-256 checksum."
- 若 Windows 经 SignPath 签名：发布者显示 SignPath Foundation，须按其要求标注 "Free code signing provided by SignPath.io, certificate by SignPath Foundation"，且不得宣称证书属于星坞项目本身；macOS 仍未公证时继续保留 macOS 未签名标注，两平台状态分开写，不合并成一句「已签名」。
- 不在官方文档里教用户用终端命令清除 quarantine 标记或全局关闭 Gatekeeper/SmartScreen；只给系统设置内的正规放行路径 + 校验值核对。
- LAN 试验性标注沿用协议口径：「试验性 · 局域网明文传输，请勿发送敏感信息」，桌面版建房界面与下载页均须出现；首次建房前预告系统防火墙弹窗（Windows 另提示网络类型选「专用」否则 mDNS/入站可能被拦）。

## 7. 风险与降级

### 7.1 Electron 自身风险
- **包体/内存观感**：>100MB 空壳易被吐槽。降级动作：依赖瘦身、内容视图按需创建与挂起、闲置配置释放渲染进程；下载页诚实标注包大小与原因（自带 Chromium 保证整站兼容），不藏。
- **升级纪律**：Electron 约 8 周一个大版本、仅支持最近 3 个；自带 Chromium 的安全修复靠自己发版。定死节奏：每季度至少升一次大版本并回归多开/LAN/导入三条主线；若连续两季跟不上，视为维护红灯，触发 §7.3 重评。
- **配置错误即安全事故**：硬化清单（§4.2）做成发版前自动检查（断言 webPreferences、preload 暴露面、IPC sender 校验），不靠人工记忆。

### 7.2 LAN 桌面特有风险
- **mDNS 与系统响应者冲突/多网卡**：纯 JS mDNS 在 macOS 上与系统 Bonjour 并存、Windows 多网卡/虚拟网卡（VPN、Docker、虚拟机）下发布/浏览可能选错接口。降级：发布时绑定具体局域网接口、浏览结果按地址去重并过滤虚拟网卡段；UI 给排障提示（同一 Wi-Fi、避开访客网络/AP 隔离、Windows 网络类型设为专用、防火墙放行）。
- **防火墙首弹**：Windows 首次监听弹防火墙授权、macOS 本地网络权限弹窗，文案须提前预告（协议 §10 已有要求）；用户点了拒绝时 UI 要能检测并给出手动放行指引，而不是静默搜不到房间。
- **发现失败兜底**：协议已预留 v1.x 手动输 IP:端口——桌面版 UI 预留入口位置，发现连续失败时引导手动连接（握手语义不变），不因组播被拦整功能报废。

### 7.3 降级/迁移触发条件（满足任一即重评 Tauri）
1. Tauri 子 WebView 多视图脱离 unstable 且 `profileIdentifier` 经至少两个大版本稳定、macOS 最低版本要求可接受；
2. 用户对包体积的负反馈成为主要差评来源，或下载转化数据证明包体是瓶颈；
3. Electron 升级纪律连续两季失守（§7.1）。
迁移成本控制：LAN 核心、导入解包、多开数据模型保持框架无关的纯 TS；壳 UI 不用 Electron 专有 API 写死。满足触发条件时先做 Tauri 技术尖峰（spike）验证多开隔离+内嵌预览+LAN 互通三件事，再决定是否迁移，不直接重写。

### 7.4 立项前验证门（spike 清单，先于正式开发）
1. 双配置 partition 隔离实测（cookie/localStorage/IndexedDB 互不可见，删配置清数据）；
2. LAN 互通四向实测（桌面建房↔iOS/Android 加入、手机建房↔桌面加入，含配对码错误限流、心跳掉线、256KB 上限）；
3. ZIP 整站导入 + 自定义协议全解析（相对路径/fetch/媒体/弹窗）；
4. 手机预览尺寸/UA/viewport 模拟与标注；
5. CI 未签名 DMG/EXE 在真实 Mac/Windows 上的首次打开全流程（Gatekeeper/SmartScreen/防火墙弹窗文案对照 §6）；
6. SignPath Foundation 申请提交（与开发并行，审批周期不卡发版）。

## 8. 来源（检索于 2026-12-25）

- Tauri vs Electron 版本/许可证/包体/签名成本交叉核对：https://zeroraised.com/blog/tauri-vs-electron-for-indie-developers ；https://licenseseat.com/tauri-vs-electron ；https://www.pkgpulse.com/guides/electron-vs-tauri-2026
- Electron 45.8.2 与 MIT：https://www.pkgpulse.com/packages/electron ；partition/sandbox/contextIsolation 官方文档镜像：https://az.electronjs.org/docs/latest/api/structures/web-preferences
- Tauri 2.13 profileIdentifier 发布说明：https://tauri.app/release/tauri/v2.13.0/ ；WebviewBuilder 文档：https://docs.rs/tauri/2.13.0/tauri/webview/struct.WebviewBuilder.html ；子 WebView unstable 与隔离可行性：https://github.com/TED-H-com/multi-ai-chat-desktop/blob/HEAD/docs/study/tauri-feasibility.md
- NW.js 版本/许可证：https://github.com/nwjs/nw.js/blob/HEAD/README.md ；安全模型：https://docs.nwjs.io/For%20Users/Advanced/Security%20in%20NW.js/
- Wails v3 转正/许可证/包体：https://www.opensourcedrop.com/tools/wailsapp/wails ；https://techloghub.com/open-source/wails ；macOS 无 WebView 存储隔离旋钮的社区实证：https://github.com/omarahm3/yanta/issues/281
- mDNS 库：Rust mdns-sd（MIT/Apache-2.0）https://crates.io/crates/mdns-sd ；Node bonjour-service（MIT）https://socket.dev/npm/package/@julusian/bonjour-service ；Go zeroconf https://github.com/grandcat/zeroconf
- 打包：electron-builder（MIT，DMG/NSIS）https://github.com/electron-userland/electron-builder ；tauri-action 出 universal DMG + NSIS 与公证流程：https://www.ytyng.com/en/blog/tauri-github-actions-macos-sign-notarize
- 签名现实：macOS Sequoia 起右键绕过移除 https://tabulasql.com/articles/open-unsigned-mysql-gui-gatekeeper ；Windows 签名选项与价格/地区限制（微软文档）https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options ；Artifact Signing 个人仅限美加 https://licenseseat.com/azure-trusted-signing ；SignPath 免费开源计划资格与流程 https://github.com/oldkrab/openaide/blob/HEAD/docs/research/signpath-windows-onboarding-2026-08-31.md
- WKWebsiteDataStore profile API（macOS 14+）：https://webkit.org/blog/14423/building-profiles-with-new-webkit-api/
- 本仓库协议与现状：`docs/lan-protocol.md`、`README.md`、`LICENSE`（MIT）
