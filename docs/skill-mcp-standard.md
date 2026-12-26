# Skill / MCP 接入标准（定版）

星坞 StarDock 的 Skill、MCP server、CLI 与各端 App 之间如何接入与
交接，以本文为单一事实源。包格式本身见
[stardock-package.md](stardock-package.md)，MCP 接入操作指南见
[mcp.md](mcp.md)，Skill 导入见 [skill-import.md](skill-import.md)，
兼容测试集见 [compat-testset.md](compat-testset.md)。

星坞不内置 AI、不调用任何模型、不上传数据：Skill 给外部 AI
「规范」，MCP 给外部 AI「手」（本地工具），万能指令包
（`skills/universal-prompt.md`）给没有 Skill/MCP 的聊天 AI
「一段粘贴文本」。三者是同一闭环的不同入口，规范口径不得分叉。

**防漂移门禁**：本文 §3 工具表、§2 交接字段表与代码自动对表——
`python3 tools/check-skill-mcp.py`（含
`tools/test-skill-mcp.py` 自测）。工具清单、参数、只读标注、
交接字段、能力地图、现行文档里的工具数量任一与代码不一致，
检查直接失败。改工具先改代码，再同步本文与
[mcp.md](mcp.md)、桌面 Skill 清单，过门禁才算完成。

## 1. 能力互发现 `stardock.capabilities/1`

任何 agent 接手前先发现能力，不要猜工具名：

- CLI：`stardock-cli handoff --discover --json`
- MCP：`stardock_handoff` 传 `{"discover": true}`

返回 `schema: "stardock.capabilities/1"`，含 CLI 名称/版本、
MCP 工具名全集、`STARDOCK_MCP_ROOTS` 说明、`handoffSchema`，
以及逐能力的对照表 `capabilities[]`（`id` / `label` / `cli`
示例命令或 `null` / `mcp.tool` 或 `null`）。`mcp: null` 表示
仅 CLI：`watch`（长驻监听，不适合 MCP 请求模型）、`doctor`
（本地自检）、`qr`（终端二维码）。`cli: null` 表示仅 MCP：
`preview-stop`（取消后台预览端口；CLI preview 前台等待、
Ctrl-C 取消）。能力地图必须覆盖 CLI 全部子命令与 MCP 全部
工具——新增子命令/工具不进地图，门禁失败。

## 2. 交接协议 `stardock.handoff/1`（定版）

交接有两种形态，**不得混用字段**：

