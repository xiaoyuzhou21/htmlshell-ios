---
name: stardock-mobile
description: Help users on their phone quickly write, debug and package HTML for 星坞 StarDock (iOS/Android) and get it into the app for acceptance — write single-file HTML first, but deliver a .stardock package by default (docs/stardock-package.md, formatVersion 1, with provenance; bare HTML is unrestricted and given whenever the user asks, official curated listing requires .stardock), import via share sheet / open-with / in-app import / URL / clipboard / paste, LAN room joining (mDNS _stardock._tcp + 4-digit pairing code, manual IP:port on Android/desktop). Use when the user mentions 星坞, StarDock, 在手机上写 HTML, 把网页导入星坞, .stardock 打包, or 快速导入/扫码/分享导入. Chinese by default; English summary included.
---
> 聊天 AI（豆包/Kimi/通义/DeepSeek 等）不适配 Skill 时，用万能指令包 `skills/universal-prompt.md` 粘贴替代，见 `docs/ai-compat.md`。


# 星坞 StarDock 手机端 Skill

目标：用户只在手机上跟 AI 说一句话，AI 写好 HTML → 打包成 `.stardock`
→ 给出**能直接点开导入星坞验收**的交付物，全程不碰电脑、不配环境。
中文默认，英文摘要在文末。

- 仓库：https://github.com/xiaoyuzhou21/htmlshell-ios
- 安装页：https://xiaoyuzhou21.github.io/htmlshell-ios/
- 快速导入全攻略：仓库 `docs/quick-import.md`
- 包格式正式规范：仓库 `docs/stardock-package.md`（以它为准）
- 联机协议：仓库 `docs/lan-protocol.md`
- 电脑端开发/模拟预览：仓库 `skills/stardock-desktop/SKILL.md`

星坞是空壳容器：默认不预装网页，用户导入自己的 HTML 后直接运行；
多开配置各自独立存储。非商业许可：个人自用免费，商业使用须联系作者书面授权。

## 默认交付 .stardock（HTML 不受限制）

官方默认格式是 `.stardock`，AI 交付默认就给 `.stardock` 包——
哪怕内容只有一个 HTML 文件，也打成包再发，一般不必同时附裸 HTML。
但口径要说清，不要写成禁止裸 HTML：

- **本质一样**：`.stardock` 就是 HTML 整站 + 一份 `manifest.json`，
  内容与运行效果和裸 HTML 没区别；裸 HTML / 普通 ZIP 照常导入运行，
  不限制、不降级。用户明确要 HTML 文件、源码或粘贴代码时照给，
  不劝阻、不说教；当前环境发不了文件附件时，说明后用 HTML/粘贴代码
  交付也完全可以。
- **为什么默认给包**：带图标、名称与版本号，导入前有权限确认清单
  （未声明默认拒绝），联机应用有联机标记，整站多文件收成一个文件，
  还有 provenance 溯源（作者/来源/打包时间/内容哈希），转分享给
  别人时对方能看清来路、验内容有没有被改。星坞 App 内分享也默认
  打包成 `.stardock`，口径一致。
- **官方上架须包格式**：将来上架官方精选才要求 `.stardock` 包
  （并应填 provenance）；日常自用、分享 HTML 不受任何限制。
- **provenance 填写**（规范见 `docs/stardock-package.md`）：
  `source` 填 `ai-skill`；`author` 只写用户提供或同意的显示名，
  不知道就省略，绝不编造身份、不填真实姓名/邮箱/设备标识；
  `packageSha256` 必须由打包工具按规范计算，算不了宁可省略该
  字段，绝不手编哈希；`sharedBy` 只在转分享给他人且经分享者
  同意时填。哈希只能证明内容未被改，不能证明作者身份，
  话术里不得把包说成「官方认证/来源可信」。

## 极简流程（默认就走这条）

1. **问清一句话需求**，缺信息先按最常用默认做，不要连环追问。
2. **写单文件 `index.html`**（CSS/JS 全内联，见下节规范）。只有整站多文件
   （图片/音频/多页面）才做多文件目录。
3. **自检一遍**（见「调试」清单），再交付，不把明显报错甩给用户。
4. **默认交付 `.stardock` 包**（见「打包」与「交付话术模板」）：
   单文件也打成包，只发一个包文件；用户点开 → 分享/用星坞打开
   （Android 点开不顺时进星坞 App 内选文件导入），核对名称/权限/
   来源后确认导入。用户明确要裸 HTML/源码/粘贴代码，或有直链想
   链接导入时，照其意愿给，不必坚持包格式。
