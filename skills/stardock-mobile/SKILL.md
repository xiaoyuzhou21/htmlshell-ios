---
name: stardock-mobile
description: Help users on their phone quickly write, debug and package HTML for 星坞 StarDock (iOS/Android) and get it into the app for acceptance — single-file HTML first, .stardock packaging per docs/stardock-package.md (formatVersion 1), and one-tap import via share sheet / open-with / in-app import / URL / clipboard / paste, with LAN room joining (mDNS _stardock._tcp + 4-digit pairing code, manual IP:port on Android/desktop). Use when the user mentions 星坞, StarDock, 在手机上写 HTML, 把网页导入星坞, .stardock 打包, or 快速导入/扫码/分享导入. Chinese by default; English summary included.
---

# 星坞 StarDock 手机端 Skill

目标：用户只在手机上跟 AI 说一句话，AI 写好 HTML → 打包 → 给出**能直接点开
导入星坞验收**的交付物，全程不碰电脑、不配环境。中文默认，英文摘要在文末。

- 仓库：https://github.com/xiaoyuzhou21/htmlshell-ios
- 安装页：https://xiaoyuzhou21.github.io/htmlshell-ios/
- 快速导入全攻略：仓库 `docs/quick-import.md`
- 包格式正式规范：仓库 `docs/stardock-package.md`（以它为准）
- 联机协议：仓库 `docs/lan-protocol.md`
- 电脑端开发/模拟预览：仓库 `skills/stardock-desktop/SKILL.md`

星坞是空壳容器：默认不预装网页，用户导入自己的 HTML 后直接运行；
多开配置各自独立存储。非商业许可：个人自用免费，商业使用须联系作者书面授权。

## 极简流程（默认就走这条）

1. **问清一句话需求**，缺信息先按最常用默认做，不要连环追问。
2. **写单文件 `index.html`**（CSS/JS 全内联，见下节规范）。只有整站多文件
   （图片/音频/多页面）才做多文件目录。
3. **自检一遍**（见「调试」清单），再交付，不把明显报错甩给用户。
4. **交付可导入物**，按优先级选用户当前最顺手的一种：
   - 单文件：直接发 `.html` 文件，用户点开 → 分享/打开方式 → 星坞；
     或复制代码，用户在星坞内「粘贴代码」导入。
   - 整站/要图标权限确认：打 `.stardock` 包（见「打包」），发文件，
     用户点开用星坞打开，确认权限清单后导入。
   - 有直链：给 URL，用户在星坞内「链接导入」。
5. **验收**：让用户在星坞里打开看三件事——首屏对不对、点按/滑动顺不顺、
   刘海/灵动岛/底部有没有遮挡。用户反馈问题，改完**整文件重发**，
   不要让用户自己改代码；重新导入会覆盖该配置，数据隔离在配置内。

## 写 HTML 的手机规范

- 必带 `<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">` 与 `<meta charset="utf-8">`，中文标题写进 `<title>`。
- 移动优先：单列布局、点按目标 ≥44px、不用 hover 才能触发的功能、
  不依赖右键/键盘快捷键；横竖屏都别溢出（`max-width:100%`、弹性单位）。
- 安全区：星坞注入 `--stardock-safe-top/right/bottom/left` CSS 变量，
  固定顶栏/底栏用 `padding: var(--stardock-safe-top, env(safe-area-inset-top))`
  一类写法兜底，普通浏览器打开也不坏。
- 零构建、零外部依赖优先：不用打包器、不引 CDN（离线/弱网也能开）；
  必须联网取数时声明 `network` 权限（见打包），并给离线/失败提示，
  不静默白屏。
- 存储用 `localStorage`/`IndexedDB` 即可（配置间隔离）；声明了
  `.stardock` 包时记得加 `storage` 权限，否则默认拒绝。
- 相对路径引用同包资源；不要写绝对路径、不要用 `../` 穿越包外。
- 相机/麦克风/定位/剪贴板等能力：页面里先检测可用性并给降级提示
  （如拍照上传代替实时扫码），不要假设一定放行；打包时如实声明权限。

