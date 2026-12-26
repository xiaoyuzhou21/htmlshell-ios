# Security Policy / 安全政策

## Reporting a vulnerability / 报告漏洞

Please report security issues privately first: open a GitHub issue with only
a minimal description (no exploit details) asking for a private channel, or
contact the repository owner. Do not publish working exploits against users
before a fix is available.
发现安全问题请先私下报告：开一个只写最简描述的 Issue 请求私下沟通，
或联系仓库所有者；修复发布前不要公开可利用的细节。

## Signing safety / 签名安全

- This project ships an **unsigned** iOS IPA and a **release-signed** Android
  APK. It never asks for your certificate, password, Apple ID or tokens.
- Never send your `.p12` password to anyone, and be wary of shared
  certificates and "anti-revoke" DNS profiles from unknown sources.
- Only download builds from this repository's Releases and signing tools
  from their official sources (see `docs/signing-guide.md`).

本项目只发布未签名 IPA 与正式签名 APK，绝不会索要你的证书、密码、
Apple ID 或令牌。证书密码不要外发，警惕来路不明的共享证书与防掉签
DNS 描述文件；只从本仓库 Releases 下载构建、从官方源下载签名工具。

## Permission model and its limits / 权限模型与边界

Imported content runs under one of two permission sets on all three
platforms (iOS / Android / desktop):

- **`.stardock` package**: exactly the permissions declared in
  `manifest.json`, shown for confirmation before import; anything
  undeclared is denied at runtime.
- **Undeclared content** (plain ZIP, bare HTML, folder, paste,
  clipboard, share/open-in, deep-link download): no manifest means
  no declaration, so import first shows an undeclared-permission
  confirmation stating the default limits, and the content then
  runs with only the baseline **`network` + `storage`**
  (profile-isolated local storage). `lan`, `camera`, `microphone`,
  `location`, `clipboard`, `downloads` and `notifications` are
  denied by default — the same as when a package does not declare
  them. Having no manifest never grants more than declaring.
  Legacy profiles imported before this model are gated by the same
  defaults. The only pre-confirmed path is DevPush from a paired
  computer, where the push confirmation (or the pairing
  authorization for auto-sync) already disclosed the declared or
  default permissions; a package asking beyond its declaration
  still gets the full confirmation.

**Permission confirmation is not a complete sandbox.** It is a
consent and capability-gating layer, not a safety guarantee:

- `network`/`storage` baseline content can still make network
  requests (including to third parties), store data in its
  profile, consume CPU/battery/data, and render arbitrary UI
  (including look-alike login prompts). Only import trusted
  sources; never enter credentials into imported content you do
  not trust.
- Declared permissions are capabilities, not intentions: a package
  that declares `network` can send data it can access; author
  names and provenance are self-claimed unless verified through a
  trusted channel (see `docs/stardock-package.md`).
- Enforcement follows what each platform's web engine exposes:
  camera/microphone/location/clipboard-bridge/LAN/downloads are
  gated at the native bridge/permission delegates; `network`
  denial covers navigation everywhere, subresources on
  Android/desktop (WebSocket only on desktop); `storage` denial
  toggles DOM storage/cookies on Android but cannot fully disable
  web storage on iOS/desktop; mobile `notifications` has no native
  capability to grant (the web API is stubbed denied). Browser/
  WebView engine vulnerabilities, user-granted system permissions,
  and content the user pastes or types into a page are outside
  this model.

三端（iOS / Android / 桌面）导入内容只运行在两套权限集之一：

- **`.stardock` 包**：严格按 `manifest.json` 声明的权限，导入前逐项
  确认；未声明的一律运行时拒绝。
- **未声明内容**（普通 ZIP、裸 HTML、文件夹、粘贴、剪贴板、分享/
  打开方式、深链下载）：无 manifest 即无声明，导入前先弹未声明权限
  确认明示默认限制，运行只保留基线 **`network` + `storage`**
  （本配置隔离的本地存储）；`lan`、`camera`、`microphone`、
  `location`、`clipboard`、`downloads`、`notifications` 默认拒绝，
  与包未声明时一致。无 manifest 绝不比声明了权限的包权限更高；
  本模型之前的旧配置同样按此默认集收紧。唯一预确认路径是已配对
  电脑的 DevPush：推送确认（或自动同步的配对授权）已明示声明权限
  或默认限制；包实际索取超出声明时仍弹完整权限确认。

**权限确认不是完整沙箱。** 它是知情同意与能力闸门，不是安全保证：

- 只有 `network`/`storage` 基线的内容仍可联网请求（包括第三方）、
  在本配置存数据、消耗 CPU/电量/流量、展示任意界面（包括仿冒登录
  框）。只导入可信来源；不要在不信任的导入内容里输入凭据。
- 声明权限是能力不是意图：声明了 `network` 的包可以把能接触到的
  数据发出去；作者名与溯源信息是自称，未经可信渠道核对不算验证
  （见 `docs/stardock-package.md`）。
- 执行程度以各平台网页引擎暴露的接口为限：相机/麦克风/定位/
  剪贴板桥/LAN/下载在原生桥与权限委托层拦截；`network` 拒绝在
  三端覆盖页面导航，Android/桌面还覆盖子资源（WebSocket 仅桌面）；
  `storage` 拒绝在 Android 可关 DOM 存储/cookie，iOS/桌面无法完全
  禁用网页存储；移动端 `notifications` 没有可授予的原生能力
  （网页 API 恒为拒绝桩）。浏览器/WebView 引擎漏洞、用户授予的
  系统权限、用户自己粘贴/输入进页面的内容不在本模型之内。
## Threat model / 威胁模型

See [docs/threat-model.md](docs/threat-model.md) (中文) / [docs/threat-model.en.md](docs/threat-model.en.md) (English) for the attack surface, blocked paths and stated residuals.
攻击面、已堵路径与明示残余见威胁模型文档。
