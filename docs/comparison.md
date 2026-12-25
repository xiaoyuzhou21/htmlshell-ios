# 星坞 StarDock 与同类方案对比

> 简体中文（默认）· [项目主页](https://github.com/xiaoyuzhou21/htmlshell-ios) · [快速上手](quickstart.md) · [常见问题](faq.md)
>
> *English summary: StarDock is a ready-made empty shell — import HTML/ZIP inside the app and run it, no build step. WebSpace organizes remote websites with privacy isolation; Capacitor is a developer framework for building store-ready native apps; Pake packages a website into a lightweight desktop app. Different jobs, not direct substitutes. Table below is honest about where StarDock loses.*

先说清定位，这几样东西**不是同一赛道**，硬比胜负没意义：

- **星坞 StarDock**：现成的空壳运行器。手机/电脑上导入本地 HTML/ZIP 直接跑，不打包、不构建。
- **[WebSpace](https://github.com/theoden8/webspace_app)**（MIT，Flutter）：把**远程网站/网页应用**收进隔离空间的容器，强项是每站 cookie 隔离、广告/追踪拦截、代理、用户脚本。星坞的设计思路参考过它的开源经验。
- **Capacitor**（Ionic，MIT）：开发者框架，在电脑上把 Web 应用构建成可上架的原生 App，插件生态调原生能力。
- **[Pake](https://github.com/tw93/pake)**（Tauri/Rust）：一条命令把**网站**打包成轻量桌面 App（macOS/Windows/Linux，安装包通常 <10MB）。
- **PWA「添加到主屏幕」**：浏览器原生能力，零安装，但受浏览器与系统策略限制。

## 对比表

| 维度 | 星坞 StarDock | WebSpace | Capacitor | Pake | PWA 添加主屏幕 |
| --- | --- | --- | --- | --- | --- |
| 一句话定位 | 本地 HTML 空壳运行器 | 远程网站隔离容器 | 构建原生 App 的开发框架 | 网站打包桌面 App 工具 | 浏览器离线/全屏形态 |
| 内容来源 | 本地 `.html` / 整站 `.zip` / 文件夹 / 链接 / 粘贴代码，App 内导入 | 远程网址 | 开发者工程的构建产物 | 网址（也可打包本地构建产物） | 远程网址（需站点支持） |
| 换内容要重新打包吗 | **不用**，导入即跑 | 不用，改网址即可 | 要，重新构建+签名+分发 | 要，重新打包 | 不用（站点更新即更新） |
| 需要电脑吗 | 不用（iOS 免费 ID 自签首次配对除外） | 不用 | 需要（构建环境，iOS 需 Mac/Xcode） | 需要（CLI 构建，或用其在线构建/现成包） | 不用 |
| 平台 | iOS 15+ / Android 9+（实验版）/ macOS / Windows | iOS / Android / macOS / Linux（无 Windows 版，见其 README） | iOS / Android / Web，桌面靠 Electron 等社区方案 | macOS / Windows / Linux（桌面） | 取决于浏览器与系统 |
| 安装门槛 | iOS 需自签；Android 正式签名 APK 直装；桌面未签名需放行 | 有 App Store / Google Play / F-Droid 等上架渠道（以其 README 为准） | 产物可正常上架分发 | 桌面安装包直接装 | 无安装 |
| 多开/隔离 | App 内多配置，文件与网页数据完全隔离 | 每站 cookie 隔离、多账号并行、空间分组 | 一个 App 一个应用（隔离靠自己实现） | 一个包一个站点 | 按站点隔离，程度随浏览器 |
| 隐私/拦截 | 本地运行、无账号；无广告拦截/代理/用户脚本 | 广告追踪拦截、ClearURLs、DNS 拦截、代理、用户脚本（其强项） | 靠插件与自己实现 | 基本无 | 靠浏览器 |
| 原生能力 | 悬窗按键、屏幕适配、挂起快照、局域网联机（试验性）；页面 API 见兼容性清单 | 容器级功能为主 | 插件生态最全（相机、推送、支付等），可写原生代码 | 桌面窗口级（图标、快捷键等） | 受浏览器 API 限制，iOS 上更严 |
| 局域网联机 | ✅ 试验性 LAN v2 加密分级（扫码已验证/手动码未验证/旧端明文标注）：同 Wi-Fi 建房/配对码/`window.StarDockLAN`，手机↔电脑互通 | ❌ | 需自己实现/找插件 | ❌ | 需自己搭服务 |
| 离线 | ✅ 本地文件天然离线 | 远程站点为主，缓存程度有限 | ✅ 打包资源离线 | 远程站点为主 | 需站点实现 Service Worker |
| 适合谁 | 有现成 HTML/小游戏/工具，想立刻在手机上跑、常换内容、不想打包 | 想把常用网站收进隔离容器、多账号、重隐私 | 要做正式产品上架、调原生能力、长期维护 | 想把常用网站变成桌面独立窗口 | 偶尔用、站点本身支持得好 |
| 明显短板（诚实标注） | iOS 自签门槛；Android 实验版真机覆盖不足；桌面未签名；无上架渠道；本地包 Service Worker/通知等 API 受限（见兼容性清单）；联机 LAN v2 加密分级仍为试验性（旧端明文） | 不是本地 HTML 运行器；无 Windows；本地整站导入不是其定位 | 上手与构建成本最高；每次改内容都要走构建分发 | 只做桌面；换站点要重新打包；不是移动端方案 | 能力与体验随浏览器；本地文件整站跑不了；存储可能被系统清理 |

> 表中他方信息依据各项目公开 README/文档整理（核查于 2026-12-25），版本演进后可能变化，以各项目官方页面为准。如有错误欢迎提 Issue 纠正，我们会改。

## 怎么选（一分钟版）

- **「我有个 HTML / 小游戏 / AI 生成的页面，想现在就在手机上打开」** → 星坞。导入即跑，多开隔离，挂起恢复；同 Wi-Fi 还能联机。
- **「我想把一堆网站收起来、多账号登录、挡追踪」** → WebSpace。
- **「我要做一个正式 App 上架、调相机推送支付、长期迭代」** → Capacitor（或原生开发）。星坞不是上架框架，不替代它。
- **「我想把某个网站变成电脑桌面上的独立 App」** → Pake。
- **「站点本身就是成熟 PWA，偶尔用用」** → 添加到主屏幕，零成本；跑本地整站或要多开隔离再考虑星坞。

## 星坞不做什么（边界）

- 不做通用浏览器（书签同步、广告拦截、代理、用户脚本不是目标）。
- 不做打包/上架工具链（不生成独立 IPA/APK/桌面包给你的页面）。
- 不提供云服务、账号与跨网联机；联机仅限局域网，LAN v2 加密分级（试验性，旧端明文标注）。
- 不出售证书，不提供签名服务。
