# 分发渠道路线（零成本优先）

中文在前。已落地 / 待办如实标注。

## 已落地（零成本）

- **AltStore / SideStore 源**：仓库根目录 `apps.json`，源地址
  `https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json`
  （国内镜像：`https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json`）。
  Feather / KSign 同样可添加此源。发 Release 后 GitHub Actions
  （`.github/workflows/update-source.yml`）自动更新版本、大小与下载链接。
- **安装页（GitHub Pages）**：https://xiaoyuzhou21.github.io/htmlshell-ios/
  一键添加 SideStore/AltStore、复制源地址、Android/电脑版下载、PWA 入口。
  GitHub 不稳时备选 Cloudflare Pages（免费）：连接本仓库，输出目录填 `docs`。
- **PWA 轻量版**：https://xiaoyuzhou21.github.io/htmlshell-ios/pwa/
  导入 HTML、粘贴代码、本地保存、离线可用；ZIP 整站与联机需原生版。
- **国内镜像（jsDelivr）**：源 `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json`、
  精选目录 `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/catalog.json`，
  精选包亦可走 `https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/packages/<包名>.stardock`。
  GitHub 在国内可能不稳定；镜像内容与仓库一致，国内实际速度未经实测。详见 [china-access.md](china-access.md)。
- **Obtainium**：Android 用户可用 Obtainium 直接跟踪本仓库 Release 更新：
  添加应用 → 来源选 GitHub → 填 `xiaoyuzhou21/htmlshell-ios`，APK 资产自动识别。

## ✅ Android 正式签名（已迁移，2026-12-25）

自 Android 1.8.1 起 APK 使用**正式 release 签名**（推广前完成，无存量用户受影响）：
证书 CN=StarDock, O=xiaoyuzhou21, C=CN，RSA 4096，有效期至 2056 年，
SHA256 指纹 `6C:B3:4D:16:01:BF:54:A0:29:A9:2D:8D:B3:D1:48:9B:8F:25:5B:8E:48:EB:B0:1E:44:D0:DA:F0:27:9F:C1:A9`。
CI 通过 GitHub Actions Secrets 注入 keystore 签名，私钥永不进仓库。
**旧 debug 签名版需卸载后装正式版（数据不保留）；此后同签名覆盖升级保数据。**
Keystore 与口令须多处离线备份：丢失将无法发布同签名更新。

## 待办（需账号 / 审核 / 积累）

| 渠道 | 条件 | 状态 |
| --- | --- | --- |
| IzzyOnDroid | 仓库需有可复现构建与元数据，提交申请审核 | 待办 |
| F-Droid 官方 | 需完全自由软件构建链（fastlane 元数据、无专有依赖），审核周期长 | 待办（先 IzzyOnDroid） |
| Homebrew tap（Mac） | 建 `homebrew-stardock` 仓库写 cask，指向 Release DMG | 待办（电脑版稳定后） |
| Scoop（Windows） | 建 bucket 仓库写 manifest，指向 Release EXE | 待办（电脑版稳定后） |
| App Store | Apple 开发者账号 $99/年 | 远期，收入覆盖后再考虑 |

## 传播与收入顺序（建议）

打赏（GitHub Sponsors / 爱发电）→ 内容包（示例站/模板）→ 赚够 $99 再考虑上架。
先把免费渠道与口碑做起来，不急于收费墙。
