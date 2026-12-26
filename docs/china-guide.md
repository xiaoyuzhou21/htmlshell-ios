# 星坞国内用户极简指南

> 给在国内、不用梯子的你：一页看完怎么装、怎么更新、精选怎么下、
> 怎么分享给朋友。细节与镜像地址全表见 [china-access.md](china-access.md)，
> 通用上手见 [quickstart.md](quickstart.md)，常见问题见 [faq.md](faq.md)。
>
> 先说清：GitHub / GitHub Pages 在国内可能不稳定（时快时慢、偶尔
> 打不开、下载中断），这是网络环境问题，不是星坞坏了。下面每一步都
> 给了镜像或备选走法；**国内实际速度未经实测，不做保证**，哪个快用哪个。
> 当前版本：iOS 3.23.0 / Android 1.21.0 / 电脑版 1.15.0（Release `v3.23.0`，
> 以 [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases) 最新版为准）。

## 一、不用梯子怎么装

### 先试最省事的：PWA 轻量版（不用装）

浏览器打开 https://xiaoyuzhou21.github.io/htmlshell-ios/pwa/ 就能导入
HTML、粘贴代码、本地保存、离线可用。限制：ZIP 整站与局域网联机需要
原生版。页面打不开就换个时段/网络重试，或直接走下面原生版。

### iOS（iPhone / iPad，iOS 15+）：自签安装

iOS 版是未签名 IPA，需要用你自己的证书或免费 Apple ID 自签，这是
iOS 的规则，不是星坞的限制。国内不用梯子的关键是**添加镜像源**：

1. 先按你的情况选签名工具（逐步操作见
   [signing-guide.zh-CN.md](signing-guide.zh-CN.md)）：
   - 已有 `.p12` 证书 → Feather / KSign，或你已在用的签名工具（如全能签）。
   - 只有免费 Apple ID → SideStore（首次需电脑配对，之后自动续签；
     7 天一续，同时最多 3 个自签 App）。
2. 在签名工具里添加自签源，**优先用国内镜像地址**（拉不到再换原地址）：
   - 镜像源：`https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json`
   - 原源：`https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json`
3. 在源里找到星坞，签名安装。首次打开前：「设置 → 通用 → VPN 与
   设备管理」信任开发者；iOS 16+ 开「设置 → 隐私与安全性 → 开发者
   模式」并重启。

> 证书密码不要发给任何人，本项目也不会向你索要证书、密码或令牌，
> 也不提供、不出售任何证书。

### Android（Android 9+，实验版）：直接装 APK

> ⚠️ 实验版：仅经模拟器轻度验证（及少量真机反馈），可能存在潜在问题。