## 调试（交付前 AI 自检）

- 语法：HTML 闭合、JS 无未定义变量、无控制台报错路径；关键按钮逐个
  想一遍点击后发生什么。
- 首屏：无网络、无数据、首次打开时也有内容或明确引导，不白屏。
- 触摸：滚动不卡死、按钮不被悬浮坞/安全区挡住、输入框弹出键盘不遮挡
  提交按钮。
- 权限：用到什么声明什么（见下表），没声明的运行时会被拦截并提示，
  这是星坞的默认拒绝设计，不是 bug。
- 用户报「打不开/白屏」时按顺序排查：① 导入的是不是最新文件；
  ② ZIP/包内有没有 `index.html`（或 manifest.entry 指向的文件）；
  ③ 权限确认弹窗是否点了拒绝；④ 换单文件 `.html` 导入验证是内容
  问题还是打包问题；⑤ 仍不行带机型/系统/星坞版本去仓库 Issues。

## 打包 .stardock（对齐正式规范 v1）

`.stardock` = ZIP，根目录放 `manifest.json`，其余为整站文件。
完整字段以 `docs/stardock-package.md` 为准，常用最小集：

```json
{
  "formatVersion": 1,
  "id": "com.example.myapp",
  "name": "应用名（必填，≤60 字符）",
  "version": "1.0.0",
  "author": "作者名（建议填，防冒充）",
  "description": "一句话介绍",
  "icon": "icon.png",
  "entry": "index.html",
  "permissions": ["storage"],
  "themeColor": "#0B2A4A",
  "license": "MIT"
}
```

- `formatVersion` 当前固定 `1`；`name` 必填；`entry` 默认 `index.html`；
  `icon` 建议 512×512 PNG、≤1 MB；未知字段忽略（向前兼容）。
- 权限枚举（**未声明 = 默认拒绝**，只声明真用到的）：
  `network` 联网 · `lan` 局域网联机 · `storage` 本地存储 ·
  `camera` 相机 · `microphone` 麦克风 · `location` 定位 ·
  `clipboard` 剪贴板 · `downloads` 下载文件 · `notifications` 通知。
- 联机应用加 `"lan": {"supported": true, "required": false, "protocol": 1}`，
  并在 permissions 里加 `lan`。
- 无 manifest 的普通 ZIP 照常导入（不弹权限确认）；但 `.stardock`
  后缀却没有 manifest 会被拒绝导入——别拿普通 ZIP 改名冒充。
- 路径穿越（`../`、绝对路径、符号链接）一律拒绝；导入确认不可绕过，
  用户拒绝即取消并清理临时文件。
- 有电脑/终端时用仓库工具打包校验：
  `tools/pack-stardock <文件夹> -o my-app.stardock`，
  `tools/pack-stardock --check my-app.stardock`。
  纯手机场景 AI 直接生成 ZIP 并改后缀为 `.stardock` 即可，
  生成前按上表逐项自检 manifest。

## 导入星坞：多种连接与快捷方式（现状如实标注）

完整决策树与失败降级见 `docs/quick-import.md`。给用户时**只推当前
最顺手的一条**，失败再推下一条，不要一次甩五种让他选。