5. **验收**：让用户在星坞里打开看三件事——首屏对不对、点按/滑动顺不顺、
   刘海/灵动岛/底部有没有遮挡。用户反馈问题，改完**整包重发**
   （版本号递增，provenance 的 `parentSha256` 可指向上一版哈希），
   不要让用户自己改代码；重新导入会覆盖该配置，数据隔离在配置内。

## 手机开发一条龙（便捷入口，AI 主动引导用户用）

> 状态：下列入口自 iOS 3.21.0 / Android 1.19.0 起提供；用户若
> 还在旧版，用「极简流程」的分享/粘贴导入兜底，并提示更新。

1. **复制即导入**：AI 发完整 HTML 代码块（或导入链接）→ 用户复制 →
   切回星坞主页。Android 主页「开发者便捷」卡自动识别剪贴板
   HTML/链接并显示标题，一键导入（可忽略这段，忽略后同内容不再提示）；
   iOS 在「别处复制后回到星坞主页」时弹一键导入提示（判定不读
   剪贴板内容，点导入后才读；冷启动只对疑似导入链接提示）。
   两端导入前都走原确认流（覆盖确认/未声明权限说明/.stardock
   权限清单），绝不静默覆盖——AI 话术要说清这一点。
2. **最近导入一键重开**：主页「开发者便捷」列最近导入（名称+来源），
   点按直接重开对应配置，不用去多开列表翻。改版重导同一配置会自动
   顶到最前。验收时让用户从这里重开最新版，避免开错旧配置。
3. **日志一键回传**：出问题时让用户点主页「复制开发日志回传 AI」
   或设置→操作日志「复制回传AI/分享日志」，把整段粘贴回来。
   回传是标准格式（见下节交接协议）：机器可读交接块 + 环境 +
   最近导入 + 日志尾。AI 收到后直接定位、整包重发，不要再问
   机型/版本/导入方式——交接块里都有。
4. **交接指令一键复制**：主页「复制交接指令」生成带交接块的
   接续指令，粘贴到任意聊天 AI / CLI / MCP 客户端即可换工具
   继续同一件事，用户只需补一句需求。

## 工具间交接协议（handoff v1，CLI↔MCP↔桌面↔手机↔PWA）

