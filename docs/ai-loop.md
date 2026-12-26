# AI 创作闭环：一句话 → 生成 → 检查 → 打包 → 扫码预览 → 分享发布

星坞**不内置 AI**，也不绑定任何一家模型。闭环的每一环都由外部 AI +
星坞本地工具完成：AI 负责「想和写」，星坞负责「查、包、送、发」，
用户只做两件事——说一句话、在手机上点确认和验收。

```
① 一句话需求
      │
② AI 生成 HTML（Skill / 万能指令包 / MCP 客户端，三条入口任选）
      │
③ 自动检查 stardock-cli check ──error──▶ 回给 AI 修复（整份重发）
      │ 通过（评分 + 权限差集 + 安全/兼容/体积报告）
④ 打包 stardock-cli pack（自动推断权限、生成 manifest、provenance 溯源）
      │
⑤ 二维码手机预览 preview / 电脑版 DevPush ──▶ 手机确认导入 ──▶ 真机验收
      │                                            ▲ 不满意：反馈现象，
      │                                            └─ 回到 ② 整份重发、版本递增
⑥ 分享发布 share 链接 / 直接发 .stardock（公开投稿通道已关闭，精选仅官方渠道发布）
```

## 三条生成入口（按 AI 能力降级，见 [ai-compat.md](ai-compat.md)）

| 入口 | 适合谁 | 闭环完整度 |
|---|---|---|
| MCP（[mcp.md](mcp.md)） | 支持 MCP 的桌面 AI 客户端 | 全自动：AI 直接调 check/pack/preview/share 工具 |
| Skill（`skills/stardock-mobile` / `stardock-desktop`） | 支持 Skill 的助手 | AI 读规范生成，本地跑 CLI 检查打包 |
| 万能指令包（`skills/universal-prompt.md`） | 豆包/Kimi/通义/DeepSeek 等聊天 AI | 粘贴即懂规范；能发文件交付 `.stardock`，不能则代码块粘贴导入 |

三条入口交付标准一致：单文件优先、零 CDN、带 charset 与
`viewport-fit=cover`、移动优先、安全区兜底、权限按实际声明、
交付前自检。区别只在「谁来跑检查和打包」——MCP/Skill 由 AI 跑，
万能指令包由用户或 AI 在电脑上跑 CLI，或直接粘贴导入跳过打包。

## ③ 自动检查：打包前的硬门禁

`tools/stardock-cli check <文件夹|单文件.html|.zip|.stardock> [--json] [--strict]`

报告分五类，每条带代码、文件:行与修复方向；评分 100 起扣
（error −15 / warn −4 / info −1），error 不清零不打包（`--force` 除外）：

| 类别 | 查什么 | 典型 error |
|---|---|---|
| 结构 | 入口存在、路径穿越/符号链接/重复条目 | 入口缺失、含符号链接 |
| manifest | 格式版本、名称、图标 ≤1MB、主题色、权限枚举 | 图标超限、名称为空 |
| 权限差集 | 静态推断实际用到的权限 vs 声明：**用到未声明 = 运行时被默认拒绝**；声明未用到 = 最小权限警告 | 用了定位却没声明 `location` |
| 兼容 | viewport/charset/安全区、外部 CDN 依赖、失效本地引用、绝对路径、`window.StarDock(LAN)` 存在性检测、100vh/hover-only | 缺 viewport、引用文件不存在、明文 http 子资源 |
| 体积 | 总量（200MB 推送上限）、单文件、图片、文件数 | 总量超 200MB |
| 安全 | 硬编码密钥（报告脱敏不回显）、`.env`/`.key` 进包、`eval`、innerHTML 拼接面、iframe 无 sandbox、外部脚本无 SRI、明文 ws/http、敏感权限+联网组合 | 密钥进包、`eval()` |
| 溯源 | `.stardock` 的 `provenance.packageSha256` 复算比对 | 哈希不一致（被篡改/改后未重打包） |

**权限推断**（`stardock-cli infer`）是启发式静态扫描：`fetch`/外部子资源→
`network`，`StarDockLAN`→`lan`，`localStorage`/`indexedDB`/cookie→
`storage`，`getUserMedia` 按约束分 `camera`/`microphone`（约束不明保守
双报），`geolocation`→`location`，`clipboard`、`a[download]`/
`createObjectURL+download`、`Notification` 同理。每项附证据（文件:行+规则）
供人/AI 复核。注释/说明文字不算用法；动态拼接调用可能漏报——推断是
**建议声明集**，最终按最小权限人工确认。推断与声明的差集就是 AI 修复
清单：`--json` 输出可直接喂回 AI 迭代。

