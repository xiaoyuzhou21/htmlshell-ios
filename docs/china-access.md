# 国内访问与镜像说明

中文在前。先说清：**GitHub / GitHub Pages 在国内可能不稳定**（时快时慢、
偶尔打不开、下载中断），这是网络环境问题，不是星坞坏了。下面是零成本的
镜像与备选方案；**国内实际速度未经实测，不做保证**，哪个快用哪个。

## 已落地的镜像（jsDelivr CDN，零成本）

jsDelivr 免费镜像 GitHub 仓库文件，内容与仓库同步一致：

| 内容 | GitHub 原地址 | jsDelivr 镜像 |
| --- | --- | --- |
| 安装源 apps.json | `https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json` | `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json` |
| 精选目录 catalog.json | `https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/catalog.json` | `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/catalog.json` |
| 精选包 .stardock | `https://raw.githubusercontent.com/xiaoyuzhou21/stardock-games/main/packages/<包名>.stardock` | `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/packages/<包名>.stardock` |
| 仓库静态文件（图标/文档/示例） | `https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/<路径>` | `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/<路径>` |

用法：SideStore/AltStore/Feather/KSign 添加源时，GitHub 源拉不到就换镜像源
地址；精选展示页目录加载失败会自动切镜像，卡片内有「镜像下载」按钮。

注意：jsDelivr 镜像的是**仓库文件**，不镜像 Release 资产；单个文件过大
（约 20MB 以上）jsDelivr 可能拒绝服务，所以电脑版 DMG/EXE（约 80–100MB）
走不了这条镜像，见下。

## 微信 / QQ / 微博里打开（内置浏览器）

朋友从微信把安装页、分享页、邀请页、PWA 页链接发给你时，点开的是
**微信内置浏览器**：下载安装包、自签工具跳转（SideStore/AltStore 深链）、
「在星坞打开/加入房间」深链、PWA 加到主屏幕，在内置浏览器里多半会被
拦截或无效。四个页面已内置识别与引导条：检测到微信/QQ/微博打开时，
顶部提示**点右上角「···」→「在浏览器打开」**，并提供「复制本页链接」
兜底（粘到 Safari/Chrome 打开）。例外：分享页的「立即玩（免安装）」
在微信内可直接玩；要保存进度再去浏览器打开。

安装页还备了：

- **三步图文化安装**：iPhone 自签 / Android 直装 / 电脑版各三步，
  点按钮直达对应区，不用通读全文。
- **镜像地址一键复制**：镜像源 `apps.json` 与安装页链接各一个按钮，
  复制带兜底，微信内也能用。
- **安装页二维码**：扫码直达安装页（微信扫码后仍按上面去浏览器打开）。

如实说明：jsDelivr、Statically 等免费 CDN 把 `.html` 按
`text/plain`（纯文本）返回并带 `nosniff`，浏览器不会渲染成网页
（2026-12-26 实测响应头确认），所以**它们只能镜像源文件/目录/包，
不能当安装页/分享页的镜像站**。本站没有镜像站地址，谨防第三方仿冒站；
真正的备选托管（Cloudflare Pages）见下方待办，需作者账号开通。

页面体积也做了瘦身：安装/分享/邀请页图标由 1024px 原图（约 717KB）
换成 224px 轻量图（约 10KB），安装页截图换 JPG 并懒加载，
首屏零外部请求（外部地址只在点击复制/下载时用）。

## 安装包下载（Release 资产）

- IPA / APK 体积小（约 1MB 内），GitHub Releases 一般可直下，失败换时段/
  换网络重试；Android 可用 Obtainium 跟踪 Release 自动更新。
- 电脑版 DMG/EXE 约 80–100MB，国内直下可能慢或中断：建议有线网络、
  避开高峰、支持断点续传的下载工具；下完核对 Release 里的 SHA256。
- 不要从不明第三方网盘/代下站拿包，谨防篡改；只认本仓库与镜像地址，
  并核对哈希。

## 安装页 / 精选页打不开时

- 安装页 https://xiaoyuzhou21.github.io/htmlshell-ios/
- 精选页 https://xiaoyuzhou21.github.io/stardock-games/

GitHub Pages 在国内同样可能不稳定。页面内容都在仓库 `docs/` 里，
可用 jsDelivr 看静态文件，或等网络恢复；关键链接（源地址、镜像地址）
本文与 README 里都有，不依赖页面打开。

## 备选方案：Cloudflare Pages（待办，需作者账号）

