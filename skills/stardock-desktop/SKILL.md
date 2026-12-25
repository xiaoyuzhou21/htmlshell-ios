---
name: stardock-desktop
description: Help users install and use 星坞 StarDock desktop (Mac DMG / Windows EXE) and develop for it — importing HTML/ZIP sites (unrestricted; .stardock is the official default delivery/sharing format and required for future official curated listing), phone-interface simulation preview, LAN multiplayer via window.StarDockLAN (protocol v1), the experimental dev-to-phone pipeline (package on desktop, push/QR-import to phone, hot-sync, on-device verification), update checks, and troubleshooting Gatekeeper/SmartScreen/firewall/AP-isolation. Use when the user mentions 星坞, StarDock, running local HTML as an app, .stardock packages, LAN联机, or pushing a page from computer to phone with StarDock. Chinese by default; English on request.
---
> 聊天 AI（豆包/Kimi/通义/DeepSeek 等）不适配 Skill 时，用万能指令包 `skills/universal-prompt.md` 粘贴替代，见 `docs/ai-compat.md`。


# 星坞 StarDock 电脑端 Skill

星坞是空壳容器：默认不预装网页，用户在 App 内导入自己的 HTML 后直接运行。
全平台（iOS / Android / 桌面 Electron），中文默认、中英双语跟随系统。
非商业许可：个人自用免费，商业使用须联系作者书面授权。

- 官网/安装页：https://xiaoyuzhou21.github.io/htmlshell-ios/
- 仓库：https://github.com/xiaoyuzhou21/htmlshell-ios
- 下载：https://github.com/xiaoyuzhou21/htmlshell-ios/releases （只从这里下）
- 电脑版使用说明：仓库 `docs/desktop-guide.zh-CN.md`
- 联机协议：仓库 `docs/lan-protocol.md`
- 一条龙说明：仓库 `docs/dev-to-phone.md`（电脑开发→手机直接导入，试验性）

## 触发条件

用户提到星坞/StarDock 电脑版、把 HTML 打包成 App 运行、手机界面模拟预览、
局域网联机、.stardock 包、把电脑上写的页面推到手机上看、
安装被拦截（Gatekeeper/SmartScreen）时使用本技能。

## 1. 安装与首次打开（未签名，如实说明）

电脑版未签名（无 Apple Developer ID / Windows 代码签名），首次打开有系统警告，
这是未签名的正常现象，不等于有毒；但只放行官方 Releases 下载的文件。

macOS：
1. 打开 DMG，把星坞拖进「应用程序」，推出映像，不要在 DMG 里直接运行。
2. 双击被拦截后点「完成」（不要点「移到废纸篓」）。
3. 系统设置 → 隐私与安全性 → 安全性 →「仍要打开」，输密码/触控 ID 确认。
   macOS 15+ 已移除右键打开捷径，必须走这条。
4. 提示「已损坏」时先重新下载并核对 SHA-256；确属官方文件才可清除该 App
   的隔离标记。永远不要建议全局关闭 Gatekeeper。

Windows：
1. 双击 EXE（安装版或便携版），SmartScreen 蓝窗先确认文件来自官方 Releases。
2. 点「更多信息」→「仍要运行」。

包体约 80–100MB 是 Electron 内置 Chromium 的代价；Mac 版目前仅 Apple Silicon。

## 2. 导入与运行

- 支持单个 `.html`/`.htm`、整站 `.zip`（自动找 `index.html`，相对路径、
  localStorage、cookie、fetch、媒体按整站运行）、文件夹、粘贴代码、拖放。
  HTML 本质与 `.stardock` 一样（包只是多一份 manifest），导入不限制；
  但**官方默认格式是 `.stardock`**：AI 帮用户做页面时默认交付
  `.stardock` 包（单文件也打包，一般不必同时附裸 HTML），App 内
  分享默认打包成 `.stardock` 并带 provenance 溯源，将来上架官方
  精选须用包格式。用户明确要 HTML/源码时照给，不劝阻。
- 多开配置：一个 App 内多个配置，文件与网页数据完全隔离（独立目录+独立
  session 存储）。冷启动默认主界面，不自动跳回原页面；挂起的页面有快照
  预览，可展开/收起，点预览恢复。
- 导入失败不破坏原有配置；ZIP 里必须有 `index.html` 或导入单文件。

## 3. 制作 .stardock 包（默认交付格式）

`.stardock` 格式 = ZIP + 根目录 `manifest.json`（名称、图标、版本、
入口、权限声明、联机标记、provenance 溯源；手机导入时显示权限
确认与来源）。它和裸 HTML 本质一样，优势在元数据：图标/名称/版本
一目了然、权限默认拒绝需确认、联机有标记、分享可溯源。所以 AI
默认交付 `.stardock`、App 内分享默认打包、官方精选上架须用此格式；
裸 HTML 照常可用，用户要就给。一般不用手写：电脑版选
HTML/文件夹/ZIP 打包推送时自动生成 manifest
（名称取文件夹/标题、entry、permissions 默认 `[]`、
检测到 `StarDockLAN` 使用自动标记 lan、formatVersion 1）；
已有 `.stardock` 原样发送。手写/改 manifest 时按以下结构，
并以仓库 `docs/stardock-package.md` 最新规范为准：

