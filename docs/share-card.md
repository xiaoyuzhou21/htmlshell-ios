# 分享卡与分享落地页

> 历史快照（非当前状态）：本文数据截至 2026-12-25，当前目录件数与版本以精选库 `catalog.json` 和最新 Release 为准。

把星坞内容发给朋友的链接形态。落地页：`docs/share/index.html`
（线上 `https://xiaoyuzhou21.github.io/htmlshell-ios/share/`），
中文默认、中英双语、液态玻璃风，与安装页同一视觉语言。

## 链接格式

| 形态 | 链接 | 落地页行为 |
|---|---|---|
| 精选内容 | `share/?id=<精选id>` | 拉精选目录（jsDelivr 镜像优先，源站兜底）显示名称/作者/版本/大小/权限；**点开链接默认自动开玩**（`&autoplay=0` 可关）：浏览器内下载解包、沙箱直接运行；「在星坞打开」走 `stardock://import?url=<镜像直链>&name=` 深链，App 内确认后导入保存进度 |
| 本地内容预览 | `share/?name=&author=&desc=` | 只显示预览卡并**如实标注**：链接不含文件本身，需发送者另行发送 `.stardock` / `.html` 包，装好星坞后 App 内导入 |
| 托管直链 | `share/?name=&author=&desc=&url=<https直链>` | `url` 须为 https 且以 `.html/.htm/.zip/.stardock` 结尾；落地页明示来源域名，「立即玩」浏览器沙箱试玩（跨域拦截时如实提示），「在星坞打开」深链导入并确认来源与权限 |
| 无参数 | `share/` | 展示精选推荐（目录拉取失败静默降级为静态文案 + 安装入口） |

可选 `&lang=en` 强制英文；页面内也可一键切换。

## 没装星坞的人看到什么（零门槛，60 秒标准）

点开链接先玩，不研究自签：「立即玩（免安装）」在浏览器内下载
`.stardock/.zip/.html`（镜像优先）、解包（`docs/stardock-play.js`
零依赖 ZIP 解析，限额 20MB/500 文件/解包 50MB，拒绝路径穿越与
加密条目）、沙箱 iframe（无 `allow-same-origin`）直接运行，页面
显示从打开到玩上的用时。联机内容先单人试玩并标注装 App 联机；
加密精选包不在浏览器解密，引导装 App。PWA 轻量版同样支持
`pwa/?id=` 打开即玩（`pwa/?url=` 外链须看清来源域名后手动点），
并可直接导入 `.stardock/.zip/.html` 文件试玩。分享页与 PWA 都有
「在星坞打开」深链按钮；没装星坞点深链不会没反应，页面会提示
先浏览器玩或去安装。

装了星坞则点「在星坞打开」深链导入保存进度，三端都弹确认，
不会静默安装（见 [quick-import.md](quick-import.md) §5）。
试玩存档在浏览器沙箱内不保证持久，保存进度请装 App。

实测（2026-12-25 晚复测）：精选目录 6 件，真实 jsDelivr 镜像
全链路（拉目录 0.60 秒 + 下载/解包/入口识别）6/6 通过，
中位 1.03 秒、最慢 2.24 秒（《你画我猜》），远低于 60 秒标准。
无头 Chromium 端到端（本地镜像桩，真实目录与包文件）：精选链接
零点击自动进入试玩、外链带 `autoplay=1` 仍不自动播放且明示
来源域名、`autoplay=0` 不自动开、PWA `?id=` 直达试玩并带深链
按钮、分享参数 XSS 注入被 textContent 转义。真机微信/Safari
手感与深链唤起待实测。

## 各端入口

- **桌面**：精选卡片「复制分享链接」（`?id=`）；配置卡片「复制分享链接」
  （本地内容，只带名称预览，复制时提示需另行发包）。
- **移动**：精选/配置分享入口生成同一格式链接（与桌面同形）。
- 生成逻辑（桌面）：`desktop/shared.js` 的 `buildShareUrl()`，
  参数限长（id/name 80、author 40、desc 200）并 `encodeURIComponent`。

## 安全

- 落地页所有外部参数与目录字段一律 `textContent` / `createElement`
  渲染，绝不拼 `innerHTML`，防分享链接注入脚本（XSS）。
- `url` 参数只接受 https 直链并明示域名，任意外链永不自动播放；
  只有官方精选（目录校验 https + `.zip/.stardock` 后缀）默认自动开玩。
  深链目标 App 内再确认来源与权限，不静默安装。
- 下载真流式限额：边读边计数，超 20MB 立即中断（无
  content-length 或谎报长度也拦得住）；解包拒绝路径穿越（含
  反斜杠/盘符/绝对路径）、重复路径、加密条目、ZIP64 哨兵、
  中央目录与本地头越界，限额 500 文件 / 解包 50MB。
- 试玩 iframe 沙箱 `allow-scripts allow-modals allow-forms`，
  无 `allow-same-origin` / `allow-popups` / `allow-top-navigation`：
  试玩内容拿不到本站源、不能弹窗或劫持顶层页面。残余：试玩
  内容可在沙箱框内自行导航到外部页面（框外有「关闭试玩」条），
  且可发网络请求——与在浏览器直接打开该 HTML 同级风险。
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
