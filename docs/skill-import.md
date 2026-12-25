# Skill 导入：最便捷方式（中文默认）

旧方式要 5 步：开仓库 → 找 skills 目录 → 打开 SKILL.md → 复制全文/下载 → 粘贴到 AI 并说明。
新方式最少 **1 步**，按顺手程度选：

## 1. 一句话安装（最推荐，1 步复制 + 1 步粘贴）

安装页 https://xiaoyuzhou21.github.io/htmlshell-ios/#skill 点「复制安装指令」，
粘贴发给你的 AI 即可。指令长这样：

> 请安装星坞手机端 Skill：读取 https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/skills/stardock-mobile/SKILL.md 并按其中说明帮我用星坞。

能联网读链接的 AI 直接生效；不能联网的 AI 用下面第 3 种。

## 2. 扫码直达（1 步）

扫安装页 Skill 区二维码 → 直达 Skill 区 → 点复制指令或深链。

## 3. 单文件包 .stardock-skill（1 步分享）

下载 `skills/stardock-mobile.stardock-skill` / `stardock-desktop.stardock-skill`，
分享/双击用星坞打开 → 确认 → 复制或分享给 AI。格式见 `docs/stardock-skill.md`。

## 4. App 内 Skill 中心（零配置）

星坞 App 设置/关于 → Skill 中心：一键复制安装指令、一键分享、打开 Skill 页。
深链 `stardock://skill/stardock-mobile`、`stardock://skill/stardock-desktop`
点开直达对应 Skill 确认页。

## 各 AI 平台现实约束（如实）

- 目前没有跨平台统一的「一键装 Skill」协议；多数 AI 助手靠粘贴文本、上传文件或读链接。
- 支持自定义 Skill/技能包的平台：把 SKILL.md 或 .stardock-skill 包按平台方式导入。
- 只支持对话的平台：一句话安装指令最省事，前提是它能读链接；不能读链接就粘贴 SKILL.md 全文。
- 星坞不冒充任何平台的一键安装能力；以上均为真实可达路径。

English: Copy the one-line install instruction from the install page and paste it to your AI (1 copy + 1 paste), scan the QR code, share the single-file `.stardock-skill` package, or use the in-app Skill Center / `stardock://skill/...` deep links. There is no universal one-tap Skill protocol across AI platforms; text paste, file upload, or link reading are the real paths.

## 聊天 AI 不适配 Skill？用万能指令包

豆包/Kimi/通义/DeepSeek 等聊天 AI 没有 Skill 机制：安装页点
「复制万能指令包」粘贴即懂星坞（自包含，不读链接不传文件）；
粘贴被截断用分段版；AI 发不了文件就输出 HTML 代码块，
复制到星坞「导入 → 粘贴代码」。各 AI 适配路径见 `docs/ai-compat.md`。
