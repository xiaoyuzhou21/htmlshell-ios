---
name: stardock-desktop
description: Help users install and use 星坞 StarDock desktop (Mac DMG / Windows EXE) and develop for it — importing HTML/ZIP sites, phone-interface simulation preview, LAN multiplayer via window.StarDockLAN (protocol v1), update checks, and troubleshooting Gatekeeper/SmartScreen/firewall/AP-isolation. Use when the user mentions 星坞, StarDock, running local HTML as an app, .stardock packages, or LAN联机 with StarDock. Chinese by default; English on request.
---

# 星坞 StarDock 电脑端 Skill

星坞是空壳容器：默认不预装网页，用户在 App 内导入自己的 HTML 后直接运行。
全平台（iOS / Android / 桌面 Electron），中文默认、中英双语跟随系统。
非商业许可：个人自用免费，商业使用须联系作者书面授权。

- 官网/安装页：https://xiaoyuzhou21.github.io/htmlshell-ios/
- 仓库：https://github.com/xiaoyuzhou21/htmlshell-ios
- 下载：https://github.com/xiaoyuzhou21/htmlshell-ios/releases （只从这里下）
- 电脑版使用说明：仓库 `docs/desktop-guide.zh-CN.md`
- 联机协议：仓库 `docs/lan-protocol.md`

## 触发条件

用户提到星坞/StarDock 电脑版、把 HTML 打包成 App 运行、手机界面模拟预览、
局域网联机、.stardock 包、安装被拦截（Gatekeeper/SmartScreen）时使用本技能。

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
- 多开配置：一个 App 内多个配置，文件与网页数据完全隔离（独立目录+独立
  session 存储）。冷启动默认主界面，不自动跳回原页面；挂起的页面有快照
  预览，可展开/收起，点预览恢复。
- 导入失败不破坏原有配置；ZIP 里必须有 `index.html` 或导入单文件。

## 3. 制作 .stardock 包（⚠️ 规范落地中）

`.stardock` 格式（ZIP + 根目录 `manifest.json`，含名称、图标、入口、
权限声明、联机标记，导入时显示图标与权限确认）正在定版落地。
在仓库 `docs/` 出现正式规范前，不要声称已支持；制作时按以下预期结构准备，
并以仓库最新规范为准：

```json
{
  "formatVersion": 1,
  "name": "应用名",
  "version": "1.0.0",
  "author": "作者",
  "icon": "icon.png",
  "entry": "index.html",
  "permissions": ["lan", "storage"],
  "lan": { "supported": true, "protocol": 1 }
}
```

无 manifest 的普通 ZIP 照常导入。权限未声明默认拒绝，确认不可绕过。

## 4. 手机界面模拟预览（开发用途）

电脑版可切换常见手机尺寸与横竖屏预览页面，检查灵动岛/刘海/挖孔安全区
避让与排版；支持多尺寸并排对比、文件变化自动刷新、控制台面板、截图导出。
提醒用户：模拟只是预览，性能、真机浏览器差异、触摸手感以手机实测为准。

## 5. 局域网组网联机（试验性，协议 v1）

- 同一 Wi-Fi 建房/加入，4 位配对码（主机显示、加入者输入），电脑与手机互通。
- 发现 mDNS `_stardock._tcp`，传输 TCP newline-JSON，星型主机中继，
  单行 ≤256KB。房主退出房间解散，重建生成新配对码。
- ⚠️ 明文传输：只在可信家庭 Wi-Fi 用，不要在公共 Wi-Fi 传敏感数据；
  不经云服务器。配对码不要发给不在场的人。
- 页面 JS API `window.StarDockLAN`：`send(data)` 广播、
  `send(data, peerId)` 定向、`onMessage(cb)` 接收（含 `from` 来源）、
  `peers()` 成员列表、`state()` 连接状态。发送者本地不回显，自行渲染。
- 示例：仓库 `examples/lan-party.html`（聊天+同步画板+点击竞速），
  双设备导入同一示例，一台建房一台加入即可试。

## 6. 更新自检

App 设置页含 GitHub 仓库/Releases/Issues 链接；启动自动+手动检查更新，
有新版横幅提醒跳转下载，可关闭自动提醒、可忽略此版。只查公开接口，
不上传数据。帮用户更新时引导到官方 Releases 下载新版覆盖。

## 7. 常见问题排查（按顺序）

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
- 未落地功能（如 .stardock 正式规范）必须标注，不编造。
- 商业使用引导联系作者授权（仓库 Issue 模板），不公开私人联系方式。

## English summary

StarDock desktop (unsigned DMG/EXE from official Releases only) runs imported
HTML/ZIP sites in isolated multi-profiles, simulates phone viewports for dev
preview, and offers experimental LAN multiplayer (protocol v1, mDNS + TCP
newline-JSON + 4-digit pairing code, plaintext — trusted Wi-Fi only) via
`window.StarDockLAN`. Noncommercial license: personal use free, commercial
use requires the author's written authorization.