```json
{
  "formatVersion": 1,
  "name": "应用名",
  "version": "1.0.0",
  "author": "作者",
  "icon": "icon.png",
  "entry": "index.html",
  "permissions": ["lan", "storage"],
  "lan": { "supported": true, "protocol": 1 },
  "provenance": {
    "author": "用户同意的显示名（不知道就省略）",
    "source": "ai-skill",
    "createdAt": "2026-12-25T06:48:00Z",
    "packageSha256": "<由打包工具计算，勿手填；算不了就省略>"
  }
}
```

provenance 溯源（推荐填）：`{author, source, createdAt, sharedBy,
sharedAt, packageSha256, parentSha256}`。`source` 枚举
`app`/`stardock-desktop` 等（App 内打包/分享）/`ai-skill`
（AI 经 Skill 打包）/`website`/
`cli`/`manual`/`unknown`；`packageSha256` 是除 provenance 外的
规范化内容哈希（算法见规范），转分享只改 `sharedBy`/`sharedAt`
不破哈希，改版重算并把旧哈希填 `parentSha256`。哈希只防篡改、
不证明作者身份，不得编造作者或哈希，`sharedBy` 须经分享者同意。
命令行打包校验：`tools/pack-stardock <文件夹> -o my-app.stardock
--provenance source=ai-skill`（自动算哈希），
`tools/pack-stardock --check my-app.stardock` 校验含哈希一致性。

无 manifest 的普通 ZIP 与裸 HTML 照常导入。权限只声明页面真正
需要的；手机端确认不可绕过，不要替用户预设已授权。

交付话术模板（默认 .stardock 版，照此填空）：

> 做好了：**《应用名》v1.0.0**，一个 `.stardock` 包。在电脑版
> 拖进来或双击打开即可运行；发到手机就点开文件用星坞打开
> （Android 点开不顺时在星坞 App 内选文件导入），核对名称、
> 权限（storage、lan）和来源后确认。包里带图标、版本和溯源
> 信息（哈希指纹 `a3ec3065…`），转分享给别人对方能看清来路，
> 将来上架官方精选也是这个格式。想要裸 HTML/源码也行，说一声。

哈希指纹只在真算出 `packageSha256` 时写前 8 位，没算就删掉该句；
不说「官方认证/绝对安全」。

## 4. 手机界面模拟预览（开发用途）

电脑版可切换常见手机尺寸与横竖屏预览页面，检查灵动岛/刘海/挖孔安全区
避让与排版；支持多尺寸并排对比、文件变化自动刷新、控制台面板、截图导出。
提醒用户：模拟只是预览，性能、真机浏览器差异、触摸手感以手机实测为准。

## 5. 局域网组网联机（试验性，协议 v1）

- 同一 Wi-Fi 建房/加入，4 位配对码（主机显示、加入者输入），电脑与手机互通。
- 发现 mDNS `_stardock._tcp`，传输 TCP newline-JSON，星型主机中继，
  单行 ≤256KB。房主退出房间解散，重建生成新配对码。
- ⚠️ LAN v2 加密分级（扫码已验证/手动码未验证/旧端明文标注）：只在可信家庭 Wi-Fi 用，不要在公共 Wi-Fi 传敏感数据；
  不经云服务器。配对码不要发给不在场的人。
- 页面 JS API `window.StarDockLAN`：`send(data)` 广播、
  `send(data, peerId)` 定向、`onMessage(cb)` 接收（含 `from` 来源）、
  `peers()` 成员列表、`state()` 连接状态。发送者本地不回显，自行渲染。
- 示例：仓库 `examples/lan-party.html`（聊天+同步画板+点击竞速），
  双设备导入同一示例，一台建房一台加入即可试。

## 6. 电脑开发 → 手机直接导入一条龙（试验性，DevPush 协议 v1）

自 iOS 3.7 / Android 1.6 / 电脑版 1.1.0 起提供（当前版本仍可用，版本以仓库 `version.json` 为准）。完整说明：
仓库 `docs/dev-to-phone.md`。⚠️ DevPush 推送通道仍为局域网明文传输（LAN 联机已 v2 加密分级），只在可信 Wi-Fi 用，
公共 Wi-Fi 不推敏感内容；不要声称已加密或可跨网推送。

AI 帮用户走一条龙的标准步骤：

1. **写 HTML**：按用户需求生成页面（单文件或整站文件夹，入口
   `index.html`，资源相对路径）；默认适配手机视口与灵动岛/刘海安全区，
   中文默认文案。用到联机才接 `window.StarDockLAN`（见 §5）。
2. **电脑端自检**：先在电脑版手机界面模拟里预览（尺寸/横竖屏/安全区），
   看控制台报错、点一遍主要交互，修好再推，不要把明显坏的页面推上手机。
3. **打包**：默认打包成 `.stardock` 再推送/交付（单文件也打包，
   manifest 自动生成并带 provenance，见 §3；电脑版打包
   `source=stardock-desktop`，AI 用工具打包 `source=ai-skill`）；
   单包 ≤200MB，超了先压缩图片/媒体。用户明确要裸 HTML 时照给。