| 方式 | 状态 | 用法 |
|---|---|---|
| 分享 / 打开方式 | ✅ 已落地 | 文件在聊天/文件 App 里点开 → 分享或「用星坞打开」。iOS 已注册 `.html/.zip/文件夹/.stardock` 文档类型；Android 已注册 `.html/.zip` 的打开与分享，`.stardock` 在 Android 优先用 App 内选文件导入 |
| App 内导入 | ✅ 已落地 | 星坞内导入：文件 / ZIP 整站 / 文件夹（iOS）/ 链接 / 剪贴板 / 粘贴代码；自动找 `index.html`，失败不破坏原站点 |
| 链接导入 | ✅ 已落地 | AI 给文件直链，用户在星坞内粘贴链接导入（`.html`/`.zip`） |
| 剪贴板 / 粘贴代码 | ✅ 已落地 | AI 发代码块，用户复制 → 星坞内粘贴代码导入；单文件小应用最快 |
| 扫码 | ⚠️ 变通可用 | 星坞内扫码配对/导入**未落地**（联机二维码为协议 v2 预留）。变通：AI 把下载直链做成二维码，用户用系统相机扫码下载文件，再分享到星坞打开 |
| 深链 `stardock://` | ✅ 已落地 | iOS 3.8/Android 1.6.1/桌面 1.1 已注册，导入/加入前弹确认 |
| 快捷指令 / 快捷方式 | ⚠️ 变通可用 | 无官方 App 动作（未落地）。变通：iOS 快捷指令「打开文件/打开 URL」指向固定文件或直链，再分享到星坞；Android 同理用文件管理器的快捷方式。不要声称有官方一键动作 |
| 局域网联机加入 | ✅ 试验性 | 同一 Wi-Fi：房主建房显示 4 位配对码，加入者搜房间（mDNS `_stardock._tcp`）输码加入；搜不到时 Android/电脑版可手动输 `IP:端口` + 配对码（iOS 手动 IP 未落地）。明文传输，只在可信 Wi-Fi 用 |
| 热点直连 | ⚠️ 变通可用 | 无路由器时一台开热点、另一台连上，再按局域网联机走；热点可能拦组播，搜不到就手动 IP（Android/电脑版）。非星坞专属功能 |
| USB 文件兜底 | ⚠️ 系统变通 | 电脑 USB 连手机拷文件到「文件/下载」目录，再 App 内导入。无网、无分享通道时的最后兜底 |

联机页面 API：`window.StarDockLAN` 的 `send(data[,to])` / `broadcast(data)` /
`onMessage(cb)` / `peers()` / `state()`，另有 `stardock-lan` DOM 事件；
建房/加入由 App 原生 UI 完成，页面只管连上之后玩什么。
`available` 为假时页面必须明确提示先在星坞内建房/加入，不静默失败。
示例：仓库 `examples/lan-party.html`。

## 失败时自动推荐下一种（AI 执行，不要让用户自己想）

分享打不开 → App 内选文件导入 → 还不行换单文件 `.html`/粘贴代码 →
链接导入 → USB 拷文件兜底。联机搜不到房间 → 同 Wi-Fi/关 VPN/避开
访客网络与 AP 隔离 → 手动 `IP:端口` + 配对码（Android/电脑版）→
热点直连 → 仍不行就先单机验收内容，联机另约。每一步只给一个动作，
做完再给下一步。

## 边界

- 不索要签名证书、p12、keystore、账号密码或验证码；不指导绕过
  权限确认、签名或系统保护。
- 未落地功能（`stardock://` 深链、星坞内扫码、官方快捷指令动作、
  iOS 手动 IP）必须标注，不得编造已支持。
- 联机为试验性明文传输：只在可信家庭 Wi-Fi 用，配对码不要发给
  不在场的人，不传敏感数据。
- 商业使用引导联系作者书面授权（仓库 Issue 模板），不公开私人联系方式。

## English summary

On-phone flow: describe it in one sentence → AI writes a single-file,
mobile-first `index.html` (viewport-fit=cover, safe-area vars, ≥44px
targets, no build step/CDN by default) → self-check → deliver something
importable in one tap (share/open-with, in-app import, URL, clipboard or
paste-code; all shipped). Whole sites ship as `.stardock` packages
(ZIP + root `manifest.json`, `formatVersion: 1`, `name` required,
permissions default-deny — see `docs/stardock-package.md`; pack/check with
`tools/pack-stardock`). LAN multiplayer is experimental: same Wi-Fi,
mDNS `_stardock._tcp` discovery + 4-digit pairing code, manual
`IP:port` fallback on Android/desktop, plaintext — trusted Wi-Fi only,
via `window.StarDockLAN`. Not yet shipped, never promise them:
`stardock://` deep links, in-app QR scanning, official Shortcuts actions,
manual IP on iOS — use the share/URL/QR-to-download workarounds in
`docs/quick-import.en.md` instead. Personal use free; commercial use
requires the author's written authorization.