| | A. 本地状态交接 | B. 可分享交接块 |
|---|---|---|
| 标识 | `schema: "stardock.handoff/1"` | `format: "stardock-handoff"`, `version: 1` |
| 载体 | CLI/MCP 输出内嵌 `handoff` 对象，或 `--handoff-file` / `handoffFile` / `writeTo` 落盘的 `.json` 状态文件 | 聊天文本里 ` ```stardock-handoff ` 围栏内的 JSON 对象 |
| 产生方 | `scaffold` / `dev` / `watch` / `handoff`（CLI 与 MCP 同形） | 手机/桌面/PWA 的日志回传与交接指令 |
| 内容级别 | 本地状态：**可含本地路径**（`source.path`、`package.path`），只在本机 agent/工具间流转，**不得原样发到公开渠道** | 名称级状态：只有名称/类别/时间戳，**绝不含路径、地址、完整链接、存储内容、凭据、设备标识** |
| 消费方 | 下一个 agent/工具读它知道状态、产物在哪、下一步动作 | 任意聊天 AI / CLI / MCP 客户端粘贴接续 |

### 2.1 本地状态交接字段（`stardock.handoff/1`）

<!-- skill-mcp:handoff-fields:start -->
| 字段 | 含义 |
|---|---|
| `schema` | 固定 `stardock.handoff/1` |
| `generatedAt` | 生成时间，UTC ISO 8601（`YYYY-MM-DDTHH:MM:SZ`） |
| `producer` | `{kind: cli\|mcp, name, version}`，产生方工具与版本 |
| `state` | 状态：`scaffolded` / `packed` / `shared` / `previewing` / `previewed` / `inspected` / `failed-<stage>`（如 `failed-check`） |
| `ok` | 本步是否成功（布尔） |
| `source` | `{path}` 源项目本地路径，或 `null` |
| `package` | `{path, bytes?, packageSha256?}` 产物包信息，或 `null` |
| `share` | `{shareUrl, deepLink}` 分享链接，或 `null` |
| `preview` | 预览状态子集（`previewId`/`expiresInSec`/`downloaded`/`expired`/`cancelled`）+ 说明，或 `null`；**深链与一次性 token 永不进交接**，需要扫码时重新 preview 生成 |
| `score` | 检查评分，或 `null` |
| `grade` | 检查等级，或 `null` |
| `counts` | 检查问题计数，或 `null` |
| `errors` | 错误清单（每项 `code`/`message`/`file`/`line`，至多 50 项） |
| `steps` | 分步执行记录，或 `null` |
| `totalMs` | 总耗时毫秒，或 `null` |
| `template` | scaffold 模板名，或 `null` |
| `nextActions` | 结构化下一步（见 §2.2） |
| `discover` | 能力发现入口双写：`{cli, mcp}` |
<!-- skill-mcp:handoff-fields:end -->

扩展字段（如 `inspect` 摘要、`watch` 统计）可附加在顶层；
消费方必须忽略未知字段，不得因多字段拒绝整份交接。读取校验：
文件须为合法 JSON 对象且 `schema` 以 `stardock.handoff/` 开头，
上限 1MB，不跟随符号链接；落盘须 `.json` 后缀、原子写、
不跟随符号链接。

### 2.2 `nextActions[]` 形状

每项：`{id, label, cli, mcp, requiresConfirmation}`——同一步
双写 CLI 命令字符串与 MCP `{tool, arguments}`，任一端可直接
执行；仅 CLI 的动作 `mcp: null`。会开局域网端口的 preview
动作必须 `requiresConfirmation: true`，且 MCP 参数含
`confirmLanExposure: true` 仅表示「执行前须向用户确认」，
不构成已获确认——agent 不得凭交接文件自行开端口。

### 2.3 可分享交接块字段（`stardock-handoff` v1）

`format` 固定 `stardock-handoff`；`version` 当前 1（不认识的
高版本也要尽力读已知字段）；`kind` = `dev-log`（日志回传）/
`handoff`（交接指令）/ `delivery`（交付回执）；`platform` =
`iOS`/`Android`/`desktop`/`pwa`/`cli`/`mcp`；`appVersion`
星坞版本；`profile` 配置显示名；`entry` 入口文件；
`recentImports` 最近导入（名称+来源类别+时间戳，最多 3 条，
来源只写类别不写完整链接）；`nextAction` 期望下一步；
`deliver` 期望交付形态（`stardock-package`/`html`）。
日志正文放在交接块之后（已截尾脱敏），不塞进 JSON。

### 2.4 接续规则（两形态通用）

收到交接的 agent 不重复问环境，按 `nextActions` / `nextAction`
直接做；交付时附**新的**交接（更新状态/版本/产物），下一个
工具凭它继续。交接里绝不放密码/验证码/签名材料/设备标识/
用户隐私；本地状态交接转交他人前先剥掉本地路径，改用
可分享交接块。

## 3. MCP 工具清单与参数规范

传输：stdio、换行分隔 JSON-RPC 2.0，不监听网络端口
（preview 的临时局域网端口除外）。生命周期：
`initialize`（协议版本协商，声明 tools/resources/prompts
能力）→ `notifications/initialized` → `tools/list` /
`tools/call`；`ping` 回空结果；未知方法回 `-32601`。
工具结果：`content[0].text` 为 JSON 字符串，同时给
`structuredContent` 对象；工具级错误回 `isError: true` +
人话原因，不中断会话。实现为零第三方依赖单文件 Python，
复用 `tools/stardock-cli` 逻辑，CLI 与 MCP 行为一致。

当前共 20 个工具。下表与代码自动对表（门禁见文首）：
「只读」列对应 `annotations.readOnlyHint`；参数列为
`inputSchema` 全部字段，必填单列。

<!-- skill-mcp:tools:start -->
| 工具 | 只读 | 必填 | 全部参数 |
|---|---|---|---|
| `stardock_scaffold` | — | `path` | `path`, `template`, `name`, `author`, `force`, `dev`, `out`, `share`, `handoffFile` |
| `stardock_dev` | — | `path` | `path`, `out`, `name`, `author`, `url`, `share`, `encrypt`, `keyOut`, `preview`, `confirmLanExposure`, `ttlSeconds`, `forkOf`, `handoffFile` |
| `stardock_handoff` | — | — | `path`, `discover`, `writeTo` |
| `stardock_infer_permissions` | ✅ | `path` | `path` |
| `stardock_check` | ✅ | `path` | `path` |
| `stardock_generate_manifest` | — | `path` | `path`, `name`, `author`, `description`, `version`, `id`, `exactPermissions`, `write` |
| `stardock_pack` | — | `path` | `path`, `out`, `name`, `author`, `description`, `version`, `id`, `source`, `exactPermissions`, `force`, `encrypt`, `keyOut` |
| `stardock_share_link` | ✅ | — | `path`, `name`, `author`, `desc`, `url`, `id`, `lang` |
| `stardock_preview` | — | `path`, `confirmLanExposure` | `path`, `confirmLanExposure`, `ttlSeconds` |
| `stardock_screenshot_infer` | ✅ | `path` | `path` |
| `stardock_compat_api` | ✅ | `path` | `path` |
| `stardock_import` | — | `path` | `path`, `out`, `name`, `author` |
| `stardock_fork` | — | `path`, `workdir` | `path`, `workdir` |
| `stardock_lineage` | ✅ | `path` | `path` |
| `stardock_feedback` | — | `path` | `path`, `out`, `logs`, `screenshots`, `note` |
| `stardock_loop` | — | `path` | `path`, `out`, `name`, `author`, `url`, `forkOf` |
| `stardock_inspect` | ✅ | `path` | `path` |
| `stardock_diff` | ✅ | `oldPath`, `newPath` | `oldPath`, `newPath` |
| `stardock_verify` | ✅ | `path` | `path` |
| `stardock_preview_stop` | — | — | `previewId`, `all` |
<!-- skill-mcp:tools:end -->

注：`stardock_handoff` 多数调用只读，但 `writeTo` 会落盘，
故整体不标只读；`stardock_generate_manifest` 仅 `write=true`
时落盘，同样不标只读。`stardock_preview_stop` 带
`destructiveHint`（取消预览端口）；`stardock_dev` /
`stardock_preview` 带 `openWorldHint`（可能开局域网端口）。

另暴露只读 Resources 与 Prompts（已实现，非预留）：

- Resources：`stardock://spec/workflow`、
  `stardock://spec/permissions`、`stardock://spec/safety`
  （静态规范摘要，不读磁盘文件）。
