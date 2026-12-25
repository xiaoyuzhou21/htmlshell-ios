# 分享卡与分享落地页

把星坞内容发给朋友的链接形态。落地页：`docs/share/index.html`
（线上 `https://xiaoyuzhou21.github.io/htmlshell-ios/share/`），
中文默认、中英双语、液态玻璃风，与安装页同一视觉语言。

## 链接格式

| 形态 | 链接 | 落地页行为 |
|---|---|---|
| 精选内容 | `share/?id=<精选id>` | 拉精选目录（jsDelivr 镜像优先，源站兜底）显示名称/作者/版本/大小/权限；「在星坞打开」走 `stardock://import?url=<镜像直链>&name=` 深链，App 内确认后导入 |
| 本地内容预览 | `share/?name=&author=&desc=` | 只显示预览卡并**如实标注**：链接不含文件本身，需发送者另行发送 `.stardock` / `.html` 包，装好星坞后 App 内导入 |
| 托管直链 | `share/?name=&author=&desc=&url=<https直链>` | `url` 须为 https 且以 `.html/.htm/.zip/.stardock` 结尾；落地页明示来源域名，「在星坞打开」深链导入，App 内确认来源与权限 |
| 无参数 | `share/` | 展示精选推荐（目录拉取失败静默降级为静态文案 + 安装入口） |

可选 `&lang=en` 强制英文；页面内也可一键切换。

## 没装星坞的人看到什么

预览信息（名称/作者/简介/权限）+「去安装星坞」与 PWA 轻量版入口。
装好后回到同一链接点「在星坞打开」即可。深链导入在三端都弹确认，
不会静默安装（见 [quick-import.md](quick-import.md) §5）。

## 各端入口

- **桌面**：精选卡片「复制分享链接」（`?id=`）；配置卡片「复制分享链接」
  （本地内容，只带名称预览，复制时提示需另行发包）。
- **移动**：精选/配置分享入口生成同一格式链接（与桌面同形）。
- 生成逻辑（桌面）：`desktop/shared.js` 的 `buildShareUrl()`，
  参数限长（id/name 80、author 40、desc 200）并 `encodeURIComponent`。

## 安全

- 落地页所有外部参数与目录字段一律 `textContent` / `createElement`
  渲染，绝不拼 `innerHTML`，防分享链接注入脚本（XSS）。
- `url` 参数只接受 https 直链并明示域名；深链目标 App 内再确认。
- 分享链接不含配对码、令牌、本地路径等敏感信息；本地内容链接
  只有用户主动填写的名称/作者/简介。

## English summary

Share links point to the landing page under `docs/share/`.
`?id=<pick-id>` previews a curated package and deep-links into
StarDock via `stardock://import?url=&name=` (in-app confirmation,
never silent). `?name=&author=&desc=` is a preview card for local
content and honestly states the file itself must be sent separately.
An optional https `&url=` direct link (`.html/.zip/.stardock`) is
shown with its source host before deep-linking. No params shows
curated recommendations with silent static fallback. All parameters
render via `textContent` only (XSS-safe). Chinese by default,
bilingual toggle, `&lang=en` forces English.
