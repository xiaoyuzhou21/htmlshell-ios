---
name: stardock-desktop
description: Help users install and use 星坞 StarDock desktop (Mac DMG / Windows EXE / Linux AppImage+deb experimental dev edition unverified on real hardware, desktop 1.16.1 in release v3.24.1) and develop for it — one-click import/run of HTML/ZIP/folders (unrestricted; .stardock is the official default delivery/sharing format and required for official curated listing), phone-interface simulation preview, the v3.19 modular five pipelines (render/storage/network/permission/toolchain), performance modes 性能/均衡/节能 with smart thermal throttling, full backup/restore (.sdbackup.zip), StarDock API v2 (window.StarDock), LAN multiplayer via window.StarDockLAN (LAN v2 tiered encryption), the experimental dev-to-phone pipeline, the AI creation loop via tools/stardock-cli and the MCP server tools/stardock-mcp (20 tools), update checks, and troubleshooting Gatekeeper/SmartScreen/firewall/AP-isolation/perf-throttling/backup/MCP. Use when the user mentions 星坞, StarDock, running local HTML as an app, .stardock packages, LAN联机, 性能模式/温控, 完整备份, MCP接入, or pushing a page from computer to phone with StarDock. Chinese by default; English on request.
---
> 聊天 AI（豆包/Kimi/通义/DeepSeek 等）不适配 Skill 时，用万能指令包 `skills/universal-prompt.md` 粘贴替代，见 `docs/ai-compat.md`。


# 星坞 StarDock 电脑端 Skill

星坞是空壳容器：默认不预装网页，用户在 App 内导入自己的 HTML 后直接运行。
全平台（iOS / Android / 桌面 Electron / PWA），中文默认、中英双语跟随系统。
源码开放（source-available，非 OSI 开源）非商业许可：个人自用免费，
商业使用须联系作者书面授权。公开上传/投稿审核已关闭，精选仅官方渠道
发布；普通包导入与分享不受限（见 §3）。
当前版本锚点：Release `v3.24.1`（iOS 3.24.1 / Android 1.22.1 /
桌面 1.16.1）；版本真相源是仓库根 `version.json`，回答版本问题先核对它，
不要凭本文写死的数字断言「最新版」。

- 官网/安装页：https://xiaoyuzhou21.github.io/htmlshell-ios/
- 仓库：https://github.com/xiaoyuzhou21/htmlshell-ios
- 下载：https://github.com/xiaoyuzhou21/htmlshell-ios/releases （只从这里下）
- 电脑版使用说明：仓库 `docs/desktop-guide.zh-CN.md`
- 联机协议：仓库 `docs/lan-protocol.md`
- 一条龙说明：仓库 `docs/dev-to-phone.md`（电脑开发→手机直接导入，试验性）
- 架构五管线：仓库 `docs/architecture.md`；性能三档/温控：`docs/perf-modes.md`
- 完整备份：`docs/full-backup.md`；能力 API v2：`docs/capability-api.md`
- AI 创作闭环：`docs/ai-loop.md`；MCP 接入：`docs/mcp.md`
- 包格式：`docs/stardock-package.md`；权限语义：`docs/permission-audit.md`

## 触发条件

用户提到星坞/StarDock 电脑版、把 HTML 打包成 App 运行、手机界面模拟预览、
局域网联机、.stardock 包、把电脑上写的页面推到手机上看、性能模式/发热降档、
完整备份/换机恢复、StarDock API v2、MCP 接入星坞工具、
安装被拦截（Gatekeeper/SmartScreen）时使用本技能。

## 0. 一键流程速览（先选对流程，再展开细节）

| 场景 | 一键流程 | 详见 |
|---|---|---|
| 只想在电脑上跑一个页面 | 拖 HTML/ZIP/文件夹进窗口（或导入按钮）→ 自动建隔离配置 → 直接运行；多开就再导入一份 | §2 |
| AI 帮用户做一个应用并交付 | 写单文件 HTML → `stardock-cli check` 修 error → `pack` 成 `.stardock` → 发包/分享链接；有 MCP 时用 `stardock_loop` 一步 check→pack→share | §3、§9、§10 |
| 电脑写、手机看 | 电脑版手机模拟自检 → 「发送到手机」直推或扫码 → 用户在手机确认 → 真机验收 → 热同步迭代 | §4、§6 |
| 换机/迁移/防丢 | 配置菜单「完整备份」导出 `.sdbackup.zip` → 新机「恢复完整备份」→ 确认后新建配置恢复 | §7.2 |
| 电脑发热/卡顿 | 设置里看当前生效档位 → 均衡（默认）或节能；智能温控默认开，只往下压不越过用户档 | §7.1 |
| 页面要调用宿主能力 | manifest 声明权限 → 页面 `capabilities()` 探测 → 调 `window.StarDock.*`，`false` 即降级 | §7.3 |