- Prompts：`stardock-create-app`、`stardock-fix-from-check`、
  `stardock-remix`。

### 3.1 参数通用规范

- **严格校验**：未知字段拒绝（`additionalProperties: false`），
  类型/必填/枚举/长度逐项校验；非法参数回 JSON-RPC
  `-32602`，与工具执行失败（`isError`）严格区分。
- **字符串限长**：路径类 ≤4096，`name` ≤60，`author` ≤80，
  `description`/`desc` ≤500，`version` ≤32，`id` ≤128，
  `url` ≤2048，`lang` ≤8，`note` ≤5000；数组
  （`logs`/`screenshots`）≤20 项、每项 ≤4096。
- **枚举**：`template` ∈ blank/game/tool/lan；`source` ∈
  cli/ai-skill/manual/website；`ttlSeconds` 整数 30–1800。
- **路径白名单**：所有入参路径（含 `out`、`handoffFile`、
  `writeTo`、`workdir`）必须位于允许根目录内——环境变量
  `STARDOCK_MCP_ROOTS`（`os.pathsep` 分隔），未设时默认为
  server 启动时工作目录；白名单外一律拒绝。未显式给 `out`
  时派生输出落在源路径旁（仍在根内），绝不落 server 的 cwd。
  输出路径是符号链接一律拒绝跟随写入；`out` 强制后缀
  （`.stardock` / `.zip` / `.json` 按工具）。