1. 到[安装页](https://xiaoyuzhou21.github.io/htmlshell-ios/)或
   [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases)
   下载最新 APK（正式签名，体积小）。下载中断就换时段/换网络重试，
   并核对 Release 里的 SHA256。
2. 直接安装；系统询问时允许「安装未知应用」。旧 debug 签名版需先
   卸载重装一次（数据不保留），此后覆盖升级保数据。

### 电脑版（macOS DMG / Windows EXE）

到 Releases 下载。安装包约 80–100MB，国内直下可能慢或中断：建议
有线网络、避开高峰、用支持断点续传的下载工具，下完核对 SHA256。
未签名，首次打开需手动放行，见 [desktop-guide.zh-CN.md](desktop-guide.zh-CN.md)。
镜像走不了电脑版大文件（原因见 [china-access.md](china-access.md)）。

**只从本仓库与上面镜像地址拿包**，不要从不明第三方网盘/代下站下载，
谨防篡改。

## 二、怎么更新

覆盖安装保留原有配置与数据（Bundle / 包名不变），不用卸载重装。

- **iOS**：添加过自签源（镜像源也可以）后，发新版签名工具里会提示
  更新，点更新重新签名即可；也可以下载新 IPA 重新签名覆盖安装。
  免费 Apple ID 签名 7 天到期打不开时，打开 SideStore 刷新续签。
- **Android**：下载新 APK 覆盖安装；也可用 Obtainium 跟踪本仓库
  Release 自动更新（添加应用 → 来源选 GitHub → 填
  `xiaoyuzhou21/htmlshell-ios`）。
- **电脑版**：下载新 DMG/EXE 覆盖/替换；未签名警告每个新版本首次
  运行可能再弹一次，重复放行即可。
- App 内更新自检已带镜像兜底（GitHub 拉不到会自动换镜像），无网时
  静默、不误报；一直提示不了更新时，手动看一眼 Releases 最新版号
  和你 App 内的版本号对不对得上。

更新内容看 [CHANGELOG.md](../CHANGELOG.md) 与每个 Release 的说明。

## 三、精选怎么下

装好星坞后，App 内就有「星坞精选」：逛精选库、搜索筛选、一键导入。
精选目录与精选包都已带镜像兜底（镜像优先、失败回源），一般不用你
手动换地址；下载失败时换个网络/时段在 App 内重试即可。

- 精选目录镜像（一般不用手动填，了解即可）：
  `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/catalog.json`
- 导入时看清权限确认再点导入；官方精选包有加密+水印溯源，普通包不设限。
- 没装 App 也能先玩：精选分享链接在浏览器里点开默认自动开玩（见下节），
  或用 PWA 轻量版打开试玩；想保存进度再装 App 导入。

## 四、分享给朋友怎么玩

- **分享精选内容**：在精选卡片上点「复制分享链接」发给朋友。朋友
  没装星坞也能点开先在浏览器里玩（默认自动开玩），装了星坞点
  「在星坞打开」导入保存进度（App 内会弹确认，不会静默安装）。
- **分享你自己的内容**：配置卡片的分享链接只带名称/作者/简介预览，
  **不含文件本身**——还要把 `.stardock` / `.html` 包另行发给朋友，
  对方装好星坞后在 App 内导入（分享/打开方式、App 内导入均可）。
- **在微信等 App 内点开链接打不开/玩不了时**：长按复制链接，粘贴到
  手机浏览器（Safari / Chrome 等）打开再试；试玩存档在浏览器里不
  保证持久，保存进度请装 App。
- **面对面联机**：两台设备连同一 Wi-Fi，一台建房（显示 4 位配对码，
  也可扫码加入），另一台加入即可联机（试验性）。只在可信 Wi-Fi 用，
  不要在公共 Wi-Fi 传敏感数据；配对码不要发给不在场的人。

## 五、常见卡点排查

| 卡点 | 先这样试 |
| --- | --- |
| 安装页 / 精选页打不开 | GitHub Pages 国内可能不稳：换时段/换网络（Wi-Fi ↔ 流量）重试；关键地址本文都有，不依赖页面打开；也可先用 PWA 或镜像源直装 |
| 自签源添加失败 / 拉不到列表 | 换镜像源地址（见上文）；两个地址都试；检查签名工具本身的网络 |
| IPA / APK 下载中断、装不上 | 换时段/网络重下，核对 SHA256；APK 装不上多半是旧 debug 签名版，先卸载再装 |
| iOS 提示「未受信任的开发者」 | 「设置 → 通用 → VPN 与设备管理」信任开发者；iOS 16+ 开开发者模式并重启 |
| iOS 过几天 App 打不开了 | 免费 Apple ID 签名 7 天到期：打开 SideStore 刷新续签；过期太久可能需重装，数据通常保留 |
| 签名失败 / 描述文件不匹配 | 多半是证书与描述文件不是一对、描述文件不含本机 UDID、证书被吊销（掉签）或 IPA 下载损坏；换新证书覆盖安装一般保留数据，换 Bundle ID 则变成新 App、数据不互通 |
| 精选目录加载失败 / 下载慢 | App 内已自动切镜像；仍失败换网络/时段重试；不要从不明第三方渠道下精选包 |
| 分享链接在微信里玩不了 | 复制链接到手机浏览器打开；加密精选包不在浏览器解密，需装 App |
| 导入后页面空白 | ZIP 里要有 `index.html`、资源用相对路径；依赖远程接口的页面离线会失败，见 [faq.md](faq.md) 导入一节 |
| 联机搜不到房间 | 两台设备同一 Wi-Fi（关 VPN/代理）、房主停留在房间界面、路由器关 AP 隔离、iOS 给「本地网络」权限，详见 [faq.md](faq.md) 联机一节 |
| 电脑版下载太慢 / 打不开 | 有线网络+断点续传+核对 SHA256；打不开是未签名拦截，按电脑版说明放行 |

还不行就去 [Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)
反馈：平台 / 系统版本 / 机型 / App 版本 / 复现步骤，尽量附
「设置 → 自检日志」截图。**不要在 Issue 里发证书、密码或令牌。**

## English summary

For mainland-China users without a VPN: GitHub/GitHub Pages can be
unstable, so prefer the jsDelivr mirror source
`https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json`
when adding the iOS self-signing source (Feather/KSign with your own
certificate, or SideStore with a free Apple ID); Android APKs and the
small IPA download directly from Releases (retry on a better network,
verify SHA256); the ~80–100MB desktop builds are not mirrored. Updates
keep your data when installed over the old version. Curated picks in the
app already fall back to mirrors automatically, and share links play in
the browser first — no install needed to try. Speed in mainland China
is not measured or guaranteed. See [china-access.md](china-access.md)
for the full mirror list.