三条铁律贯穿所有流程：①手机/宿主确认永远用户本人点，AI 不代点、不绕过；
②身份与哈希不编造（author 只写用户给的，`packageSha256` 只由打包工具算）；
③未实现/试验性如实标注，不把路线图说成已上线（见 §11 预留框架）。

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

## 5. 局域网组网联机（试验性，wire v1 + LAN v2 加密分级）

- 同一 Wi-Fi 建房/加入，4 位配对码（主机显示、加入者输入），电脑与手机互通。
- 发现 mDNS `_stardock._tcp`，传输 TCP newline-JSON，星型主机中继，
  单行 ≤256KB，v2 chunk 分片重组 ≤8MB（caps 交集，旧端自动降级）。房主退出房间解散，重建生成新配对码。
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

搜不到手机先按 §12 排查（同 Wi-Fi/AP 隔离/防火墙/前台），
发现不通就切扫码通道，不要反复重试直推。


## 7. 内核五管线与桌面能力（v3.19 对齐）

v3.19.0 起四端统一为模块化五管线（`docs/architecture.md`）。
给用户解释时说人话版即可，不要堆内部文件名；排障时才对号入座：

| 管线 | 管什么 | 用户能感知的 |
|---|---|---|
| 渲染 | Electron `WebContentsView` 多窗格、手机模拟、玻璃 UI、挂起快照 | 多开并排、模拟机型、安全区预览 |
| 存储 | 每配置独立目录 + 独立 session partition（`persist:stardock-<id>`）、本地站点协议、staging 导入回滚 | 配置互不串数据；导入失败不破坏原配置；完整备份 |
| 网络 | 页面联网治理、LAN v2 联机、DevPush 推送、官方精选目录 | 联机/推送/精选；精选只认官方签名目录，公开上传审核关闭 |
| 权限 | 五道门 fail-closed：声明快照 → 用户授权+时效 tier → 域名白名单 → 桥守卫 → 执行+元数据日志；`effective = declared ∩ granted` | 未声明敏感权限默认拒绝；裸 HTML 只有基线 `network`+`storage` |
| 工具链 | `tools/` 零依赖：pack/check/infer/preview/share、MCP、bench-core | AI 创作闭环（§9、§10）；打包流式、哈希自检 |

诚实边界：v3.19 的管线性能数字（缓存化、写合并等）是本地基准，
真机帧率/发热基线待测——不要向用户宣称具体提速百分比或「不发热」。

### 7.1 性能三档 + 智能温控（v3.18 起，桌面 1.10.0+）

设置页「性能模式」三档 + 「智能温控降频」开关（默认开）：

- **性能**：全速，后台窗格不节流、预加载精选。
- **均衡（默认/推荐）**：保留玻璃质感，去掉最贵的装饰层。
- **节能**：后台闲置窗格约 5 分钟自动挂起（冻结丢页面内状态，
  承载联机房间的窗格永不自动冻结）、关外壳动画与模糊、降低同时运行上限。
- **智能温控**：持续高负载或系统温度过高时自动往下压一到两档，
  冷却后带迟滞逐步恢复；**永不高于用户选的档位**，也不改写用户档位，
  关掉开关立即回到用户档。设置页会显示「当前生效」档位与降频提示。
- GPU 光栅化等 Chromium 内核开关按档位在**启动时**注入：改档后
  其余立即生效，内核开关重启后完全生效（设置页有提示）。
- 壳不限制导入页面本身的帧率/脚本；三档只治理壳自己的开销
  （玻璃、动画、快照、缓存、后台任务）。先降装饰、永不降功能：
  按键、返回语义、数据安全、配置隔离三档一致。无障碍优先：
  降低透明度/减弱动态效果时手动性能也突破不了。

给建议的话术：日常用均衡；老机器/笔记本接电池/风扇吵用节能；
跑重页面且插电散热好才性能。页面本身卡先查页面代码与控制台，
不要一律归因于档位。细节见 `docs/perf-modes.md`。

### 7.2 完整备份与恢复（stardock-full-backup v1）

