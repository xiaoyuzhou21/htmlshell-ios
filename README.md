<div align="center">

<img src="assets/hero.png" alt="星坞 StarDock — 奶油黄折纸星与薄荷围巾，停靠在液态玻璃悬窗上，深蓝底" width="100%">

# 星坞 StarDock

**给你的 HTML，在手机上一个停靠的坞。**
在 iPhone 与 Android 上运行本地 HTML 的源码开放（source-available，非商业许可）空壳 App（自用免费，商用需作者书面授权） —— 不用电脑、不用重新打包，App 内导入即可打开。

[简体中文](README.md) · [English](README.en.md)

[![License: PolyForm Noncommercial](https://img.shields.io/github/license/xiaoyuzhou21/htmlshell-ios?style=flat-square&color=0b2a4a)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/xiaoyuzhou21/htmlshell-ios?style=flat-square&color=0b2a4a)](https://github.com/xiaoyuzhou21/htmlshell-ios/releases)
[![iOS 15+](https://img.shields.io/badge/iOS-15%2B-0b2a4a?style=flat-square&logo=apple&logoColor=white)](#下载与安装)
[![Android 9+ · 实验版](https://img.shields.io/badge/Android-9%2B_%C2%B7_%E5%AE%9E%E9%AA%8C%E7%89%88-0b2a4a?style=flat-square&logo=android&logoColor=7fe3c3)](#下载与安装)
[![中文默认 · 中英双语](https://img.shields.io/badge/%E4%B8%AD%E6%96%87%E9%BB%98%E8%AE%A4-%E4%B8%AD%E8%8B%B1%E5%8F%8C%E8%AF%AD-0b2a4a?style=flat-square)](#功能)

</div>

> ⚠️ **Android 版为实验版 — 仅经模拟器轻度验证（及少量真机反馈），可能存在潜在问题。诚邀社区真机测试反馈。**
> 请按 [docs/testing-android.md](docs/testing-android.md) 的清单试一遍，通过
> [Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues) 反馈（机型 / Android 版本 / 问题描述）。

星坞默认是**空的**：壳里不预装任何网页，你的 HTML 全部在 **App 内导入**。
导入单个 `.html`，或整站 `.zip`（含 css / js / 图片），全解析直接打开 ——
就像给一颗星找了个坞，停靠下来就能发光。

## 功能

| | 功能 | 说明 |
| --- | --- | --- |
| 📥 | **App 内导入** | `.html` / `.htm` / `.zip` 整站 / 文件夹（iOS）/ 链接 / 剪贴板 / 粘贴代码；自动找 `index.html`，支持中文（GBK）文件名，路径穿越防护，导入失败不破坏原站点（staging + 回滚） |
| 🧩 | **全解析** | 相对路径、localStorage、cookie、fetch、媒体播放、JS 弹窗、文件上传 / 下载、相机 / 麦克风 / 定位权限，整站尽量按原样运行（受平台 WebView 能力与权限声明约束，个别浏览器专有 API 可能不可用） |
| 🗂️ | **App 内多开，单独存储** | 一个 App 内新建 / 切换 / 重命名 / 删除配置，每配置文件与网页数据按配置分开存储、互不串（隔离强度取决于平台 WebView 的存储分区实现） |
| 🫧 | **液态玻璃悬窗** | 原生按键（返回 / 前进 / 刷新 / 主页 / 导入 / 多开 / 设置），返回与主页退出保留已落盘数据（崩溃/系统回收时未落盘状态仍可能丢失，建议重要数据用完整备份），挂起页面有快照预览卡片可恢复；自动隐藏 / 常显 / 完全隐藏三模式，可拖动换边并记住位置，尽量不挡内容；液态玻璃口径：iOS 26+ 为系统 UIGlassEffect 真折射材质，旧 iOS、Android 与桌面为近似实现（桌面含 SVG 位移折射，但非系统材质） |
| 📱 | **屏幕适配** | 灵动岛/刘海/挖孔避让；安全区 / 全屏沉浸 / 全屏+状态栏三模式自由选择；四边边距微调实时预览，按配置独立保存；折叠屏/平板初步适配（见 [docs/screen-fit](docs/screen-fit/屏幕适配规范.md)） |
| 🌐 | **局域网联机（试验性）** | 同一 Wi-Fi 下建房/加入（4 位配对码），多设备同步状态、联机小游戏消息通道；页面可用 `window.StarDockLAN` API，示例见 [examples/lan-party.html](examples/lan-party.html)，协议见 [docs/lan-protocol.md](docs/lan-protocol.md)。⚠️ LAN v2 加密联机（试验性）：扫码加入为加密已验证、手动 4 位码为加密未验证、旧端明文互通并明确标注，房主可开「仅加密」；勿在公共 Wi-Fi 传敏感数据 |
| 🛍️ | **星坞精选（App 内）** | 三端 App 内逛精选库、搜索筛选、一键导入（镜像兜底、SHA256 校验、权限确认）；官方精选包加密+水印溯源，普通包不设限 |
| 💻 | **电脑版** | Mac DMG + Windows EXE + Linux AppImage/deb（实验性开发版，未真机验证，面向开发工具链/MCP/CLI/预览调试）：导入/多开/挂起预览与手机端对齐，另有模拟手机界面（灵动岛/刘海/挖孔、多尺寸并排、横竖屏）、文件变化自动刷新、控制台、截图导出，并可与手机同 Wi-Fi 局域网组网（试验性）。未签名，打开方法见[电脑版使用说明](docs/desktop-guide.zh-CN.md) |
| 🌏 | **中英双语界面** | 简体中文（默认）+ English，跟随系统语言；系统为其他语言时回退中文 |
| ✍️ | **自签友好** | iOS 发布未签名 IPA，用你自己的证书或免费 Apple ID 自签安装（见下方指引）；Android 为正式签名 APK，可直接安装（旧 debug 签名版需卸载重装一次） |

## 界面展示

> 以下为**真实运行渲染图**，非设计稿：电脑版为 Electron 应用实际运行截图，PWA 与示例为浏览器实际渲染（手机尺寸模拟渲染）；不冒充手机真机截图，手机端界面以 App 内为准。

<div align="center">

| 电脑版主页（桌面实拍） | PWA 轻量版（浏览器实拍） | 示例小游戏（模拟渲染） |
| --- | --- | --- |
| <img src="assets/shot-desktop-home.png" alt="电脑版实际运行截图：导入与多开配置" width="420"> | <img src="assets/shot-pwa.png" alt="PWA 轻量版浏览器实际渲染" width="200"> | <img src="assets/shot-example-mobile.png" alt="示例小游戏手机尺寸模拟渲染" width="200"> |

| 安装页（浏览器实拍） |
| --- |
| <img src="assets/shot-install.png" alt="GitHub Pages 安装页浏览器实际渲染" width="640"> |

</div>

## 下载与安装

**最省事：[安装页](https://xiaoyuzhou21.github.io/htmlshell-ios/)** — 一键添加
SideStore/AltStore 源、复制源地址、下载 Android/电脑版、打开 PWA 轻量版。

iOS 自签源（SideStore / AltStore / Feather / KSign 均可添加，发新版自动更新）：

```
https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json
```

国内镜像备用：`https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json`；
精选目录镜像：`https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/catalog.json`。
国内用户先看极简指南 [docs/china-guide.md](docs/china-guide.md)（不用梯子怎么装/更新/下精选/分享）；
GitHub 在国内可能不稳定，镜像与下载加速说明见 [docs/china-access.md](docs/china-access.md)（国内实际速度未经实测，不保证）；
不想自签可用 [PWA 轻量版](https://xiaoyuzhou21.github.io/htmlshell-ios/pwa/)。
分发渠道与 Android 正式签名注意事项见 [docs/distribution.md](docs/distribution.md)。

到 [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases) 下载最新版（当前 **iOS 3.25.2 / Android 1.23.2 / 电脑版 1.17.2**，对应 Release `v3.25.2`）：

| 平台 | 系统要求 | 安装包 | 安装方式 |
| --- | --- | --- | --- |
| iOS | iOS 15+ | 未签名 IPA | 需自签，见下方与[自签指南](docs/signing-guide.zh-CN.md) |
| Android | Android 9+（API 28+） | 正式签名 APK | 可直接安装。**实验版，仅经模拟器轻度验证，邀请社区真机测试** |
| macOS | macOS 11+（Apple Silicon） | 未签名未公证 DMG | 见[电脑版使用说明](docs/desktop-guide.zh-CN.md)，首次打开需在系统设置「仍要打开」 |
| Windows | Windows 10+ 64 位 | 未签名 EXE（安装版/便携版） | SmartScreen 点「更多信息→仍要运行」，见[电脑版使用说明](docs/desktop-guide.zh-CN.md) |
| Linux | x86_64（glibc 发行版） | AppImage / deb（**实验性开发版，未真机验证**） | 面向开发：预览调试 + MCP/CLI 工具链；版本号与下载以正式发版的 Release 页为准，见[电脑版使用说明](docs/desktop-guide.zh-CN.md#linux开发版实验性未真机验证) |

升级覆盖安装即保留原有配置与数据（Bundle / 包名不变）。

### iOS：未签名 IPA 怎么自签

iOS 只允许安装带签名的 App，而签名绑定的是**你自己的**证书或 Apple ID，
无法随源码开放项目分发，所以本项目和绝大多数公开源码的 iOS 项目一样只发未签名 IPA。
推荐的开源自签工具：

- **[Feather](https://github.com/claration/Feather)**（GPL-3.0）— 已有
  `.p12` + `.mobileprovision` 证书：手机端直接签。
- **[SideStore](https://github.com/SideStore/SideStore)**（AGPL-3.0）— 只有
  免费 Apple ID：首次电脑配对，之后手机端自动续签。
- **[KSign](https://github.com/Nyasami/Ksign)**（GPL-3.0）— 基于 Feather，
  操作习惯接近 ESign。

三条路线的逐步操作、限制与常见报错：
**[docs/signing-guide.zh-CN.md](docs/signing-guide.zh-CN.md)**。
证书密码不要发给任何人，本项目也不会向你索要证书、密码或令牌。

### Android：实验版说明

Android 版与 iOS 版功能对齐，但**仅经模拟器轻度验证（及少量真机反馈），
可能存在潜在问题**。欢迎按
[docs/testing-android.md](docs/testing-android.md) 逐项测试，
并通过 [Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)
反馈机型、Android 版本与出问题步骤。

## 从源码构建

- **iOS**（Linux，无需 Xcode）：clang + `ld64.lld` + theos 风格 iPhoneOS SDK，
  见 [ios/README.md](ios/README.md)；CI 在 Ubuntu 上构建未签名 IPA。
- **Android**（无需 Android Studio / Gradle）：JDK 17 + Android SDK 34，
  `aapt2 + javac + d8 + zipalign + apksigner`，见
  [android/README.md](android/README.md)；CI 自动构建正式签名 release APK（密钥经 GitHub Secrets 注入，不进仓库）。

## 仓库结构

```
desktop/   电脑版源码（Electron，Mac DMG / Windows EXE / Linux AppImage+deb 实验性开发版）
ios/       iOS 源码（Objective-C，WKWebView）
android/   Android 源码（Java，WebView）— 实验版
docs/      自签指南（中英）、Android 社区测试清单
assets/    README 头图、社交预览与真实运行渲染图
```

## AI 助手 Skill（手机端 + 电脑端）

- **手机端**：让 AI 在手机上帮你快速写 HTML、调试、打包 `.stardock`，
  再通过分享/打开方式/App 内导入直接进星坞验收。见
  [skills/stardock-mobile/SKILL.md](skills/stardock-mobile/SKILL.md)。
- **电脑端**：安装放行、导入运行、手机界面模拟、局域网联机开发与排障。
  见 [skills/stardock-desktop/SKILL.md](skills/stardock-desktop/SKILL.md)。

**最便捷：一句话安装**——安装页 https://xiaoyuzhou21.github.io/htmlshell-ios/#skill
点「复制安装指令」，粘贴发给你的 AI 即装；也可扫码直达、下载单文件包
[stardock-mobile.stardock-skill](skills/stardock-mobile.stardock-skill) /
[stardock-desktop.stardock-skill](skills/stardock-desktop.stardock-skill) 分享导入，
或在星坞 App 内 Skill 中心一键复制/分享。全部方式见 [docs/skill-import.md](docs/skill-import.md)。

## 快速导入与连接方式

分享/打开方式、App 内导入、链接/剪贴板/粘贴代码、扫码与深链
（未落地如实标注）、主屏幕快捷方式直达配置、USB 兜底，以及局域网联机的
mDNS 自动发现、手动 IP、热点直连与失败自动降级决策树，见
[docs/quick-import.md](docs/quick-import.md)。

**电脑开发 → 手机直接导入一条龙（试验性）**：电脑版点「发送到手机」
选项目自动打包，同 Wi-Fi 发现手机一键推送（或扫码导入），手机确认后
立即打开；文件变化可热同步刷新。记住上次设备，点一下完成。
详见 [docs/dev-to-phone.md](docs/dev-to-phone.md)。

## 参与贡献

欢迎提 bug、Android 测试反馈和 PR，见 [CONTRIBUTING.md](CONTRIBUTING.md)。
中英文均可。请勿提交证书、密码或令牌。

## .stardock 包格式

星坞应用包格式定版：ZIP + `manifest.json`（名称、图标、入口、
权限声明、联机标记），导入前显示图标与权限确认，未声明权限
默认拒绝。规范见 [docs/stardock-package.md](docs/stardock-package.md)，
示例包 [examples/stardock-hello.stardock](examples/stardock-hello.stardock)，
打包工具 [tools/pack-stardock](tools/pack-stardock)。
HTML 与 `.stardock` 本质一样、照常不限制，App 内分享默认打包成
`.stardock` 并写入可溯源信息（作者、来源、分享者、时间与内容哈希，
导入确认可查看、哈希不一致会警告），只有官方精选上架才要求 `.stardock`。

## 星坞精选游戏库

精选游戏与内容包收集仓库：[xiaoyuzhou21/stardock-games](https://github.com/xiaoyuzhou21/stardock-games)，
三端 App 内「星坞精选」页可直接逛、搜、一键导入（镜像优先、哈希校验、权限确认）；在线展示页 https://xiaoyuzhou21.github.io/stardock-games/ 也可下载 `.stardock` 包一键导入，出于安全原因，公开上传与投稿审核通道已关闭展示，精选内容仅通过官方渠道发布；普通自用/分享包不加密不设限。官方精选包启用加密与水印溯源。

## 许可证与版权

Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock。**个人自用免费，
商业使用不行**：以 [PolyForm Noncommercial License 1.0.0](LICENSE)
发布；想商业使用需联系作者 xiaoyuzhou21 交涉取得书面授权，见
[docs/commercial-licensing.md](docs/commercial-licensing.md)。
此前 MIT 旧版本副本权利不追溯撤销。名称、图标与折纸星形象
保留权利，见 [COPYRIGHT.md](COPYRIGHT.md)。设计思路参考了
[WebSpace](https://github.com/theoden8/webspace_app)（MIT）等开源项目经验，
未抄录 GPL/AGPL 或无许可证项目的代码，见
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

本项目与 Apple、Google 无隶属关系。

<div align="center">

<img src="assets/icon-1024.png" alt="星坞 StarDock 图标：奶油黄折纸星 + 薄荷围巾 + 液态玻璃，深蓝底" width="96">

<sub>星坞 StarDock · 奶油黄折纸星 + 薄荷围巾 · 液态玻璃 · 深蓝底</sub>

</div>