## ④ 打包：manifest 自动生成，身份不编造

`tools/stardock-cli pack <路径> [-o 输出.stardock] [--author 作者] [--source ai-skill]`

1. 先按「将要生成的 manifest」预检，error 拦截；
2. 生成/合并 `manifest.json`：名称取 `<title>`、简介取 meta description、
   主题色取 meta theme-color、图标自动识别 `icon.png/svg` 等、入口自动
   判定、权限取推断集（与已有声明取并集，`--exact-permissions` 严格
   等于推断集）、用到联机自动标 `lan.supported`；
3. **author/id/license 等身份字段绝不编造**，只写用户显式给的；
4. 调 `tools/pack-stardock` 正式打包并写 provenance（source/createdAt/
   packageSha256 自动计算），打包后自动 `--check` 复核。

单独生成 manifest 用 `stardock-cli manifest <路径> [--write]`。
源文件夹不被修改（`--write` 除外）。普通包默认不加密、不设限；
加密仅官方精选场景，见 [package-encryption.md](package-encryption.md)。

## ⑤ 二维码手机预览：真机验收不可跳过

两条通道同协议（`stardock://import?url=…` 深链 + 一次性下载）：

- **电脑版 DevPush**（已有）：局域网直推/扫码/热同步，见
  [dev-to-phone.md](dev-to-phone.md)，适合边改边看；
- **CLI preview**（本线新增）：`stardock-cli preview <包|文件夹|单文件.html>`
  起一次性 token HTTP 服务，终端打印二维码（零依赖编码，移植自电脑版
  实现并逐格比对一致）与深链。文件夹/单文件会先自动打包。下载一次或
  TTL（默认 600 秒）到期即失效，支持 Range 断点续下。

共同边界：局域网**明文**传输，只在可信 Wi-Fi 用，二维码不截图外发；
手机扫码后仍弹确认（名称/来源/大小/权限），**确认永远由用户本人点，
AI 与工具不能也不应替用户确认**；单包 ≤200MB。

真机验收三件事（与万能指令包话术一致）：①首屏对不对；②点按/滑动
顺不顺；③刘海/灵动岛/底部有没有遮挡。不满意把现象（或截图）发回
AI，整份重发、版本号递增，回到 ③ 重新过门禁——不让用户自己改代码。

## ⑥ 分享发布：三种形态，按受众选

`tools/stardock-cli share [包.stardock] [--url https直链] [--id 精选id] [--qr]`

| 形态 | 做法 | 对方体验 |
|---|---|---|
| 直接发包 | 把 `.stardock` 发到微信/文件传输 | 用星坞打开 → 权限确认 → 导入 |
| 托管直链 | 包放 https 直链 + `share --url` 生成落地页链接 | 落地页预览（明示来源域名）→「在星坞打开」深链导入；没装星坞的人看到安装入口 |
| 本地预览卡 | `share` 只带名称/作者/简介 | 如实标注链接不含文件，须另行发包 |
| 官方精选 | 仅官方渠道发布（须 `.stardock` + provenance 齐全；公开投稿已关闭） | 精选目录 `share/?id=` 链接，一键导入 |

链接格式与安全规则见 [share-card.md](share-card.md)：`url` 只接受
https 且以 `.html/.htm/.zip/.stardock` 结尾，参数限长，落地页防 XSS
渲染。转分享时只更新 provenance 的 `sharedBy/sharedAt` 不改变内容
哈希；改版重新打包应递增 version 并把上一版哈希填 `parentSha256`
形成谱系（见 [stardock-package.md](stardock-package.md)）。

## 角色与边界

- **用户**：一句话需求、手机确认、真机验收、决定分享给谁。
- **外部 AI**：生成与修复代码；经 MCP/Skill 时顺带跑检查打包。
  不得编造作者身份/哈希/签名，不得替用户确认导入。
- **星坞工具链**（CLI/MCP/电脑版）：推断、检查、打包、预览、链接。
  全部本地运行，不上传内容、不收集数据、不内置模型、不需要 API Key。
- **星坞 App**：导入确认（权限/provenance 明示）、隔离运行、
  未声明内容默认拒绝敏感权限。权限确认不是完整沙箱，边界见
  仓库根 `SECURITY.md`。

## 补齐的回路环节

- **截图推断** `stardock-cli screenshot <截图.png>`：本地像素统计
  推断尺寸/方向/主色板/themeColor 候选/明暗与安全区贴边风险
  （JPEG 仅尺寸），不上传、不内置模型。