一个配置的全部数据（站点文件 + localStorage + IndexedDB + Cookie）
打成一个可移植 ZIP，可在 iOS/Android/桌面/PWA 间互导。
**备份包含登录数据，等同凭据：妥善保管，不要随意分享，不要发到群里。**

- 导出：配置菜单「完整备份」→ 生成 `<名称>.sdbackup.zip`
  （内含 `backup.json` 清单、`www/`、`data/storage.json`、
  `data/cookies.json`）。桌面端采集无已知缺项（含 HttpOnly Cookie）。
- 恢复：主界面「恢复完整备份」选包 → 确认框展示来源平台与条目
  计数 → 新建配置恢复（不复用原配置 id，不覆盖现有配置）。
- `completeness` 逐项如实标注完整性，`false` 时看 `notes` 原因；
  跨端边界（Android Cookie 枚举、PWA HttpOnly 读不到等）见
  `docs/full-backup.md`，不要向用户保证「100% 无损」。
- 安全：解包拒绝路径穿越/符号链接/超限包；恢复确认不可绕过；
  只恢复可信备份。命令行校验/解包：
  `python3 tools/full-backup.py verify <包>`（pack/unpack 同工具）。
- 与「版本快照」区别：快照是本机回滚站点文件（保留最近 5 个）；
  完整备份是跨机迁移（含 Web 存储）。换机/重装前用完整备份。

### 7.3 StarDock API v2（`window.StarDock`，桌面要点）

四端同一套 JS（`api/stardock-api.js`），差异只在宿主适配器。
**先探测再调用，永不抛错**：不支持/未声明/已撤销/用户取消/超时
一律返回 `false` 或 resolve `false`，页面必须写降级分支。

```js
const SD = window.StarDock;
if (SD?.available && SD.version === 2) {
  const caps = SD.capabilities();        // 反映平台 + 当前有效权限集
  if (caps.notifications) await SD.notify({ title: '星坞', body: '好了' });
  const state = await SD.permissionState(); // {declared,granted,effective,tiers,networkAllowlist}
}
```

- 权限闸：能力调用先过声明∩授权+时效+白名单；manifest 没声明的
  敏感权限恒 `false`。写页面时权限按实际声明（§3），可用
  `stardock-cli infer` 推断并看文件:行证据。
- 桌面实现要点：`updateWidget` = 置顶小窗（320×150，可拖动记位置，
  关主窗口后与托盘常驻）；`backgroundSync` = 主进程常驻调度+托盘
  （关主窗口继续跑，可选 `runAtLogin` 登录隐藏启动，托盘退出即停、
  下次启动逾期补跑一次；页面 JS 不在后台运行，宿主可选 GET https
  `url` 并排队事件给 `onSync`）；`addShortcut` 在桌面生成
  .lnk/.webloc/.desktop；`secureStore.backing='os-safe-storage'`
  （系统钥匙串不可用时拒绝写入、不明文落盘）；`share` 为剪贴板降级；
  震动/触感桌面恒 `false`；相机/麦克风/定位/蓝牙/NFC 走 Web 标准
  且仍受权限闸约束。
- 文件/照片/录音以 `{name,size,type,dataUrl}` 返回，选取 ≤10MB、
  保存 ≤50MB。订阅型（`watchLocation`/`onMotion`/`onOrientation`）
  返回取消函数，失败返回 `false`。
- 完整方法表与四端矩阵见 `docs/capability-api.md`；不要凭记忆
  编造方法名，拿不准就查该文档或让页面 `capabilities()` 实测。

## 8. 更新自检

App 设置页含 GitHub 仓库/Releases/Issues 链接；启动自动+手动检查更新，
有新版横幅提醒跳转下载，可关闭自动提醒、可忽略此版。只查公开接口，
不上传数据。帮用户更新时引导到官方 Releases 下载新版覆盖。


## 9. MCP 接入指南（让 AI 客户端直接调星坞工具）

`tools/stardock-mcp` 是零第三方依赖的 MCP server（stdio、换行分隔
JSON-RPC 2.0），复用 `tools/stardock-cli` 全部逻辑，CLI 与 MCP
行为一致。星坞不内置 AI、不调用模型、不上传数据；MCP 只是把本地
工具暴露给外部 AI 客户端。完整规范见 `docs/mcp.md`。

### 9.1 接入三步