- **preview 确认**：唯一开网络端口的工具，须显式传
  `confirmLanExposure=true`；一次性随机 token、TTL 封顶、
  下载即失效、并发封顶 4 个、可 `stardock_preview_stop`
  提前取消；手机端仍弹导入确认，工具无法绕过。
- **无 shell、无 eval**：工具只做文件扫描/打包/链接生成，
  不执行包内代码、不跑仓库脚本（`stardock_import` 不联网、
  不执行构建脚本；GitHub URL 与 `--build` 只走 CLI）。
- **身份不编造**：`author`/`id` 只接受调用方显式传入；
  provenance 哈希由打包工具计算。
- **体积上限**：单文件文本扫描 ≤2MB、总量 ≤32MB、
  条目 ≤10000、包 ≤200MB；畸形输入给人话错误不崩会话。

## 4. Skill 交付规范

Skill（`skills/stardock-mobile`、`skills/stardock-desktop`）
与万能指令包交付应用时，统一按以下规范；两份 Skill 的正文
是操作细则，本文是口径定版，冲突时以本文与包格式规范为准。

### 4.1 默认交付 `.stardock`（HTML 不受限制）

- 官方默认格式是 `.stardock`：AI 交付默认给 `.stardock` 包，
  哪怕内容只有一个 HTML 文件，也打成包再发，一般不必同时
  附裸 HTML。包带图标/名称/版本号、导入前权限确认清单、
  联机标记与 provenance 溯源。
- 裸 HTML / 普通 ZIP 照常导入运行，不限制、不降级；用户
  明确要 HTML 文件、源码或粘贴代码时照给，不劝阻。当前
  环境发不了文件附件时，说明后用 HTML/粘贴代码交付。
- 官方精选收录须 `.stardock` 包格式（并填 provenance），
  且经官方渠道；不得宣称存在公开上传/投稿通道。
- provenance：`source` 按产生方填（Skill 交付填
  `ai-skill`）；`author` 只写用户提供或同意的显示名，
  不知道就省略，绝不编造身份、不填真实姓名/邮箱/设备标识；
  `packageSha256` 必须由打包工具按规范计算，算不了宁可
  省略，绝不手编哈希；哈希只能证明内容未被改，不能证明
  作者身份，话术不得把包说成「官方认证/来源可信」。

### 4.2 权限推断与最小声明

- 打包前先推断：CLI `infer` / MCP
  `stardock_infer_permissions` 扫描代码，给出用到的权限集
  与文件:行证据；`check` 报告含声明与推断的差集。
- 声明集取**最小够用**：九项权限 network / lan / storage /
  camera / microphone / location / clipboard / downloads /
  notifications，未声明内容仅 network+storage 基线，敏感
  权限默认拒绝。`exactPermissions` 用于把声明集精确收敛
  到推断集。
- 敏感权限与联网并存时，交付话术须能解释数据去向；
  推断不出的动态用法（如运行时拼接的 API）要在话术里
  明示不确定性，不得假装已全覆盖。

### 4.3 验收（交付前与交付后）

交付前（AI 自检，缺一不可）：

1. `stardock_check`（或 CLI `check`）**error 清零**再打包；
   `force` 只在用户明确知情时用。检查含结构/manifest/
   权限差集/兼容（viewport、安全区、外部依赖、失效引用）/
   不兼容 API/体积/安全风险。
