# 星坞 StarDock 社区规范

> 🔒 **出于安全原因，公开上传与投稿审核通道已关闭展示。** 精选内容仅通过官方渠道发布；下文投稿相关内容为历史规范存档，当前不接受投稿。反馈通道（Bug/功能/联机/Android 测试/商业授权）照常。

> 简体中文（默认）· [项目主页](https://github.com/xiaoyuzhou21/htmlshell-ios) · [常见问题](faq.md) · [快速上手](quickstart.md) · [参与贡献](../CONTRIBUTING.md) · [行为准则](../CODE_OF_CONDUCT.md)
>
> *English summary: Feedback goes through GitHub Issues with templates (bug / feature / LAN / Android test / commercial license). For security reasons, public upload and submission/review channels are closed; curated content is published through official channels only. Be kind, no cert selling, no secrets in issues.*

星坞是一个小项目：维护者精力有限，社区反馈的质量直接决定修复速度。这份规范的目标是让每条反馈都能被快速理解、复现、闭环，也让好示例能被更多人看见。

---

## 一、反馈闭环

### 去哪反馈

统一走 [GitHub Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)，中英文均可。选对模板：

| 情况 | 模板 |
| --- | --- |
| 功能不正常、崩溃、白屏 | Bug 报告 |
| 想要新功能/改进 | 功能请求 |
| 局域网联机搜不到房、掉线、同步异常 | 联机问题 |
| Android 真机测试结果（好坏都欢迎） | Android 测试反馈 |
| 商业使用授权咨询 | 商业授权申请 |

安全漏洞不要公开贴细节，先看 `SECURITY.md` 私下报告。证书、密码、令牌永远不要发到 Issue 里——维护者也不会向你索要。

### 一条好反馈包含什么

- 平台（iOS / Android / macOS / Windows）+ 系统版本 + 机型 + 星坞版本。
- 复现步骤（从打开 App 开始，一步一行）、期望结果、实际结果。
- 尽量附「设置 → 自检日志」截图；页面类问题附最小复现文件（单个 HTML 或精简 ZIP）最有效。
- 先搜一下已有 Issue，重复问题在原帖补充你的机型/版本即可，比新开一帖更有用。

### 维护者如何处理（闭环承诺）

1. **确认**：能复现的打标签并说明初步判断；信息不足的会追问，7 天无回复可能先关闭（补齐信息可重开）。
2. **修复**：修复随下一个 Release 发布，Issue 里注明修复版本号；CHANGELOG 同步记录。
3. **验证**：发布后请报告者用新版确认；确认通过关闭，未通过在原帖继续跟进，不用新开。
4. **不做/暂缓**：会明确说明原因（超出定位、平台限制、优先级），不玩消失。功能请求先讨论再排期，投票（👍）多的优先评估，但不承诺必做。

### 讨论礼仪

遵守[行为准则](../CODE_OF_CONDUCT.md)：对事不对人，不骚扰、不歧视、不刷屏、不卖证书/引流。假设对方是善意的——很多人是在真机上帮项目测试。维护者可编辑/隐藏/删除违规内容，屡犯者封禁。

---

## 二、示例投稿（已暂停）

出于安全原因，公开上传与投稿审核通道已关闭展示，当前不接受示例投稿；以下为历史规范存档。现有示例：`examples/lan-party.html`（联机聊天+同步画板+点击竞速）。

### 收什么

- 能体现星坞特性的：本地整站、多开隔离、挂起恢复、屏幕适配、局域网联机（`window.StarDockLAN`）。
- 小游戏、工具、互动演示、教学页均可；中文默认界面优先，附英文说明更佳。
- **离线可跑**：不依赖远程 CDN/接口（或断网时有明确降级提示）。

### 硬性要求

1. **版权干净**：自己写的或许可证允许再分发的素材，注明来源与许可证；不用侵权图片/字体/音乐。
2. **单文件优先**：单个 `.html`（内联 css/js）最好；多文件请打 ZIP 且含 `index.html`，相对路径引用。
3. **安全**：不收集用户数据、不外传、不挖矿、不跳转广告；联机示例渲染他人消息必须转义（用 `textContent`，防 XSS 借联机注入）。
4. **兼容降级**：Service Worker/通知/振动等本地包受限 API 要做特性检测与静默降级（见[兼容性清单](compatibility.zh-CN.md)）；双端通吃选 MP4(H.264+AAC)/MP3。
5. **体积克制**：示例文件建议 ≤ 2MB（大素材请压缩或外链说明），仓库不收大二进制。
6. **说明齐全**：标题、一句话玩法/用途、操作方式、是否需要联机、测试过的平台与版本。

### 投稿方式（已暂停）

- （暂停中）原首选 PR：把文件放进 `examples/`，在 `examples/README.md` 加一行索引（名称/说明/平台），PR 描述写清测试情况。
- 不会 PR 也可以提 Issue 附文件/链接，维护者评估后代为收录（署名保留）。
- 收录标准：能跑、有代表性、维护成本低。未收录不代表不好——也可以发在 Issue/Discussion 里分享，社区自取。

---

## 三、.stardock 包规范（投稿已暂停）

> ⚠️ `.stardock` 包格式尚在推进中，本节为**投稿规范草案**：先把投稿侧的约定写清楚，格式细节以正式发布时的格式文档为准；在此之前，示例投稿请用单文件 HTML / ZIP（见上一节），不要按草案打包后宣称「官方格式」。

### 设计意图

`.stardock` 是给星坞内容包的统一封装：一个包 = 一个可导入的站点 + 元信息（名称、图标、版本、权限声明），方便分享、投稿与（未来）一键安装。投稿规范先行，是为了让社区内容从第一天就整齐。

### 包结构（草案）

```
my-app.stardock          # 本质为 ZIP 容器
├── stardock.json        # 元信息清单（必填）
├── index.html           # 入口（必填，或在清单中指定 entry）
├── icon.png             # 图标（建议 512×512 PNG）
└── ...                  # css/js/图片等资源，相对路径引用
```

`stardock.json` 字段草案：

```json
{
  "name": "我的小游戏",
  "nameEn": "My Mini Game",
  "version": "1.0.0",
  "author": "你的名字或 GitHub ID",
  "description": "一句话说明（中文默认）",
  "descriptionEn": "One-line description",
  "entry": "index.html",
  "icon": "icon.png",
  "license": "PolyForm-Noncommercial-1.0.0",
  "permissions": ["lan"],
  "minStarDock": { "ios": "3.6", "android": "1.5", "desktop": "1.0" }
}
```

字段约定：

- `name` / `description` 中文默认，`nameEn` / `descriptionEn` 可选但鼓励。
- `version` 用语义化版本；更新包必须升版本号。
- `license` 写明内容许可证；无许可证声明的包不收录。
- `permissions` 只声明真正用到的能力（如 `lan` 局域网联机、`camera`、`microphone`、`geolocation`），与页面实际调用一致；虚报/瞒报不收录。
- 路径一律相对路径，不含 `../` 穿越、不含绝对路径；文件名建议 ASCII（中文文件名虽被支持，跨平台分享更稳的是 ASCII）。

### 投稿与审核

1. 投稿走 PR 或 Issue，附包文件（或下载链接）、截图 1–3 张、测试平台与版本、是否联机。
2. 审核项：能导入运行、离线可用（或降级明确）、权限声明与实际行为一致、无数据外传/广告跳转、版权与许可证清楚、体积建议 ≤ 10MB（超限需说明）。
3. 收录后进入示例索引并署名；作者保留内容版权，收录即同意项目在仓库与安装页中分发该包（非商业）。商用分发他人包需另行取得作者授权。
4. 发现恶意/侵权包：提 Issue 举报，维护者核实后下架并说明。

---

## 四、商业授权沟通

个人非商业使用免费；商业使用需作者书面授权（见 [FAQ 许可一节](faq.md#八许可与商用授权)）。

- 第一步：在仓库提「商业授权申请」Issue，只写用途概况（做什么产品、预计规模、需要哪些平台）。
- **不要在公开 Issue 里写**价格、合同条款、身份证/营业执照、联系方式等敏感信息；作者回复后转私下沟通。
- 未取得书面授权前，请勿先行商用；「先用着、以后再说」不构成授权。

## 五、贡献代码与文档

见 [CONTRIBUTING.md](../CONTRIBUTING.md)。要点：改动聚焦、说明改什么为什么；UI 文案中英双语（中文默认）；iOS 跑测试、Android 能构建；**永不提交**证书、密码、令牌、keystore、SDK 与构建产物（IPA/APK 走 Releases）。