零成本备选托管，**需作者本人注册 Cloudflare 账号后开通，尚未落地**：

1. 注册 Cloudflare 账号 → Workers & Pages → Create → Pages →
   Connect to Git，选 `xiaoyuzhou21/htmlshell-ios`。
2. 构建设置：Framework preset 选 None，Build command 留空，
   Build output directory 填 `docs`，部署。
3. 精选页同理连 `xiaoyuzhou21/stardock-games`，输出目录 `docs`
   （注意 catalog.json 在仓库根目录，部署时需把目录文件一并包含或
   改走 jsDelivr 镜像拉取）。
4. 拿到 `*.pages.dev` 地址后回填本文与安装页，作为国内备选入口；
   自定义域名可选（需自购域名，产生费用，前期不做）。

Cloudflare 在国内的实际速度同样未经实测，不保证；开通后以实测为准。

## English summary

GitHub / GitHub Pages can be unstable in mainland China. Zero-cost jsDelivr
mirrors are live for `apps.json`, the games `catalog.json`, `.stardock`
packages and repo static files (see table above); content is identical,
speed in mainland China is not measured or guaranteed. Release assets
(especially the ~80–100MB desktop DMG/EXE) are not mirrored — retry on a
better network and verify SHA256. Cloudflare Pages is a documented fallback
pending the author's account setup.

## 版本检查与内容下载兜底链（v3.9.4 起）

- 三端更新自检：GitHub API → 五镜像 `version.json`（jsDelivr 三节点 +
  Statically + JSDMirror 国内节点）竞速/切换 → raw `version.json`，
  全部失败才报失败；无网静默、不误报。
- `version.json` 随每次发版由 Actions 自动同步（`tools/sync-versions.py`），镜像地址：
  `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json`、
  `https://cdn.jsdmirror.com/gh/xiaoyuzhou21/htmlshell-ios@main/version.json`
  （完整清单见 `version.json` 的 `mirrors` 字段，JSDMirror 位于 raw 源站之前）。
- 精选库/内容包下载：五镜像优先（jsDelivr 三节点 + Statically + JSDMirror
  镜像 `stardock-games`）竞速，失败回源 GitHub。
- 安装包本体在 Release 资产，国内下载慢时换时段/网络并核对 SHA256。

## 多源镜像与竞速工具（2026-12-26 审计后落地）

审计发现的国内卡点与对应修法：

1. **单镜像节点缓存滞后**：jsDelivr `@main` 分支缓存可滞后数小时。
   2026-12-26 实测（本机网络，非国内网络，仅证链路与缓存行为）：
   `cdn.jsdelivr.net` 的 apps.json（14099B，Age≈3701s）与 catalog.json
   （28878B）一度是旧内容，源站已是 14596B / 29976B；fastly 节点当时
   已是最新。修法：① 多节点互备（下表）；② 发版 push 后跑
   `python3 tools/mirror-fetch.py purge` 刷新缓存（实测 purge 后约 1 秒
   再拉即为最新哈希）。
2. **GitHub raw 直连不稳定**：同日实测 raw 拉 version.json 出现过
   13.66s（其余镜像 0.5–1.7s）；Statically 慢且偶有超时（8.9–21.4s），
   只作靠后兜底；gcore 节点偶发断连（2026-12-27 复测三文件均断连、Statically 10.7–21.8s，JSDMirror 1.7–2.2s 且内容最新），故客户端竞速顺序把 JSDMirror 提前、gcore/Statically 降为靠后兜底（仍参与竞速）。单一源都不可靠，必须竞速/切换。
3. **Release 大包无镜像**：桌面 DMG 约 102MB、EXE 约 82MB，jsDelivr
   不镜像 Release 资产、单文件上限也装不下。修法：断点续传下载工具
   （下），中断保留 `.part`、重跑同命令续传，下完自动核 SHA256。
4. **失败无降级提示**：工具每步失败都说明原因与下一步（换源/续传/
   人工核哈希），不静默吞错。

仓库文件镜像多源（内容一致，任选其一；`version.json` 的 `mirrors`
字段已同步提供 `version` / `appsSourceList` / `catalogList` /
`packagesList` 数组供客户端竞速）：

