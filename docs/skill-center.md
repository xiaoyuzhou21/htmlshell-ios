# 星坞 Skill 中心 / Skill Center

App 内「Skill 中心」是给 AI 助手用的 Skill 的便捷导入入口：不执行任何
代码、不静默安装，只做三件事——复制安装指令、分享、打开仓库 Skill 页。
中文默认，中英双语跟随 App 语言策略（英文系统→英文，其余→中文）。

入口：iOS 设置→关于→「Skill 中心」；Android 设置→「Skill 中心」
（关于页也有入口）；桌面 设置→「Skill 中心」。

## 内置 Skill

| id | 平台 | 仓库路径 |
| --- | --- | --- |
| `stardock-mobile` | 手机（iOS / Android） | `skills/stardock-mobile/SKILL.md` |
| `stardock-desktop` | 电脑（Mac / Windows） | `skills/stardock-desktop/SKILL.md` |

每项提供：一键复制安装指令（粘贴给你的 AI 助手即可）、一键分享
（手机系统分享面板；桌面复制分享文案）、打开仓库 Skill 页
（`https://github.com/xiaoyuzhou21/htmlshell-ios/blob/main/skills/<id>/SKILL.md`）。

安装指令形如（中文版）：

> 请帮我安装星坞 StarDock 的手机端 Skill（stardock-mobile）：打开
> https://github.com/xiaoyuzhou21/htmlshell-ios/blob/main/skills/stardock-mobile/SKILL.md
> ，把内容保存为名为 stardock-mobile 的 Skill（SKILL.md），之后我提到
> 星坞 / 在手机上写 HTML 时按它执行。深链：stardock://skill/stardock-mobile

## 深链

```
stardock://skill/stardock-mobile
stardock://skill/stardock-desktop
stardock://skill?id=stardock-mobile   （等价写法）
```

点开直达 Skill 中心对应项并弹确认（复制安装指令 / 分享 / 取消），
不静默安装；未知 id 只打开 Skill 中心列表并提示。

## .stardock-skill 文件

`.stardock-skill` 是一个 ZIP，根目录（或单个顶层文件夹内）包含：

```
manifest.json
SKILL.md
```

`manifest.json`：

```json
{
  "format": "stardock-skill",
  "formatVersion": 1,
  "id": "my-skill",
  "name": "我的 Skill",
  "version": "1.0.0",
  "platform": "mobile",
  "author": "someone",
  "description": "一句话说明"
}
```

- `format` 必须为 `stardock-skill`，`formatVersion` 必须为 `1`，
  `name` 必填；`platform` 取 `mobile` / `desktop` / `all`
  （也接受 `platforms: ["mobile", "desktop"]`）。
- 导入（打开方式 / 分享 / App 内文件选择 / 桌面拖放）时先解析
  manifest，弹窗显示名称 / 版本 / 平台确认；确认后展示 `SKILL.md`
  内容，并提供复制 / 分享。**不执行包内任何代码**，也不自动安装到
  任何 AI 助手——复制后粘贴给助手由用户决定。
- 安全上限：包内条目 ≤ 200、解压总量 ≤ 10MB、`manifest.json` ≤ 64KB、
  `SKILL.md` ≤ 512KB；路径穿越 / 符号链接条目按各端 ZIP 规则拒绝。

---

## English summary

The in-app Skill Center (Settings → About on iOS, Settings on
Android/desktop) lists the built-in `stardock-mobile` and
`stardock-desktop` skills with one-tap copy of an install instruction
(paste it to your AI assistant), share, and a link to the repo Skill
page. `stardock://skill/<id>` opens the center at that item and asks
before copying/sharing — nothing installs silently. A
`.stardock-skill` file is a ZIP holding `manifest.json`
(`format: "stardock-skill"`, `formatVersion: 1`, name/version/platform)
plus `SKILL.md`; import shows the manifest for confirmation, then
displays the markdown with copy/share. No code in the package is ever
executed.