4. **推送，二选一**：
   - 直推：电脑与手机同一 Wi-Fi、手机星坞在前台，电脑版发现手机
     （mDNS `_stardock-dev._tcp`）后选目标发送；
   - 扫码：电脑版生成二维码，用户用系统相机扫（`stardock://import?…`，
     一次性链接、10 分钟过期、下载一次失效，过期就重新生成，
     不要让用户转发二维码截图）。
5. **手机确认（用户本人操作）**：提醒用户在手机上核对名称/来源电脑/
   大小/权限再点确认；60 秒不确认会超时，重推即可。
   **AI 不能替用户点确认，也不要教用户绕过确认。**
6. **真机验收**：请用户在手机上看并反馈（或发截图），逐项核对：
   首屏排版与安全区、触摸手感、横竖屏、localStorage 是否保留
   （同项目更新推送保留数据目录）、联机双设备是否互通。
   AI 看不到手机屏幕，不要假装已验收。
7. **迭代热同步**：用户在首次确认时为该电脑+项目勾选「自动同步」后，
   改完保存即免确认推送并刷新手机页面；没勾选就每轮照常确认，
   不要擅自替用户开启自动同步。用户可在手机设置关闭自动同步/接收服务。

搜不到手机先按 §8 排查（同 Wi-Fi/AP 隔离/防火墙/前台），
发现不通就切扫码通道，不要反复重试直推。

## 7. 更新自检

App 设置页含 GitHub 仓库/Releases/Issues 链接；启动自动+手动检查更新，
有新版横幅提醒跳转下载，可关闭自动提醒、可忽略此版。只查公开接口，
不上传数据。帮用户更新时引导到官方 Releases 下载新版覆盖。

## 8. 常见问题排查（按顺序）

一条龙搜不到手机 / 推送失败：同 Wi-Fi（非访客网络、关 VPN）、手机星坞
在前台且接收服务未关、AP 隔离拦 mDNS、防火墙放行电脑版（见下）；
确认超时（60 秒）重推；校验失败等保存完成再推；二维码过期/已用重新生成；
热同步不刷新查自动同步勾选与手机设置。发现通道不通时改扫码导入。
完整排障表见仓库 `docs/dev-to-phone.md`。

搜不到房间：① 同一 Wi-Fi 名称（非访客网络）、关 VPN；② 房主停留在房间
界面（切后台/锁屏会注销宣告）；③ 路由器 AP 隔离/客户端隔离会拦 mDNS，
换主网络或关隔离；④ 防火墙放行——Windows 只勾「专用网络」，macOS
允许传入连接，不要整体关防火墙；⑤ 配对码以房主屏幕当前显示为准，
连续输错会冷却/刷新。

页面空白/导入失败：查 ZIP 内 `index.html`、文件结构；换包重试；
仍不行去仓库 Issues 反馈（系统版本/电脑版版本/文件结构/截图）。

## 边界

- 不索要用户的签名证书、p12、keystore、账号密码或验证码。
- 不建议关闭 Gatekeeper/SmartScreen/防火墙等系统保护。
- 试验性功能（局域网联机、一条龙推送/热同步）必须标注试验性与加密分级（DevPush 仍明文），不编造未实现能力（如跨网推送、静默导入）。
- 手机端导入确认与自动同步勾选永远由用户本人在手机上操作，不代点、不绕过。
- 商业使用引导联系作者授权（仓库 Issue 模板），不公开私人联系方式。
- provenance 如实填写：不编造作者身份与哈希，不把哈希说成身份
  证明或官方认证；`sharedBy` 未经分享者同意不填。

## English summary

StarDock desktop (unsigned DMG/EXE from official Releases only) runs imported
HTML/ZIP sites in isolated multi-profiles, simulates phone viewports for dev
preview, offers experimental LAN multiplayer (protocol v1, mDNS + TCP
newline-JSON + QR/4-digit pairing, LAN v2 tiered encryption — trusted Wi-Fi only) via
`window.StarDockLAN`, and an experimental dev-to-phone pipeline.
`.stardock` is the official default format: AI deliverables and in-app
sharing package as `.stardock` by default (icon/name/version, permission
confirmation, LAN marking, provenance traceability — `source: "app"`
or `"ai-skill"`, `packageSha256` computed by the packer, never
fabricated; a hash proves integrity, not identity), and future
official curated listing requires it — but it is essentially the same
HTML site plus a manifest, so bare HTML/ZIP import unrestricted and
is handed over whenever the user asks. Dev-to-phone: package
HTML/folder/ZIP as `.stardock` on desktop, push over LAN or QR-import
to the phone (user confirms on-device, SHA-256 checked), opt-in
hot-sync refresh, then verify on the real device
(docs/dev-to-phone.en.md). Noncommercial license: personal use free,
commercial use requires the author's written authorization.

Host capability API: `window.StarDock` (capabilities/haptics/vibrate/keepAwake/device/share/openExternal; same shape across platforms, unsupported returns false — always feature-detect).
