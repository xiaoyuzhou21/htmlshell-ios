# 聊天 AI 通用兼容：不适配 Skill 怎么办（中文默认）

豆包等聊天 AI 没有 Skill 机制，也未必能读链接。没关系——星坞有四条
通用路径，任何聊天 AI 至少能走通一条。安装页
https://xiaoyuzhou21.github.io/htmlshell-ios/#skill 按你的 AI 类型选：

## 四条通用路径

1. **万能指令包（最通用）**：安装页点「复制万能指令包」，粘贴发给 AI。
   自包含全文，不依赖 Skill、不读链接、不传文件，粘贴即懂星坞格式与
   交付规范。源文件 `skills/universal-prompt.md`。
2. **分段指令**：粘贴被截断/AI 嫌长时，用万能指令包文末的分段版，
   三段依次粘贴。
3. **代码块 + 粘贴导入**：AI 发不了文件时，让它输出完整 HTML 代码块，
   复制后到星坞「导入 → 粘贴代码」运行；能发文件时默认交付
   `.stardock` 包，分享/用星坞打开导入。
4. **一句话读链接**：能联网读链接的 AI，用安装页的一句话安装指令
   （读取 SKILL.md），信息最全。

## 各 AI 适配路径（如实，能力以各平台当前版本为准）

| AI | 读链接 | 上传文件 | 生成文件下载 | 推荐路径 |
|---|---|---|---|---|
| 豆包 | 搜索/阅读类技能可读网页，普通对话不保证读 raw 链接 | 支持（云盘/对话上传） | AI 编程可预览网页、生成文件存云盘 | 万能指令包；用「AI 编程」写页面后复制代码粘贴导入，或下载文件分享导入 |
| Kimi | 联网搜索带来源，读指定链接不保证 | 支持，长文档强 | Docs 可生成 Word/PDF，代码文件以代码块为主 | 万能指令包或上传 SKILL.md；交付走代码块粘贴导入 |
| 通义千问 | 联网搜索，读指定链接不保证 | 支持，办公文档解析强 | 写作/文档导出，代码以代码块为主 | 万能指令包；代码块粘贴导入 |
| DeepSeek | 联网搜索网页，读指定链接不保证 | 支持对话上传，无跨对话资料库 | 以代码块为主 | 万能指令包（每次新对话粘一次）；代码块粘贴导入 |
| ChatGPT | 联网浏览可读链接（视版本/额度） | 支持 | 可生成文件下载（视版本） | 一句话读链接或万能指令包；交付 .stardock 包或代码块 |
| Claude | 联网搜索可读链接（视版本） | 支持 | Artifacts/文件生成（视版本） | 一句话读链接或万能指令包；交付 .stardock 包或代码块 |
| 支持 Skill 的助手 | — | — | — | 直接装 `skills/stardock-mobile` / `stardock-desktop` Skill |

说明：上表是通用经验口径，各平台功能迭代快、免费/付费档能力不同，
不保证逐项准确；走不通就降级到万能指令包 + 代码块粘贴导入，
这条任何能聊天的 AI 都能走。

## 为什么万能指令包能替代 Skill

Skill 的本质是「把规范喂给 AI」。万能指令包把星坞交付规则、HTML
规范、.stardock 格式、验收话术压缩成一段自包含文本，粘贴即生效，
代价是每个新对话要粘一次、内容比完整 Skill 精简。能装 Skill 的
平台仍推荐装 Skill（信息全、不用重复粘贴）。

English: Chat AIs without a Skill mechanism (Doubao, Kimi, Qwen,
DeepSeek, etc.) can still develop for StarDock: paste the universal
prompt pack (`skills/universal-prompt.md`, self-contained, no link
reading or file upload needed), use the segmented version if paste is
truncated, and import via code-block copy + StarDock paste-import when
the AI cannot deliver files. Link-reading AIs can use the one-line
install instruction; Skill-capable assistants should install the Skill.