1. **准备**：本机有 Python 3；拿到仓库（克隆或下载源码），记下
   `tools/stardock-mcp` 的绝对路径；定一个「项目根目录」
   （AI 只能读写它下面的路径）。
2. **配置客户端**（字段名以各客户端文档为准，通用形态）：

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

   Windows 注意：`command` 可能是 `python`/`py`（以本机能跑通
   `python --version` 为准），路径用正斜杠或转义反斜杠；
   `STARDOCK_MCP_ROOTS` 多个根用系统路径分隔符
   （macOS/Linux `:`，Windows `;`）。未设时默认为 server 启动时
   工作目录——显式设置更可控，**不要把根设成整个主目录**。
3. **验证**：重启/刷新客户端后应能看到 20 个 `stardock_*` 工具；
   先让 AI 对一个示例项目跑 `stardock_check`（只读）确认通路，
   再跑打包类写操作。看不到工具先查 §12 MCP 排障。

### 9.2 工具清单（20 个）与推荐工作流

只读：`stardock_infer_permissions`（推断权限+证据）、
`stardock_check`（评分/问题/权限差集/外部域名）、
`stardock_share_link`、`stardock_screenshot_infer`、
`stardock_compat_api`、`stardock_lineage`、`stardock_inspect`、
`stardock_diff`（`oldPath`/`newPath`）、`stardock_verify`。
写操作另有 v3.21 新增：`stardock_scaffold`（模板起项目
blank/game/tool/lan，可选建完一键全链）、`stardock_dev`
（check→pack→share 一条命令，回步数/耗时）、`stardock_handoff`
（能力互发现/读交接/生成交接，`writeTo` 落盘时写，故不标只读）、
`stardock_preview_stop`。完整工具表与参数规范见
`docs/skill-mcp-standard.md`（与代码自动对表）。
写操作：`stardock_generate_manifest`（`write=true` 才落盘）、
`stardock_pack`（检查门禁后打包含 provenance）、
`stardock_preview`（一次性扫码预览）、`stardock_import`
（本地 Vite/React/静态目录导入，不联网、不跑仓库脚本）、
`stardock_fork`、`stardock_feedback`（反馈包 zip）、
`stardock_loop`（check→pack→share 一条龙）。

推荐 AI 工作流（已写入 server 的 `instructions`）：
生成代码 → `stardock_check` 按 `findings[].code/file/line` 修全部
error → `stardock_pack` → `stardock_preview` 请用户扫码真机验收 →
不满意整份重发、版本递增 → `stardock_share_link` 分享。
一键版：`stardock_loop`（error 时停在 check 并给修复清单）。

### 9.3 安全边界（必须转告用户）

- 路径白名单：所有入参路径（含 pack 的 `out`）必须在
  `STARDOCK_MCP_ROOTS` 内，白名单外拒绝——这是防 AI 误读
  `~/.ssh`、误写系统目录的硬边界，不要建议用户放宽到全盘。
- 无 shell、无 eval：不执行包内代码、不跑任意命令。
- `stardock_preview` 是唯一开网络端口的工具：必须显式传
  `confirmLanExposure=true`，一次性 token、TTL 30–1800 秒、
  下载即失效、局域网明文（可信 Wi-Fi 专用，响应带 warning）；
  手机端仍弹导入确认，工具无法绕过。
- author/id 只接受显式传入，provenance 哈希由打包工具计算。
- 星坞不内置 AI：MCP 客户端与模型由用户自备，数据不经星坞上传。

## 10. 示例（可直接照抄改）

### 10.1 一句话做应用（AI 闭环，CLI 版）

```bash
# 1) AI 写好单文件 index.html（零 CDN、charset、viewport-fit=cover、安全区兜底）
python3 tools/stardock-cli check ./my-app          # error 必须清零（评分/权限差集/兼容/体积/安全）
python3 tools/stardock-cli pack ./my-app -o my-app.stardock --source ai-skill
python3 tools/stardock-cli preview my-app.stardock # 终端二维码，手机扫码确认导入（可信 Wi-Fi）
python3 tools/stardock-cli share my-app.stardock   # 分享链接（本地内容链接只含名称预览，包另行发送）
# 一键版：python3 tools/stardock-cli loop ./my-app --preview
```

### 10.2 联机页面最小骨架（`window.StarDockLAN`）

