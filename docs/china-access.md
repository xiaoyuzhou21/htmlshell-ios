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

- 三端更新自检：GitHub API → jsDelivr 镜像 `version.json` → raw `version.json`，全部失败才报失败；无网静默、不误报。
- `version.json` 随每次发版由 Actions 自动同步（`tools/sync-versions.py`），镜像地址：
  `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json`
- 精选库/内容包下载：镜像优先（jsDelivr `stardock-games`），失败回源 GitHub。
- 安装包本体在 Release 资产，国内下载慢时换时段/网络并核对 SHA256。