所有工具/agent 之间无缝衔接靠交接协议（定版见仓库
`docs/skill-mcp-standard.md` §2）：可分享形态是一段
` ```stardock-handoff ` 围栏里放一个 JSON 对象（名称级状态，
手机端日志回传与交接指令、桌面/PWA 的日志导出用它）；CLI/MCP
的任务输出另有本地状态形态 `stardock.handoff/1`（可含本地
路径、只在本机 agent 间流转，不得原样外发）。两种形态不得
混用字段；任何一端收到先解析它，再动手。

```stardock-handoff
{"format":"stardock-handoff","version":1,"kind":"dev-log","platform":"Android","appVersion":"1.19.0","profile":"默认","entry":"index.html","recentImports":[{"name":"我的应用","source":"clipboard","at":1766800000000}],"nextAction":"fix-and-redeliver","deliver":"stardock-package"}
```

- 字段：`format` 固定 `stardock-handoff`；`version` 协议版本（当前 1，
  不认识的高版本也要尽力读已知字段）；`kind` = `dev-log`（日志回传）
  / `handoff`（交接指令）/ `delivery`（交付回执）；`platform` =
  `iOS`/`Android`/`desktop`/`pwa`/`cli`/`mcp`；`appVersion` 星坞版本；
  `profile` 配置显示名；`entry` 入口文件；`recentImports` 最近导入
  （名称+来源+时间戳，最多 3 条，来源只写类别不写完整链接）；
  `nextAction` 期望下一步（如 `fix-and-redeliver`/`continue-dev`）；
  `deliver` 期望交付形态（`stardock-package`/`html`）。
- **接续规则**：收到交接块的 agent 不重复问环境；按 `nextAction`
  直接做；交付时附**新的**交接块（`kind:"delivery"`，更新
  platform/appVersion/recentImports），下一个工具凭它继续。
- **安全红线**：交接块里绝不放密码/验证码/签名材料/设备标识/
  完整下载链接/用户隐私；日志正文放在交接块之后（手机端已截尾
  并脱敏），不要塞进 JSON。
- **各端角色**：手机（iOS/Android）产生 `dev-log`/`handoff` 并消费
  `delivery` 验收；桌面/PWA 同形产生与消费；CLI（`tools/stardock-cli`、
  `tools/pack-stardock`）打包校验后输出 `delivery` 交接块；MCP
  （`tools/stardock-mcp`）把交接块作为工具结果的一部分返回，
  上层 agent 原样透传给下一端。用户手动搬运时只需整段复制粘贴，
  不需要理解 JSON。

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
  ③ 权限确认弹窗是否点了拒绝；④ 临时换单文件 `.html` 导入验证
  是内容问题还是打包问题（诊断手段，修好后仍默认交付 `.stardock`）；
  ⑤ 仍不行带机型/系统/星坞版本去仓库 Issues。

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
  "license": "MIT",
  "provenance": {
    "author": "用户同意的显示名（不知道就省略）",
    "source": "ai-skill",
    "createdAt": "2026-12-25T06:48:00Z",
    "packageSha256": "<由打包工具计算，勿手填；算不了就省略>"
  }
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
- provenance（溯源，推荐填）：`{author, source, createdAt,
  sharedBy, sharedAt, packageSha256, parentSha256}`，字段与哈希
  算法以 `docs/stardock-package.md` 为准。`source` 枚举
  `app`/`ai-skill`/`website`/`cli`/`manual`/`unknown`，AI 打包填
  `ai-skill`；转分享只更新 `sharedBy`/`sharedAt` 不破哈希，
  内容改版重算哈希并把旧哈希填 `parentSha256`。
- 有电脑/终端时用仓库工具打包校验（自动算 `packageSha256`）：
  `tools/pack-stardock <文件夹> -o my-app.stardock --provenance source=ai-skill`
  （可再加 `--provenance author=显示名`），
  `tools/pack-stardock --check my-app.stardock` 校验含哈希一致性。
  纯手机场景 AI 直接生成 ZIP 并改后缀为 `.stardock` 即可，
  生成前按上表逐项自检 manifest；哈希算不了就省略
  `packageSha256`，不要编造。

## 交付话术模板（默认 .stardock 版，照此填空）

> 做好了：**《应用名》v1.0.0**，一个 `.stardock` 包，点开文件 →
> 分享/用星坞打开 → 核对名称、权限（storage）和来源后确认导入
> 就能用（Android 若点开没反应，进星坞 App 内导入选这个文件）。
> 包里带图标、版本和溯源信息（AI 打包，哈希指纹 `a3ec3065…`），
> 以后转分享给别人对方也能看清来路；将来想上架官方精选也是这个
> 格式。打开后帮我看三件事：首屏对不对、点按顺不顺、有没有被
> 刘海/底部遮挡，有问题告诉我，我改完重发新版包。
> （想要裸 HTML 文件或源码也行，说一声就发。）

填空要点：权限逐项说人话（如 storage=本地存数据、lan=局域网联机）；
哈希指纹只在真算出 `packageSha256` 时写前 8 位，没算就整句删掉，
不编造；不说「官方认证/绝对安全」，哈希只证明内容没被改。
用户明确要 HTML 时话术换成：「这是 HTML 文件，点开分享到星坞
或在星坞内粘贴代码导入都能用，和包版内容一样。」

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
| 局域网联机加入 | ✅ 试验性 | 同一 Wi-Fi：房主建房显示 4 位配对码，加入者搜房间（mDNS `_stardock._tcp`）输码加入；搜不到时 Android/电脑版可手动输 `IP:端口` + 配对码（iOS 手动 IP 未落地）。LAN v2 加密分级（扫码已验证/手动码未验证/旧端明文标注），只在可信 Wi-Fi 用 |
| 热点直连 | ⚠️ 变通可用 | 无路由器时一台开热点、另一台连上，再按局域网联机走；热点可能拦组播，搜不到就手动 IP（Android/电脑版）。非星坞专属功能 |
| USB 文件兜底 | ⚠️ 系统变通 | 电脑 USB 连手机拷文件到「文件/下载」目录，再 App 内导入。无网、无分享通道时的最后兜底 |

联机页面 API：`window.StarDockLAN` 的 `send(data[,to])` / `broadcast(data)` /
`onMessage(cb)` / `peers()` / `state()`，另有 `stardock-lan` DOM 事件；
建房/加入由 App 原生 UI 完成，页面只管连上之后玩什么。
`available` 为假时页面必须明确提示先在星坞内建房/加入，不静默失败。
示例：仓库 `examples/lan-party.html`。

## 失败时自动推荐下一种（AI 执行，不要让用户自己想）

分享打不开 → App 内选文件导入 `.stardock` → 还不行换单文件
`.html`/粘贴代码（HTML 本就不受限制，临时或长期用都可以）→
链接导入 → USB 拷文件兜底。联机搜不到房间 → 同 Wi-Fi/关 VPN/避开
访客网络与 AP 隔离 → 手动 `IP:端口` + 配对码（Android/电脑版）→
热点直连 → 仍不行就先单机验收内容，联机另约。每一步只给一个动作，
做完再给下一步。

## 边界

- 不索要签名证书、p12、keystore、账号密码或验证码；不指导绕过
  权限确认、签名或系统保护。
- 未落地功能（星坞内扫码、官方快捷指令动作、iOS 手动 IP）必须
  标注，不得编造已支持。`stardock://` 深链已落地（导入/加入前
  弹确认）。开发者便捷入口（剪贴板一键导入提示/最近导入重开/
  日志回传/交接指令）自 iOS 3.21.0 / Android 1.19.0 起提供，
  旧版按上文标注并给兜底流程。