```js
const LAN = window.StarDockLAN;
document.querySelector('#send').onclick = () => {
  LAN.send({ type: 'chat', text: '你好' });  // 广播；定向用 send(data, peerId)
  render('我', '你好');                        // 发送者本地不回显，自行渲染
};
LAN.onMessage(({ from, data }) => { if (data?.type === 'chat') render(from, data.text); });
console.log(LAN.peers(), LAN.state());       // 成员列表 / 连接状态
```

双设备导入同一页面，一台建房一台输 4 位配对码加入即可试；
完整示例见仓库 `examples/lan-party.html`。加密分级见 §5。

### 10.3 API v2 降级写法（桌面无震动、分享走剪贴板）

```js
const SD = window.StarDock;
async function shareIt() {
  if (SD?.capabilities().share) return SD.share({ title: document.title, url: location.href });
  await navigator.clipboard?.writeText(location.href).catch(() => {});
}
const off = SD?.backgroundSync?.onSync?.(({ tag }) => console.log('sync', tag));
```

### 10.4 完整备份命令行校验

```bash
python3 tools/full-backup.py verify app.sdbackup.zip   # 校验清单与结构
python3 tools/full-backup.py unpack app.sdbackup.zip -o out/  # 解包查看（勿分享含登录数据的包）
```

## 11. v3.20 桌面工作区与工具链升级（桌面 1.12.0 起）

- **配置库搜索/排序/筛选**：侧栏搜索框（名称/入口/来源/权限/加密标记，
  空格 AND，⌘K/Ctrl+K 聚焦）、排序（最近更新/名称/最近导入/最早导入）、
  状态筛选（运行/挂起/停靠），计数显示「可见/总数」。
- **批量操作**：卡片多选 + 全选可见/清空，批量快照/完整备份（选目录
  逐包落盘，含登录数据先明示）/清除存储/删除，逐项成功失败汇总。
- **工作区恢复**：设置「启动时恢复上次工作区」默认关；开启才按上次
  窗格布局（机型/横竖屏/激活项）重开，默认冷启动只进主界面不变。
- **开发者面板四页签**：控制台/存储/性能/快捷键（⌘J、⌘⇧J 诊断）；
  存储诊断只计 Cookie 数量不回显值，性能页看生效档与进程 CPU/内存。
- **原生菜单+快捷键**：文件/编辑/视图/窗口/帮助菜单，⌘O 导入、
  ⌘⇧P 粘贴导入、⌘, 设置、⌘R 刷新窗格、⌘⇧D 加屏、⌘⇧S 截图、
  ⌘1–9 切可见配置（Windows 用 Ctrl）。
- **MCP 17 工具**：新增 `stardock_inspect`/`stardock_diff`/
  `stardock_verify`/`stardock_preview_stop`，另有 Resources
  （`stardock://spec/*` 摘要）与 Prompts（create-app/fix-from-check/
  remix）；参数非法回 JSON-RPC -32602，默认输出落源路径旁且须在
  白名单根内，`out` 强制后缀。
- **CLI 18 子命令**：新增 `inspect`/`diff`/`verify`/`doctor`
  （均支持 `--json`），`pack --json`；发版前用 diff 查权限增减与
  版本号是否递增，verify 复算溯源哈希。

已知未做（如实说未做并给替代）：桌面 App 内嵌 MCP server（现手动
配置 `tools/stardock-mcp`）、远程 MCP 传输（暂不做）。

### 11.1 v3.21 便捷与交接（桌面 1.13.0 起）

- **命令面板**：⌘K/Ctrl+K 搜配置 + 一键动作（导入/发送/打包/
  交接），键盘导航，禁用动作置灰给原因。
- **最近项目条**：一键重推到手机 / 重新打开 / 打包分享。
- **统一交接**：复制 agent 交接指令、导出/导入状态交接包
  （`.stardock-handoff` JSON，拖放可导入）；只含名称级状态，
  无路径/地址/存储/凭据。手机日志回传、CLI/MCP 交接同形，
  收到先解析 `stardock-handoff` 块，不要重复问环境。
- **CLI 22 子命令**：新增 `scaffold`（模板起项目，`--dev` 建完
  一键全链）、`dev`（check→pack→share + 步数/耗时统计）、
  `watch`（热重打包，只打包不推送）、`handoff`（`--discover`
  能力互发现地图）；均支持 `--json`/`--handoff-file`。
- **MCP 20 工具**：新增 `stardock_scaffold`/`stardock_dev`/
  `stardock_handoff`。
- **手机端**（iOS 3.21.0 / Android 1.19.0）：剪贴板一键导入提示
  （导入前仍确认，不静默覆盖）、最近导入一键重开、开发日志一键
  回传 AI、复制交接指令。

