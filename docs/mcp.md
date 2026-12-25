# MCP server 方案：让 AI 客户端直接调用星坞闭环

`tools/stardock-mcp` 是星坞的 [Model Context Protocol](https://modelcontextprotocol.io)
server 雏形：支持 MCP 的桌面 AI 客户端（编程助手等）把它作为本地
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

客户端配置示例（各客户端字段名以其文档为准）：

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
规范内容以 Skill 与包格式文档为准，MCP 不另立标准。

## 后续演进（未做）

- **Resources**：暴露 `stardock://spec/package`、`stardock://spec/lan`
  等只读规范资源，AI 按需拉取，不必整段塞进上下文。
- **Prompts**：内置「一句话做应用」「按检查报告修复」等提示模板。
- **电脑版内嵌**：桌面 App 内置 MCP server（同一工具集），免手动
  配置路径，preview 复用 DevPush 通道与热同步。
- **远程传输**：暂不做。Streamable HTTP 会把本地文件工具暴露到
  网络面，与当前安全模型冲突；如需远程，先做鉴权与沙箱再议。

English summary: `tools/stardock-mcp` is a zero-dependency MCP server
(stdio, newline-delimited JSON-RPC 2.0) exposing six tools —
infer permissions, check, generate manifest, pack, share link, and
one-time QR preview — reusing `tools/stardock-cli` logic. Paths are
confined to an allowlist (`STARDOCK_MCP_ROOTS`, default cwd), there is
no shell/eval, preview requires explicit `confirmLanExposure=true`
with a one-time token and TTL, and author identity is never invented.
StarDock ships no built-in AI; MCP only hands local tools to external
AI clients.
