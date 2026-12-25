# Third-party notices / 第三方出处声明

## iOS

# 开源借鉴与出处声明

HTML空壳 v3.1 为自研实现，未整仓 fork 任何开源项目，也未复制
GPL/AGPL/无许可证项目的代码。以下为借鉴的思路与工程经验，
均为许可证兼容（MIT / Apache-2.0）或纯思路借鉴：

## WebSpace（theoden8/webspace_app）— MIT

- 仓库：https://github.com/theoden8/webspace_app
- Copyright (c) 2023 Kirill Rodriguez，MIT License。
- 借鉴点（思路/经验，非代码复制）：
  - per-site `WKWebsiteDataStore(forIdentifier:)` 持久隔离模型；
  - 容器生命周期：清数据用 `removeData`、删容器用
    `remove(forIdentifier:)` 且先释放 WebView 引用（有引用时静默
    no-op）；删除配置同步删 store + 孤儿 store 对账清理
    （`fetchAllDataStoreIdentifiers` 取交集）；
  - WebKit 冷启动预热（先触碰 default store 防崩）；
  - 未签名 IPA 侧载分发方式（`--no-codesign` + Payload zip）。
- 未使用其 `assets/` 素材（CC BY-NC-SA 4.0）。

## flutter_inappwebview fork（theoden8/flutter_inappwebview）— Apache-2.0

- WebSpace 容器隔离所在的 fork 插件。借鉴其 ContainerManager 的
  工程细节（store 缓存、删除前 evict、清数据与删容器的区分），
  以独立实现写入本壳，未复制其代码。

## 其他（只看设计，未抄代码）

- GlassHTMLStudio：无许可证 — 仅参考 per-document 独立 origin、
  入口判定、路径穿越防护的设计思路，独立实现。
- PixelShelf（应用层 MIT）：入口定位、内存治理思路参考；
  未使用其 GPL 引擎与代码。
- Dysprosium（MIT）：多 profile 一体隔离模型参考。
- Capacitor / Cordova（MIT / Apache-2.0）：JS↔原生桥接口设计参考。
- Tsumigeya / Feather 等：未签名 IPA 发布规范（哈希、签装指南）
  的事实做法参考；其 GPL 代码未并入。

（注：立项期的开源类似项目调研为内部文档，未随源码分发；
与本项目有关的借鉴结论已全部列在上文。）

## 素材与设计语言

- 图标、启动图、星星把手、引导页星星 SVG 均为本项目自生成
  （`make_icons.py` 程序绘制 + 手写 SVG），随本项目源码按 PolyForm Noncommercial 再分发（品牌资产保留权利，见 assets/COPYRIGHT.md）。
- Liquid Glass 为 Apple 设计语言名称；v3.1 仅用系统公开的
  `UIVisualEffectView` 语义材质 API 实现相近的毛玻璃视觉，
  未使用 Apple 专有素材或 iOS 26 专有 API。

---

## English summary

HTML Shell v3.1 is an original implementation. It does not fork any
open-source project wholesale and copies no GPL/AGPL/unlicensed code.
Ideas and engineering experience were borrowed from license-compatible
sources only: WebSpace (MIT; per-site `WKWebsiteDataStore` isolation,
container lifecycle, unsigned-IPA sideloading; its CC BY-NC-SA assets
were not used), the flutter_inappwebview fork (Apache-2.0; container
manager details, independently reimplemented), and design references
only (GlassHTMLStudio, PixelShelf, Dysprosium, Capacitor/Cordova,
Tsumigeya/Feather release practices). Icons, launch image, Star Dock
handle and the guide-page star SVG are generated in-project
(`make_icons.py` + hand-written SVG) and redistributable under PolyForm Noncommercial (brand assets reserved, see assets/COPYRIGHT.md).
"Liquid Glass" is Apple's design-language name; v3.1 approximates the
look with public `UIVisualEffectView` semantic materials only, using
no Apple proprietary assets or iOS 26-only APIs.


## Android

# Third-party notices / 第三方出处声明

- This Android version is an original implementation written against the
  Android framework (WebView) only. It has **zero third-party dependencies**.
- Design ideas (multi-profile isolation, in-app site import) were informed by
  studying open-source projects such as WebSpace (MIT License,
  https://github.com/theoden8/webspace_app). No code was copied from
  GPL-licensed or unlicensed projects.
- Android, WebView and related marks belong to Google LLC. This project is
  not affiliated with Google or Apple. "Liquid glass" styling is an original
  approximation (translucency + highlight stroke), not Apple code or assets.

- 本 Android 版为原创实现，仅使用 Android framework（WebView），
  **零第三方依赖**。
- 多开隔离、App 内整站导入等设计思路参考了 WebSpace 等开源项目
  （MIT 许可证）的经验，未抄录 GPL 或无许可证项目的代码。
- Android、WebView 等商标归 Google LLC 所有；本项目与 Google、Apple
  无隶属关系。「液态玻璃」为原创近似实现（半透明+高光描边），
  不含 Apple 的代码或素材。
