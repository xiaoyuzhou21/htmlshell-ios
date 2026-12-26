# MCP server 方案：让 AI 客户端直接调用星坞闭环

`tools/stardock-mcp` 是星坞的 [Model Context Protocol](https://modelcontextprotocol.io)
server：支持 MCP 的桌面 AI 客户端（编程助手等）把它作为本地
子进程启动后，AI 就能直接调用星坞的检查/打包/预览/分享工具，
走完 [ai-loop.md](ai-loop.md) 的全闭环。星坞不内置 AI、不调用任何
模型、不上传数据——MCP 只是把本地工具以标准协议暴露给外部 AI。

## 协议

- **传输**：stdio，换行分隔的 JSON-RPC 2.0（MCP 标准本地传输）。
  不监听网络端口（preview 工具的临时局域网端口除外，见安全）。
- **生命周期**：`initialize`（回显客户端 `protocolVersion`，声明
  `tools` 能力与 `serverInfo`）→ `notifications/initialized` →
  `tools/list` / `tools/call`；`ping` 回空结果；未知方法回
  JSON-RPC `-32601`。
- **工具结果**：`content[0].text` 为 JSON 字符串，同时给
  `structuredContent` 对象；工具级错误回 `isError: true` + 人话
  原因，不中断会话。
- **实现**：零第三方依赖的单文件 Python，复用 `tools/stardock-cli`
  的全部逻辑，CLI 与 MCP 行为永远一致。

## 接入指南（三步）

前提：本机有 Python 3（`python3 --version` 能跑；Windows 上若
`python3` 不存在，试 `python --version` / `py --version`，哪个
能跑配置里就填哪个），并已拿到仓库源码（克隆或下载），记下
`tools/stardock-mcp` 的**绝对路径**。再定一个「项目根目录」：
AI 经 MCP 只能读写它下面的路径（见安全模型）。

### 第 1 步：写客户端配置

各客户端字段名以其文档为准，通用形态：

```json
{
  "mcpServers": {
    "stardock": {
      "command": "python3",
      "args": ["/path/to/htmlshell-ios/tools/stardock-mcp"],
      "env": { "STARDOCK_MCP_ROOTS": "/path/to/my-projects" }
    }
  }
}
```

- macOS/Linux：路径用正斜杠绝对路径；多个允许根用 `:` 分隔，
  如 `"/Users/me/projects:/Users/me/stardock-apps"`。
- Windows：`command` 常用 `python` 或 `py`；路径可写正斜杠
  `C:/Users/me/htmlshell-ios/tools/stardock-mcp`（避免反斜杠
  转义出错）；多个允许根用 `;` 分隔。
- `STARDOCK_MCP_ROOTS` 未设时默认为 server 启动时工作目录。
  建议显式设置到项目父目录，**不要设成整个主目录或盘根**。

### 第 2 步：重启客户端并验证

改完配置重启/刷新 AI 客户端，应出现 20 个 `stardock_*` 工具（含 v3.21 新增 scaffold/dev/handoff 与 v3.20 的 inspect/diff/verify/preview_stop，另有 Resources 与 Prompts）。
先做只读冒烟：让 AI 对允许根内的一个示例项目调用
`stardock_check`，能返回评分/问题清单即通路正常；再跑
`stardock_pack` 等写操作。也可以在终端手动冒烟 server 本身
（两行 JSON-RPC，应回 `serverInfo` 与工具列表）：

```bash
printf '%s\n%s\n' \
  '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2024-11-05"}}' \
  '{"jsonrpc":"2.0","id":2,"method":"tools/list"}' \
  | python3 /path/to/htmlshell-ios/tools/stardock-mcp
```

注意：直接在终端运行 `tools/stardock-mcp` 会等待 stdin 输入、
看似「卡住」是正常 stdio server 行为，不是故障；Ctrl-C 退出。

### 第 3 步：一句话走闭环（示例话术）

> 用星坞 MCP 帮我做一个记账小应用，放在允许根目录的
> `ledger/` 下：写好单文件 HTML 后先 `stardock_check` 修完
> 全部 error，再 `stardock_pack` 打包，最后 `stardock_preview`
> 给我二维码扫码在手机上验收。作者名不要编造。

或一键版：让 AI 调 `stardock_loop`（check→pack→share，error
停在 check 给修复清单）。手机扫码后仍弹导入确认，
**确认永远由用户本人在手机上点**。

## 排障

| 症状 | 按序查 |
|---|---|
| 客户端里没有 stardock 工具 | 配置 JSON 是否合法、字段名是否符合该客户端文档；`args` 是否为存在的绝对路径；改配置后是否重启/刷新客户端 |
| server 启动即退出/无响应 | `command` 在本机能否跑（`python3 --version`，Windows 试 `python`/`py`）；路径含空格时确认 JSON 里是一个字符串；终端手动冒烟（见上）看 stderr |
| 工具报路径不在允许根目录 | 白名单在工作：把项目移进 `STARDOCK_MCP_ROOTS`，或把根改到项目父目录后重启客户端；不要放宽到主目录/全盘 |
| `stardock_pack` 被检查门禁拦 | 按 `findings[].code/file/line` 修 error 后重试；`force` 只在用户明确知情时用 |
| `stardock_preview` 报错/手机扫不开 | 是否传了 `confirmLanExposure=true`；手机与电脑同一可信 Wi-Fi（非访客网络/AP 隔离）；token 一次性且有 TTL，过期/已下载就重新生成，不要转发二维码截图 |
| CLI 能跑、MCP 不能 | 同名 CLI 命令验证（`tools/stardock-cli check <路径>`）：CLI 通而 MCP 不通，问题在客户端配置/白名单，不在工具逻辑 |

更多桌面侧排障（性能降档、完整备份、API 返回 false）见
[desktop-guide.zh-CN.md](desktop-guide.zh-CN.md) 常见问题。

## 工具清单

| 工具 | 作用 | 只读 | 关键入参 |
|---|---|---|---|
| `stardock_infer_permissions` | 推断权限集 + 文件:行证据 | ✅ | `path` |
| `stardock_check` | 自动检查报告（评分/问题清单/权限差集/外部域名） | ✅ | `path` |
| `stardock_generate_manifest` | 生成/合并 manifest（`write=true` 落盘） | — | `path`、`name`/`author`/`version`/`id`、`exactPermissions` |
| `stardock_pack` | 检查门禁后打包 `.stardock`（含 provenance） | — | `path`、`out`、`source`（默认 `ai-skill`）、`force` |
| `stardock_share_link` | 分享落地页链接/深链 | ✅ | `path` 或 `name`/`author`/`desc`、`url`、`id` |
| `stardock_preview` | 一次性扫码预览深链 + 终端二维码文本 | — | `path`、`confirmLanExposure`（必填）、`ttlSeconds` |
| `stardock_screenshot_infer` | 截图推断主色/themeColor/方向 | ✅ | `path` |
| `stardock_compat_api` | 不兼容 API 专项检测 | ✅ | `path` |
| `stardock_import` | 本地 Vite/React/静态目录导入打包（不联网、不跑仓库脚本） | — | `path`、`out` |
| `stardock_fork` | Fork 父包并记录来源链 | — | `path`、`workdir` |
| `stardock_lineage` | 查看 provenance 来源链 | ✅ | `path` |
| `stardock_feedback` | 日志+截图+报告反馈包 zip | — | `path`、`logs`、`screenshots`、`note` |
| `stardock_loop` | check→pack→share 一条龙 | — | `path`、`out`、`url`、`forkOf` |
| `stardock_inspect` | 项目/包摘要（结构/manifest/权限/体积） | ✅ | `path` |
| `stardock_diff` | 两版差异（文件哈希/manifest/权限增减） | ✅ | `oldPath`、`newPath` |
| `stardock_verify` | 包完整性验证（溯源哈希复算） | ✅ | `path` |
| `stardock_preview_stop` | 停止一次性扫码预览服务 | — | — |
| `stardock_scaffold` | 模板起项目（blank/game/tool/lan，零外部资源；可选建完一键全链） | — | `path`、`template`、`name`/`author`、`dev` |
| `stardock_dev` | 一键开发：check→pack→share（可选 preview），回步数/耗时统计 | — | `path`、`out`、`url`、`preview` |
| `stardock_handoff` | 统一交接：能力互发现 / 读交接文件 / 从包生成交接（`writeTo` 落盘时写） | — | `discover` 或 `path`，可选 `writeTo` |

新项目最短路径（v3.21）：`stardock_scaffold`（模板起项目）→ 改代码 →
`stardock_dev` 一条命令 check→pack→share 并回步数/耗时；换工具/agent
接续时用 `stardock_handoff`（`discover: true` 输出 CLI↔MCP 能力互发现
地图 `stardock.capabilities/1`，或传交接文件/包生成 `stardock.handoff/1`
交接状态）。CLI 对应子命令 `scaffold`/`dev`/`watch`（热重打包，MCP 无
长驻 watch）/`handoff`，均支持 `--json` 与 `--handoff-file` 落盘交接。

推荐 AI 工作流（已写入 `initialize` 的 `instructions`）：生成代码 →
`stardock_check` 修复全部 error → `stardock_pack` → `stardock_preview`
请用户扫码真机验收 → 反馈则整份重发、版本递增 → `stardock_share_link`
分享。检查报告的 `findings[].code/file/line` 就是修复清单。

## 安全模型

MCP 工具会被 AI 自主调用，且 AI 可能被不可信内容提示注入，所以
边界按「工具本身不作恶、误调用代价有界」设计：

1. **路径白名单**：所有入参路径（含 pack 的 `out`）必须位于允许
   根目录内——环境变量 `STARDOCK_MCP_ROOTS`（`os.pathsep` 分隔），
   未设时默认为 server 启动时工作目录。白名单外一律拒绝，防 AI
   读 `~/.ssh` 之类任意文件或把包写到系统目录。
2. **无 shell、无 eval**：工具只做文件扫描/打包/链接生成，
   不执行包内代码，不跑任意命令。
3. **preview 显式确认**：唯一开网络端口的工具，须传
   `confirmLanExposure=true`，且为一次性随机 token、TTL 30–1800 秒、
   下载即失效、局域网明文（可信 Wi-Fi 专用，响应里带 warning）。
   手机端仍弹导入确认，工具无法绕过。
4. **身份不编造**：manifest 的 author/id 只接受调用方显式传入；
   provenance 哈希由打包工具计算，AI 填不了假哈希。
5. **体积与扫描上限**：单文件文本扫描 ≤2MB、总量 ≤32MB、
   包 ≤200MB，畸形输入给人话错误不崩会话。

## 与 Skill / 万能指令包的关系

三者是同一闭环的不同入口（见 [ai-loop.md](ai-loop.md)）：MCP 给
AI「手」（直接调工具），Skill 给 AI「规范」（读了照做、自己跑
CLI），万能指令包给没有 Skill/MCP 的聊天 AI「一段粘贴文本」。
接入与交接口径以 [skill-mcp-standard.md](skill-mcp-standard.md)
定版为准（交接协议 `stardock.handoff/1`、工具表与参数规范、
Skill 交付规范）；本文是操作指南，工具表与代码由
`tools/check-skill-mcp.py` 自动对表防漂移。

## Resources 与 Prompts（已实现）

- **Resources**（只读静态摘要，不读磁盘文件）：
  `stardock://spec/workflow`（闭环工作流）、
  `stardock://spec/permissions`（权限模型）、
  `stardock://spec/safety`（安全边界），AI 按需拉取，
  不必整段塞进上下文。
- **Prompts**：`stardock-create-app`（一句话做应用）、
  `stardock-fix-from-check`（按检查报告整份修复）、
  `stardock-remix`（Fork 二创保留来源链）。

## 后续演进（未做）

以下均为**未实现**，集成前不得按已上线宣传；落地时同步更新
本文与 [skill-mcp-standard.md](skill-mcp-standard.md)、桌面
Skill（`skills/stardock-desktop`）清单与中英桌面指南，并核对
`version.json` 引入版本。

- **电脑版内嵌**：桌面 App 内置 MCP server（同一工具集），免手动
  配置路径，preview 复用 DevPush 通道与热同步。
- **远程传输**：暂不做。Streamable HTTP 会把本地文件工具暴露到
  网络面，与当前安全模型冲突；如需远程，先做鉴权与沙箱再议。

English summary: `tools/stardock-mcp` is a zero-dependency MCP server
(stdio, newline-delimited JSON-RPC 2.0) exposing 20 tools — scaffold, one-shot dev, handoff, infer
permissions, check, generate manifest, pack, share link, one-time QR
preview, screenshot inference, compat-API check, import, fork,
lineage, feedback bundle, and the one-shot loop — reusing
`tools/stardock-cli` logic. Setup: point your MCP client's
`mcpServers.stardock` at `python3` (Windows: `python`/`py`) with the
absolute path to `tools/stardock-mcp`, set `STARDOCK_MCP_ROOTS` to
your project parent directory (never your whole home directory or
disk root), restart the client, and smoke-test with the read-only
`stardock_check`. Paths are confined to that allowlist (default cwd),
there is no shell/eval, preview requires explicit
`confirmLanExposure=true` with a one-time token and TTL on trusted
Wi-Fi, phone import confirmation is always tapped by the user, and
author identity is never invented. Read-only resources
(`stardock://spec/workflow`, `stardock://spec/permissions`,
`stardock://spec/safety`) and prompts (`stardock-create-app`,
`stardock-fix-from-check`, `stardock-remix`) are implemented.
The normative integration standard (handoff protocol
`stardock.handoff/1`, tool/parameter rules, Skill delivery rules)
is [skill-mcp-standard.md](skill-mcp-standard.md), machine-checked
against the code by `tools/check-skill-mcp.py`. StarDock ships no
built-in AI; MCP only hands local tools to external AI clients.
Embedded desktop MCP and remote transport are not implemented yet.
