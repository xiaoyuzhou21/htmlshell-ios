# .stardock-skill 包格式规范 v1

星坞 Skill 单文件包：一个文件，双击/分享/深链即可导入确认，免找文件、免配路径。

## 结构

`.stardock-skill` = ZIP，根目录必须有：

- `manifest.json`
- `SKILL.md`（入口，manifest.entry 可改名）

## manifest.json

```json
{
  "format": "stardock-skill",
  "formatVersion": 1,
  "name": "stardock-mobile",
  "displayName": "星坞手机端 Skill",
  "version": "1.0.0",
  "description": "手机上写 HTML、调试、打包、导入星坞",
  "entry": "SKILL.md",
  "platform": "mobile",
  "author": "xiaoyuzhou21",
  "license": "PolyForm-Noncommercial-1.0.0"
}
```

必填：formatVersion、name、version、entry。platform 取值 mobile / desktop / any。

## 安全

- 导入只展示与复制/分享内容，**不执行包内代码**；SKILL.md 是给 AI 的说明文本。
- 路径穿越条目（`../`、绝对路径）拒绝；包大小上限 2MB；entry 必须在包内。
- 导入前弹确认（名称/版本/平台/作者），不静默安装。

## 制作

```bash
tools/pack-skill skills/stardock-mobile            # 生成 skills/stardock-mobile.stardock-skill
tools/pack-skill --check skills/stardock-mobile.stardock-skill
```

目录里放 SKILL.md 即可，manifest 缺失时工具按目录名自动生成。

Skill 交付规范（默认 `.stardock`、权限推断、验收）与 MCP 接入
标准见 [skill-mcp-standard.md](skill-mcp-standard.md)。