## 12. 常见问题排查（按顺序）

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


性能/发热：先看设置页「当前生效」是否被智能温控压档（压档是
保凉不是故障，冷却后自动恢复）；风扇吵/接电池切节能，插电重活
切性能；改档后内核开关要重启才完全生效。节能下后台页面被冻结
重开丢页面内状态属预期（联机房间窗格除外），重要状态让页面存
localStorage/IndexedDB。页面本身卡查控制台与页面代码，壳三档
不限制页面帧率。

完整备份恢复失败：确认选的是 `.sdbackup.zip` 且包未损坏
（`tools/full-backup.py verify` 先校验）；看确认框的
`completeness`/`notes`，跨端缺项（如 PWA 备份的 HttpOnly
Cookie）恢复后需重新登录属如实标注不是丢数据故障；超限/含
符号链接的包会被拒绝，不要教用户改包绕过。恢复是新建配置，
找不到原配置先看配置列表有没有多出新配置。

API v2 返回 `false`：按序查 `SD.available`/`SD.version===2` →
`capabilities()` 该能力是否为 true → manifest 是否声明对应
权限 → 用户授权开关/tier 是否撤销 → 桌面固有不支持项
（震动恒 false、分享剪贴板降级）。不要建议页面绕过权限闸
直调 Web 标准冒充已授权。

MCP 连不上/工具不出现：① 客户端配置 JSON 是否合法、字段名
是否符合该客户端文档；② `args` 路径是否为 `tools/stardock-mcp`
绝对路径且文件存在；③ `command` 在本机能否跑
（macOS/Linux `python3 --version`，Windows 试 `python`/`py`）；
④ 改配置后是否重启/刷新了客户端；⑤ 工具报错「路径不在允许
根目录」是白名单在工作——把项目移进 `STARDOCK_MCP_ROOTS`
或把根改到项目父目录，不要放宽到全盘；⑥ preview 报错先查
是否传了 `confirmLanExposure=true` 与可信 Wi-Fi。仍不行用
CLI 同名命令验证（`stardock-cli check <路径>`），CLI 通而
MCP 不通就是客户端配置问题。

## 边界

- 不索要用户的签名证书、p12、keystore、账号密码或验证码。
- 不建议关闭 Gatekeeper/SmartScreen/防火墙等系统保护。
- 试验性功能（局域网联机、一条龙推送/热同步）必须标注试验性与加密分级（DevPush 仍明文），不编造未实现能力（如跨网推送、静默导入）。
- 手机端导入确认与自动同步勾选永远由用户本人在手机上操作，不代点、不绕过。
- 商业使用引导联系作者授权（仓库 Issue 模板），不公开私人联系方式；
  源码开放非商业口径不写成「开源」，公开上传/投稿审核关闭、
  精选仅官方渠道，不承诺帮用户上架精选。
- 完整备份含登录数据：不索要、不代传用户的备份包；MCP 路径白名单
  不建议放宽到主目录/全盘，preview 明文暴露须用户显式确认。
- 路线图功能未落地前不宣传为已实现，不编造入口与参数。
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

Host capability API v2: `window.StarDock` (`version===2`, same JS on
iOS/Android/desktop/PWA; probe `capabilities()` first, unsupported or
ungranted always resolves `false`, never throws). Desktop specifics:
widget = always-on-top mini window, backgroundSync = resident main
process + tray (optional run-at-login), secureStore =
`os-safe-storage`, share = clipboard fallback, haptics/vibrate always
false. Performance modes 性能/均衡 (default)/节能 + smart thermal
throttling (steps down only, never above the user's mode; kernel
switches apply on restart). Full backup (`.sdbackup.zip`,
stardock-full-backup v1) moves site files + localStorage/IndexedDB +
cookies across platforms — it contains login data, treat it like a
credential. MCP: `tools/stardock-mcp` (stdio JSON-RPC, 20 tools,
path allowlist via `STARDOCK_MCP_ROOTS`, preview needs explicit
`confirmLanExposure=true`); recommended loop check → pack → preview
(user confirms on phone) → share, or one-shot `stardock_loop`.
Source-available noncommercial license (not OSI open source); public
upload/review is closed, curated listing is official-channel only.
MCP resources (`stardock://spec/*`) and prompts are implemented.
Roadmap items in §11 (embedded desktop MCP, remote MCP) are not
implemented — do not present them as shipped.