2. 页面规范：`viewport-fit=cover`、safe-area 兜底、移动
   优先点按 ≥44px、零外部依赖优先、相对路径引用同包资源、
   能力先检测再降级（不假设权限放行）。
3. 改版用 `stardock_diff` 确认只改了该改的且版本号递增；
   `stardock_verify` 复算溯源哈希。

交付后（用户真机验收）：

4. `stardock_preview` 扫码或发包/分享链接，用户在星坞内
   核对名称/权限/来源后**本人点确认导入**——任何工具与
   话术不得绕过或代点确认。
5. 验收三件事：首屏对不对、点按/滑动顺不顺、刘海/灵动岛/
   底部有没有遮挡。反馈问题则整份重发（不发片段）、
   版本号递增；日志回传走 §2.3 交接块，AI 收到直接定位、
   整包重发，不再追问环境。

### 4.4 Skill 包本身

`.stardock-skill` 单文件包格式见
[stardock-skill.md](stardock-skill.md)：ZIP 根目录含
`manifest.json` + `SKILL.md`，导入只展示与复制/分享、
不执行包内代码、导入前弹确认。Skill 正文改动后须重新
`tools/pack-skill` 打包，并同步桌面 Skill 的 MCP 工具
清单（门禁 `tools/check-skill-mcp.py` 守工具数量与清单
漂移）。

## 5. 兼容测试集（引用）

内容兼容性以公开兼容测试集为准：123 项 / 12 类目
（核心 59 / 可选 53 / 手工 11），自测页
`examples/compat-lab/`，规范与矩阵见
[compat-testset.md](compat-testset.md)。Skill/MCP 交付的
应用若用到测试集标 ⚠️/❌ 的能力，须做特性检测降级并在
话术里明示；核心项失败形态（抛错/白屏）不得交付。
一致性门禁 `tools/check-compat-lab.py`（注册表 ↔ 规范矩阵
↔ 各处项数同集），无头真运行 `tools/run-compat-lab.py`。

---

English summary: This is the normative Skill/MCP integration
standard for StarDock. Capability discovery is
`stardock.capabilities/1` (`stardock-cli handoff --discover
--json` or MCP `stardock_handoff {discover: true}`) and must
cover every CLI subcommand and every MCP tool; `watch`,
`doctor` and `qr` are CLI-only, `preview-stop` is MCP-only. Handoff comes in two non-interchangeable profiles:
(A) the local state object `stardock.handoff/1` produced by
scaffold/dev/watch/handoff on CLI and MCP alike — it may
contain local paths, stays on the machine, and never carries
preview deep links or one-time tokens; its `nextActions` dual-
write a CLI command and an MCP tool call, with LAN preview
marked `requiresConfirmation`. (B) the shareable fenced
`stardock-handoff` v1 block from phone/desktop/PWA — name-level
state only, never paths, addresses, links, storage, credentials
or device identifiers. The MCP server (stdio, newline-delimited
JSON-RPC 2.0, zero dependencies, reusing the CLI logic) exposes
20 tools plus read-only resources (`stardock://spec/*`) and
prompts; the tool table in §3 is machine-checked against the
code by `tools/check-skill-mcp.py`. Parameters are strictly
validated (unknown fields rejected, `-32602` for invalid
params vs `isError` for tool failures), all paths are confined
to the `STARDOCK_MCP_ROOTS` allowlist, outputs never follow
symlinks, preview requires explicit `confirmLanExposure=true`
with a one-time token and TTL, and author identity is never
invented. Skills deliver `.stardock` packages by default (bare
HTML/ZIP remain unrestricted; curated listing requires the
package format via official channels only), infer a minimal
permission set with file:line evidence before packing, require
zero check errors before delivery, and always leave the phone
import confirmation to the user. Content compatibility is
defined by the public test set: 123 cases in 12 categories
(59 core / 53 optional / 11 manual), see
[compat-testset.md](compat-testset.md). StarDock ships no
built-in AI; Skills and MCP only hand norms and local tools to
external AI clients.