- 联机为试验性 LAN v2 加密分级：只在可信家庭 Wi-Fi 用，配对码不要发给
  不在场的人，不传敏感数据。
- 商业使用引导联系作者书面授权（仓库 Issue 模板），不公开私人联系方式。
- provenance 如实填写：不编造作者身份与哈希，不把哈希说成身份
  证明或官方认证；`sharedBy` 未经分享者同意不填。

## English summary

On-phone flow: describe it in one sentence → AI writes a single-file,
mobile-first `index.html` (viewport-fit=cover, safe-area vars, ≥44px
targets, no build step/CDN by default) → self-check → **deliver a
`.stardock` package by default**, even for a single file. `.stardock`
is the official default format (icon, name, version, permission
confirmation, LAN marking, provenance traceability; in-app sharing
also packages as `.stardock`, and future official curated listing
requires it), but it is essentially the same HTML site plus a
manifest — bare HTML/ZIP import unrestricted, so hand over HTML,
source or paste-code whenever the user asks. Packages are ZIP + root
`manifest.json`, `formatVersion: 1`, `name` required, permissions
default-deny, with `provenance` (`source: "ai-skill"`, author only
as a user-approved display name, `packageSha256` computed by the
packer, never fabricated; a hash proves content integrity, not
identity — see `docs/stardock-package.en.md`; pack/check with
`tools/pack-stardock --provenance source=ai-skill`). Import via
share/open-with, in-app import, URL, clipboard or paste-code. LAN multiplayer is experimental: same Wi-Fi,
mDNS `_stardock._tcp` discovery + 4-digit pairing code, manual
`IP:port` fallback on Android/desktop, LAN v2 tiered encryption — trusted Wi-Fi only,
via `window.StarDockLAN`. Not yet shipped, never promise them:
in-app QR scanning, official Shortcuts actions, manual IP on iOS —
use the share/URL/QR-to-download workarounds in
`docs/quick-import.en.md` instead (`stardock://` deep links have
shipped, always confirm-first). Developer shortcuts (clipboard
one-tap import hint, recent-import reopen, dev-log copy/share back
to AI, copyable handoff instruction) are implemented for the next
release. Cross-tool handoff uses the standard `stardock-handoff`
v1 block (one JSON object in a fenced block: kind/platform/
appVersion/profile/entry/recentImports/nextAction/deliver) shared
by phone, desktop, PWA, CLI and MCP — parse it first, never
re-ask the environment, attach a fresh block on delivery, and
never put secrets, device ids or full URLs in it. Personal use
free; commercial use requires the author's written authorization.

Host capability API: `window.StarDock` (capabilities/haptics/vibrate/keepAwake/device/share/openExternal; same shape on iOS/Android/desktop, unsupported returns false — always feature-detect).