| 源 | 地址模板 |
| --- | --- |
| jsDelivr 主节点 | `https://cdn.jsdelivr.net/gh/<仓库>@main/<路径>` |
| jsDelivr Fastly 节点 | `https://fastly.jsdelivr.net/gh/<仓库>@main/<路径>` |
| JSDMirror | `https://cdn.jsdmirror.com/gh/<仓库>@main/<路径>` |
| jsDelivr Gcore 节点 | `https://gcore.jsdelivr.net/gh/<仓库>@main/<路径>` |
| Statically | `https://cdn.statically.io/gh/<仓库>/main/<路径>` |
| GitHack | `https://rawcdn.githack.com/<仓库>/main/<路径>` |
| GitHub 源站 | `https://raw.githubusercontent.com/<仓库>/main/<路径>` |

`<仓库>` 为 `xiaoyuzhou21/htmlshell-ios`（version.json / apps.json）或
`xiaoyuzhou21/stardock-games`（catalog.json / packages/*.stardock）。
各源在国内的实际速度未经国内网络实测，不做保证；哪个快用哪个，
可用下面工具在自己网络上竞速实测。

### 工具：tools/mirror-fetch.py（零依赖，Python 3）

```bash
python3 tools/mirror-fetch.py check            # 竞速全部镜像：状态/耗时/哈希，标缓存滞后，推荐最快最新源
python3 tools/mirror-fetch.py fetch apps -o apps.json   # 多源竞速拉文件，先到且校验通过者胜
python3 tools/mirror-fetch.py download StarDock-1.15.0-win-x64.exe   # 大包断点续传+重试+自动核 SHA256
python3 tools/mirror-fetch.py manifest         # 离线包清单（资产/哈希/直链/镜像，可存档转发）
python3 tools/mirror-fetch.py purge            # 发版 push 后刷新 jsDelivr 缓存（维护者）
```

- `download` 默认经镜像读最新版本号、自动取同 Release 的 SHA256SUMS
  校验；哈希不符明确拦截并提示勿用。`--mirror-prefix` 可加自备加速
  前缀多源切换；工具**不内置任何第三方代理**——来路不明的代下/代理
  可能篡改安装包，即便使用也必须过 SHA256 校验。
- 离线清单示例（v3.23.0，哈希前 16 位，完整值见 Release 的
  SHA256SUMS 或 `manifest` 输出）：DMG `ef3a3b49658059b7…`、
  win-x64 EXE `d12e638e2a0927fd…`、win-portable EXE
  `7f3b2b4647ba37c0…`、IPA `645d41c5332b2df7…`、
  APK `e6922e1440d5951d…`。

### 仍待作者拍板（需注册国内/第三方平台，未擅自开通）

- **Gitee 镜像仓**：国内直连通常最稳，可镜像仓库文件甚至放安装包；
  需作者注册 Gitee 账号并授权导入/同步，且大文件与流量有平台限额。
- **Cloudflare Pages 备选托管**：见上文待办，需作者注册账号。
- **国内对象存储 + CDN（阿里云 OSS / 腾讯云 COS 等）**：可真正镜像
  桌面大包，但涉及实名、付费与（绑定自有域名时）备案，属长期投入，
  前期不做。
- 在以上任一落地前，桌面大包国内下载仍靠直连 + 断点续传工具兜底，
  如实说明、不夸大。

## 最便宜方案对比（2026-12-26 调研）

| 方案 | 成本 | 免备案 | 说明 |
| --- | --- | --- | --- |
| 免费多镜像竞速（已配置） | 0 元 | 是 | jsDelivr 三节点 + Statically + JSDMirror 国内节点 + GitHub 源站，App 内自动竞速选最快、7 天优选线路记忆；只镜像仓库文件（目录/包/版本检查），不镜像 Release 大包与网页渲染 |
| Cloudflare Pages 备选站 | 0 元 | 是 | 需作者注册账号开通（见上待办），可托管安装页/分享页镜像站 |
| 香港小服务器（野草云/狗云等） | 约 25 元/月起，年付低至约 88 元/年起 | 是 | 自建镜像站/下载站，线路质量参差，需实测；价格以官网为准（2026-12 调研） |
| 腾讯云/阿里云香港轻量 | 约 38–50 元/月 | 是（需实名） | 正规大厂，跨境质量官方不保障 |
| 国内服务器 + 备案 | 约 30 元/月起 + 域名年费 | 否，需 ICP 备案 | 速度最好，备案耗时，量大再考虑 |

结论：现阶段零成本多镜像竞速已够用；要自建站，先 25 元/月香港小机试一个月，或等合作方服务器。花钱注册需作者拍板，不擅自购买。