- **不兼容 API 专项** `stardock-cli compat-api <路径>`（也并入
  `check`）：WebUSB/蓝牙/File System Access/SharedArrayBuffer/
  裸 import/Node 内置/JSX 等在容器不存在或行为不同的 API，
  每条给替代方案；error 级不清零不打包。
- **GitHub/Vite/React 导入** `stardock-cli import <github URL|目录>
  [--build]`：识别 Vite/CRA/Next/静态站；有 dist 直接打包并把
  绝对路径改相对；未构建拒绝并给构建指引（绝不塞未打包源码）；
  `--build` 执行仓库 npm 脚本，只对可信仓库。GitHub 只走
  codeload 官方归档。
- **Fork/Remix 来源链** `stardock-cli fork <父包> <工作目录>` 解包
  并记录 `.stardock-fork.json`，之后 `pack` 自动把
  `parentSha256/forkedFrom*` 写进 provenance；`lineage` 查看。
  加密包不可 Fork。
- **反馈包回传 AI** `stardock-cli feedback <路径> --log 日志
  --screenshot 截图 --note 现象`：检查报告+不兼容 API+日志+
  截图（含推断）+`PROMPT-FOR-AI.md` 打成 zip，发回 AI 整份修复。
- **一条龙** `stardock-cli loop <路径> [--preview]`：
  check→pack→share 链接，error 停在 check 并给修复清单。
- **模板起项目** `stardock-cli scaffold <目录> --template
  blank|game|tool|lan [--dev]`：零外部资源模板（index.html +
  manifest + 图标），`--dev` 建完立即一键全链；MCP 对应
  `stardock_scaffold`。
- **一键开发** `stardock-cli dev <路径> [--preview] [--json]`：
  check→pack→share 一条命令，输出步数/每步耗时统计与交接状态；
  MCP 对应 `stardock_dev`。本地实测（game 模板）：scaffold 约
  0.19s，dev 3 步约 92ms（check 2.5ms / pack 87ms / share 2ms），
  agent 手工命令数 3→1。
- **热重打包** `stardock-cli watch <路径>`：轮询文件变化、防抖后
  自动 check+pack（`--once`/`--max-runs` 供 CI）；只重打包不推送，
  推手机仍走 DevPush/扫码预览。
- **统一交接** `stardock-cli handoff [--discover] [<交接.json>|<包>]`：
  能力互发现地图（`stardock.capabilities/1`，CLI 22 子命令 ↔ MCP
  20 工具对照）与交接状态（`stardock.handoff/1`）；scaffold/dev/
  watch 均可 `--handoff-file` 落盘，手机/桌面/PWA 的日志回传与
  交接指令用 `stardock-handoff` JSON 块，换工具/agent 不用
  重复交代环境。两种形态不得混用（定版见
  [skill-mcp-standard.md](skill-mcp-standard.md) §2）：本地状态
  交接可含本地路径、只在本机流转且永不带 preview token；
  可分享交接块只含名称级状态，不含路径/地址/凭据。

## 现状与路线

已落地：三条生成入口、CLI 全套 22 子命令（infer/manifest/check/
pack/preview/share/qr/screenshot/compat-api/import/fork/lineage/
feedback/loop/inspect/diff/verify/doctor/scaffold/dev/watch/handoff）
+ 自测、MCP server（20 工具）、电脑版 DevPush 扫码/热同步与命令
面板/最近重推/统一交接、手机剪贴板一键导入提示/最近导入/日志
回传、分享落地页。未做（按价值排序）：

1. 电脑版内嵌「检查报告」面板与一键修复提示（复用 CLI 规则）；
2. `watch` 自动推送到手机（现只重打包，推送走 DevPush/扫码）；
3. 精选发布仅走官方渠道（公开上传与投稿审核通道已关闭展示）；
4. 检查规则扩充：无障碍（点按目标/对比度）、性能预算（首屏资源）、
   LAN 协议用法校验（房间/消息形状）。

English summary: StarDock ships no built-in AI. External AIs generate
HTML via MCP, Skills, or the universal prompt pack; `tools/stardock-cli`
then infers permissions with evidence, runs a gated check (structure /
manifest / permission diff / compatibility / size / security /
provenance), auto-generates the manifest (never inventing author
identity), packs a `.stardock` with provenance, serves a one-time
LAN QR preview (`stardock://import` deep link, in-app confirmation
always by the user), and builds share links. Errors loop back to the
AI for a full resend with a bumped version.
