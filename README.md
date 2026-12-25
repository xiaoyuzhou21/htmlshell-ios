# 星坞 StarDock — 在 iPhone 和 Android 上运行本地 HTML

[简体中文](README.md) · [English](README.en.md)

开源**空壳 App**：在手机上运行你自己的本地 HTML。壳默认是空的，HTML 全部
在 **App 内导入**，不用电脑、不用重新打包。导入单个 `.html` 或整站 `.zip`
（含 css/js/图片），全解析直接打开。

> ⚠️ **Android 版为实验版 — 仅经模拟器轻度验证（及少量真机反馈），
> 可能存在潜在问题。诚邀社区真机测试反馈。**请按
> [docs/testing-android.md](docs/testing-android.md) 的清单试一遍，
> 通过 [Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)
> 反馈（机型 / Android 版本 / 问题描述）。

## 功能

- **App 内导入** — `.html` / `.htm` / `.zip` 整站 / 文件夹（iOS）/ 链接 /
  剪贴板 / 粘贴代码；自动找 `index.html`，支持中文（GBK）文件名，
  路径穿越防护，导入失败不破坏原站点。
- **全解析** — 相对路径、localStorage、cookie、fetch、媒体播放、JS 弹窗、
  文件上传/下载、相机/麦克风/定位权限。
- **App 内多开，单独存储** — 一个 App 内新建/切换/重命名/删除配置，
  每配置文件与网页数据完全隔离，互不串。
- **液态玻璃悬窗** — 原生按键（返回/前进/刷新/主页/导入/多开/设置），返回与主页退出不丢数据，
  自动隐藏/常显/完全隐藏三模式，可拖动换边并记住位置，不挡内容。
- **中英双语界面** — 简体中文 + English，跟随系统语言，其他语言回退中文。

## 下载

到 [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases) 下载最新版：

| 平台 | 文件 | 安装方式 |
| --- | --- | --- |
| iOS 15+ | `HTMLShell-3.1-unsigned.ipa` | 未签名，需自签，见[自签指南](docs/signing-guide.zh-CN.md) |
| Android 9+（API 28+） | `HTMLShell-android-1.0-debug.apk` | debug 签名可直接安装。**实验版，仅经模拟器轻度验证，邀请社区真机测试** |

### iOS：未签名 IPA 怎么自签

iOS 只允许安装带签名的 App，而签名绑定的是**你自己的**证书或 Apple ID，
无法随开源项目分发，所以本项目和绝大多数开源 iOS 项目一样只发未签名 IPA。
推荐的开源自签工具：

- **[Feather](https://github.com/claration/Feather)**（GPL-3.0）— 已有
  `.p12` + `.mobileprovision` 证书：手机端直接签。
- **[SideStore](https://github.com/SideStore/SideStore)**（AGPL-3.0）— 只有
  免费 Apple ID：首次电脑配对，之后手机端自动续签。
- **[KSign](https://github.com/Nyasami/Ksign)**（GPL-3.0）— 基于 Feather，
  操作习惯接近 ESign。

三条路线的逐步操作、限制与常见报错：
**[docs/signing-guide.zh-CN.md](docs/signing-guide.zh-CN.md)**。
证书密码不要发给任何人。

## 从源码构建

- **iOS**（Linux，无需 Xcode）：clang + `ld64.lld` + theos 风格 iPhoneOS SDK，
  见 [ios/README.md](ios/README.md)；CI 在 Ubuntu 上构建未签名 IPA。
- **Android**（无需 Android Studio/Gradle）：JDK 17 + Android SDK 34，
  `aapt2 + javac + d8 + zipalign + apksigner`，见
  [android/README.md](android/README.md)；CI 自动构建 debug APK。

## 仓库结构

```
ios/       iOS 源码（Objective-C，WKWebView）
android/   Android 源码（Java，WebView）— 实验版
docs/      自签指南（中英）、Android 社区测试清单
```

## 参与贡献

欢迎提 bug、Android 测试反馈和 PR，见 [CONTRIBUTING.md](CONTRIBUTING.md)。
请勿提交证书、密码或令牌。

## 许可证

[MIT](LICENSE)。设计思路参考了
[WebSpace](https://github.com/theoden8/webspace_app)（MIT）等开源项目经验，
未抄录 GPL/AGPL 或无许可证项目的代码，见
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

本项目与 Apple、Google 无隶属关系。
