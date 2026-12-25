# 星坞 StarDock 平台扩展方向探索（探索组 4）

> 📌 **历史快照（非当前状态）**：本文记录当时（2026-12-25 前后）的基线、调研与结论，其中版本 / 签名 / 加密口径均为当时状态，不代表当前；当前版本与口径以仓库根 `version.json`、README 与 `CHANGELOG.md` 为准。


> 范围：只探索研讨 + 可行性验证，不改代码、不发版。基于本地仓库 `~/workspace/htmlshell-repo` 现状（2026-12-25）与公开资料核查。
> 现状基线：iOS 未签名 IPA（自签）/ Android APK（debug 签名，实验版）/ 桌面 Electron DMG+EXE（未签名未公证，`desktop/package.json` 中 mac `identity:null, hardenedRuntime:false`，win `signAndEditExecutable:false`）/ PWA 轻量版（`docs/pwa/`，单文件 HTML + localStorage）/ AltStore·SideStore 源 + GitHub Pages 安装页。许可：PolyForm Noncommercial 1.0.0（source-available，非 OSI 开源，商业使用需书面授权）——**这一条是多个「免费签名计划」的资格分水岭，见 §5**。

## 结论先行：推荐 Top 3

| 名次 | 方向 | 一句话理由 | 现金成本 |
|---|---|---|---|
| **1** | **Windows 走 Microsoft Store（MSIX/AppX）** | 唯一真正零成本、且能彻底消掉 SmartScreen 的桌面签名解法；electron-builder 现有版本已有稳定 `appx` target，改动面小 | **$0**（个人开发者注册已免费） |
| **2** | **PWA 二期增强（ZIP 整站 + IndexedDB/OPFS + 多开隔离）** | 把「免自签」入口从玩具级拉到接近原生版，是 iOS 用户转化漏斗的第一级，也是桌面/ChromeOS 的免费兜底端 | **$0**（纯前端，托管已在 Pages） |
| **3** | **Apple $99/年「一包打尽」决策包**（App Store + Mac 公证 + TestFlight 同一会员） | Mac 公证没有零成本正道、iOS 免自签也没有；$99 同时买下这两件 + 官方分发。**但有审核（4.2/4.7）与中国大陆 ICP 备案两道前置关，建议设触发条件再付费**（见 §6.4） | $99/年 |

紧随其后的是 **Android TV 同包适配**（零成本、小改动、纯增量人群），可与 Top 1/2 并行当快赢。**明确不做**：tvOS、watchOS/Wear OS 原生端、CarPlay/Android Auto——不是不想，是平台没有 WebView 或品类不开放，硬做等于重写成另一个产品（见 §3）。

---

## 评分总表

评分 1–5：价值/优先级越高越好；成本/风险越高越差（5=最贵/最险）。综合 = 价值×2 + (6−成本) + (6−风险)，满分 20，仅作横向比较。

| # | 方向 | 价值 | 成本 | 风险 | 优先级 | 综合/20 | 预估工作量* |
|---|---|---|---|---|---|---|---|
| 1 | Microsoft Store MSIX（Win 签名零成本解） | 5 | 1 | 2 | **5** | 19 | 2–4 人日 + Alejandro 注册验证 |
| 2 | PWA 二期增强 | 5 | 1 | 2 | **5** | 19 | 5–10 人日 |
| 3 | Apple $99 包（App Store+公证+TestFlight） | 5 | 3 | 4 | 4 | 15 | 5–15 人日 + 审核/备案周期 |
| 4 | Android TV / Fire TV 同包适配 | 3 | 1 | 1 | 4 | 16 | 2–5 人日 |
| 5 | Linux 桌面（AppImage + Flatpak/Flathub） | 2 | 1 | 1 | 2 | 14 | 1–3 人日 |
| 6 | 鸿蒙 HarmonyOS NEXT（ArkWeb 壳 + 华为市场） | 4 | 2 | 3 | 3 | 15 | 10–20 人日 + 备案/实名 |
| 7 | iPad / visionOS 优化（随 iOS 包） | 2 | 1 | 1 | 2 | 14 | 1–3 人日 |
| 8 | 车载：安卓车机大屏适配（非 CarPlay/AA） | 2 | 2 | 3 | 1 | 11 | 3–8 人日 |
| 9 | tvOS（Apple TV） | 1 | 5 | 5 | 0 不做 | 4 | 不可行（无 WebView） |
| 10 | 手表（watchOS / Wear OS） | 1 | 5 | 4 | 0 不做 | 5 | 不可行（无 WebView） |
| 11 | CarPlay / Android Auto | 1 | 5 | 5 | 0 不做 | 4 | 品类不开放 |

\* 人日为粗估（子代理并行可压缩日历时间）；不含真机矩阵与商店审核等待。

---

## 1. PWA 增强（优先级 5）

### 1.1 现状与短板（已核查 `docs/pwa/index.html` / `sw.js` / `manifest.webmanifest`）

- 只能导入**单文件 HTML**或粘贴代码；无 ZIP 整站、无 `.stardock` 包、无文件夹。
- 存储用 **localStorage**：容量约 5MB 量级、同步阻塞、整表 JSON 读写；页面已明示「清浏览器数据会丢失」。
- 查看器 iframe 为 `sandbox="allow-scripts allow-modals allow-forms allow-popups"`，**无 `allow-same-origin`** → 导入页面是 opaque origin，`localStorage`/IndexedDB 等存储 API 对被导入站点基本不可用，稍复杂的单页应用会坏。
- 无多开隔离、无导出/备份、无安装引导（iOS 需手动「分享→添加到主屏幕」）、manifest 只有一个 1024 图标、无 `shortcuts`/`share_target`/`file_handlers`、SW 为 cache-first 且靠手改缓存名发版。

### 1.2 可行性验证：能补到什么程度

关键结论：**PWA 可以补齐 ZIP 整站与多开隔离，技术路径成立；补不齐的是局域网联机与系统级文件关联（iOS 上）**。

| 能力 | 路径 | 平台现实 |
|---|---|---|
| ZIP / `.stardock` 整站导入 | 前端解压：`DecompressionStream('deflate-raw')`（Safari 16.4+/Chrome）或内嵌零依赖解压（可移植桌面版 `desktop/zip.js` 的中央目录解析逻辑，换掉 Node zlib）；沿用其路径穿越/zip bomb 防护 | ✅ 全平台可行，零依赖可控 |
| 大容量持久存储 | IndexedDB 存站点文件（Blob/ArrayBuffer）或 OPFS（`navigator.storage.getDirectory()`，Safari 15.2+、Chrome、Firefox 均支持）；`navigator.storage.persist()` 申请防回收 | ✅ 已安装 PWA 在 iOS 上豁免 7 天脚本存储清除；未安装的 Safari 标签页仍会被清——必须引导安装并明示 |
| 多开隔离 | 每站点一个虚拟路径前缀（如 `/pwa/site/<id>/…`），Service Worker 拦截 fetch 并从 IndexedDB/OPFS 回文件；各站点同源但靠路径+存储命名空间隔离。更强的 origin 级隔离在 PWA 内做不到（只有一个 origin），需在文案上与原生版区分 | ⚠️ 可行但弱于原生版的真隔离；被导入页面的 localStorage 仍是全 PWA 共享，需做 key 前缀垫片或明确标注 |
| 被导入站点存储可用 | iframe 加 `allow-same-origin`（与 `allow-scripts` 组合即等于放弃沙箱隔离，导入页可访问 PWA 自身存储）——**安全取舍需拍板**：要么保持 opaque origin（安全、站点存储坏），要么放开（好用、恶意站点可读其他站点数据）。折中：按站点信任级别二选一，导入时让用户选 | ⚠️ 产品决策，非技术问题 |
| 分享导入 | `share_target`（Android Chrome 支持，iOS Safari 不支持）；桌面 Chromium `file_handlers` 可注册 `.html/.zip/.stardock`「打开方式」（Safari/Firefox 不支持） | ⚠️ 渐进增强，有则用 |
| 安装体验 | `beforeinstallprompt`（Chromium）+ iOS 图文引导；iOS 16.4+ 已安装 PWA 可用 Web Push/Badging（星坞暂不需要推送）；manifest 补 `shortcuts`、多尺寸图标、`display_override` | ✅ |
| 局域网联机 | 浏览器无 mDNS/UDP/监听端口能力，WebRTC 需信令服务器（与零成本/无服务器定位冲突） | ❌ PWA 明确不做，继续引导原生版 |
| 后台/常驻 | iOS 无 Background Sync；Wake Lock（iOS 18.4+）可保屏幕常亮，适合展示类站点 | ⚠️ 部分 |

### 1.3 价值/成本/风险

- **价值 5**：iOS 免自签是当前最大的获客摩擦（7 天续签/证书门槛）。PWA 是唯一零门槛试用入口；二期后「试用→原生版」漏斗才成立。同时覆盖桌面浏览器、ChromeOS、安卓（免 APK）。
- **成本 1**：纯前端、现有 Pages 托管、零账号零费用。注意 GitHub Pages 国内可达性——已有 jsDelivr 镜像思路，PWA 静态资源可同样考虑 Cloudflare Pages 备选（`distribution.md` 已提）。
- **风险 2**：iOS 存储回收与配额（已安装豁免 7 天清除，但系统存储压力下仍可能回收，导出备份功能必须同步做）；SW 虚拟路由的相对路径/重定向边缘情况需测试矩阵；`allow-same-origin` 取舍若处理不当是安全口碑风险。
- **建议分期**：二期 A（IndexedDB 存储 + ZIP/`.stardock` 导入 + SW 虚拟路由 + 导出/导入备份 + 安装引导）；二期 B（share_target/file_handlers/shortcuts/Wake Lock 等渐进增强）。

---

## 2. 桌面签名/公证（Mac 公证 / Win 签名，含零成本选项与许可资格）

### 2.1 先说清许可对「免费计划」资格的影响（重要）

星坞是 **PolyForm Noncommercial**：非 OSI 批准许可，且保留商业授权（双重许可性质）。逐个核查免费计划：

| 免费计划 | 资格要求（核查结果） | 星坞是否合格 |
|---|---|---|
| SignPath Foundation（Win 免费代码签名） | 全部组件须 **OSI 批准许可且无商业双重许可**、无专有组件、活跃维护、已发布、MFA、公开 code signing policy、每版人工批准；证书签发给 SignPath Foundation（发布者显示为基金会）[1] | ❌ **不合格**：PolyForm 非 OSI + 商业授权保留，两条都踩。除非改许可（与 Alejandro 已定的非商业策略冲突），否则不要在这条路上花时间 |
| Apple 开发者年费豁免 | 仅限**非营利组织/认证教育机构/政府实体**等法人，且不得销售数字商品；**个人、个体户、单人业务明确排除** | ❌ 不合格：个人开发者无豁免，$99 照付 |
| Microsoft Store 个人开发者 | 个人注册已免费（2025 年起免原 $19），身份证件+自拍验证；MSIX 由微软重签 [2][3] | ✅ **合格且与许可无关**：商店分发不要求开源许可，非商业许可的免费应用可上架（需在商店页如实标注许可） |
| Azure Trusted Signing（现 Artifact Signing，~$9.99/月） | 组织限美/加/欧盟/英；**个人仅限美国/加拿大** [3] | ⚠️ 若维护者不在美加，个人身份大概率不合格；且是月费非零成本 |
| F-Droid / IzzyOnDroid（安卓，顺带提醒） | 要求自由软件许可与可复现构建 | ❌ PolyForm 同样大概率不合格——`distribution.md` 的待办表建议据此修正预期（本组不展开） |

**结论：非商业许可关掉了「靠开源身份白嫖签名」的门（SignPath、F-Droid、Apple 豁免），但没关掉「靠商店重签」的门（Microsoft Store）。** 这是许可策略的已知代价，应在路线图里明示，避免后续反复尝试申请被拒。

### 2.2 Windows：零成本正道是 Microsoft Store

- **现状痛点**：未签名 NSIS/portable EXE 触发 SmartScreen 强警告，企业环境可能直接拦截；自签名证书对公众分发无效（等于没签）[3]。
- **方案**：给 electron-builder 加 `appx` target（现用 25.x 已稳定支持；更新的 `msix` target 在 27 预览版，暂不必追）[4]。流程：Alejandro 用个人微软账号在 storedeveloper.microsoft.com 免费注册（注意入口，走旧 Partner Center 入口可能仍见收费流程）→ 预留应用名 → 把 Partner Center 的三项 identity 值填入 appx 配置 → 出包提交 → 微软认证后**重签**，用户从商店安装无 SmartScreen、无需自备证书，更新由商店托管 [2][3][4]。
- **注意点**：① 商店版需关闭自更新逻辑（`process.windowsStore` 判断，electron-updater 不支持 AppX）[4]；② MSIX 容器对文件系统/注册表的虚拟化要实测：星坞的文件关联（`.stardock/.html/.zip`）、协议 `stardock://`、局域网监听（NSD/防火墙提示）、站点数据落盘位置，在 MSIX 下行为与 NSIS 版可能不同，必须过一遍功能矩阵；③ 版本号须以 `.0` 结尾等商店包规范；④ 商店审核同样会看「空壳」问题，但 Windows 商店对工具类/本地文件类应用的容忍度显著高于 Apple，且星坞有真实本地功能（导入/多开/模拟/联机），风险可控；⑤ 直链下载的 EXE 仍未签名——商店版解决的是「官方推荐渠道」，GitHub Release 的 EXE 继续保留并在安装页引导优先商店版。
- **付费备选（不推荐现在）**：OV 证书约 $150–300/年且新证书仍需积累 SmartScreen 信誉、非即时免警告；EV 已无即时免警告优势 [3]。在商店免费方案存在的前提下，为直链 EXE 买证书性价比很低。
- **winget / Scoop**：可做分发便利（`distribution.md` 已列待办），但**不解决签名/SmartScreen**，不要误以为上了 winget 就免警告。

### 2.3 macOS：没有零成本正道，只有缓解

- **事实**：Developer ID 证书与公证服务**只对付费 Apple Developer Program 会员开放**，免费账号拿不到 [5]。未公证应用被 Gatekeeper 拦截；macOS Sequoia 起旧的 Control-点击绕过已失效，用户须去「系统设置→隐私与安全性」手动放行，流失率很高 [5]。
- **零成本缓解（治标）**：ad-hoc 签名（Apple Silicon 运行底线，electron-builder 默认即有）+ 安装页图文放行指引 + 提供 `xattr -dr com.apple.quarantine` 一行命令给进阶用户；Homebrew cask 分发可降低安装摩擦但**同样不免 Gatekeeper**（quarantine 属性仍在）。这些只能把「打不开」变成「多点几下」，无法变成「双击即开」。
- **正道**：$99/年会员 → Developer ID 签名 + Hardened Runtime（当前 `hardenedRuntime:false` 需改并配 entitlements，Electron 需 JIT 等例外项）+ notarytool 公证 + staple。**关键：这 $99 与 iOS App Store 是同一个会员**（一份会员覆盖 iPhone/iPad/Mac/Watch/TV/Vision Pro 全部平台 + TestFlight + 公证）[6]，所以 Mac 公证不应单独决策，应并入 §6 的 $99 决策包。

---

## 3. TV / 车载 / 手表新端

### 3.1 Android TV / Fire TV（优先级 4，快赢）

- **可行性 ✅**：Android TV 有系统 WebView（且 TV 质量准则要求网页内容只能用 WebView、不得拉起浏览器）；同一 APK 加 Leanback 入口即可出现在 TV 主屏：`LEANBACK_LAUNCHER` category、`android.software.leanback` feature、触屏声明 `required=false`、320×180 banner [7]。当前 Manifest 尚未包含这些（已核查），且相机/麦克风/定位已声明 `required=false`，基础条件不错。
- **真正的工作量在交互**：遥控器 D-pad 焦点导航（壳 UI 焦点顺序、被导入站点的方向键滚动/空间导航垫片）、10 英尺 UI 字号、overscan 安全边距、TV 上无文件选择器的导入路径（靠局域网推送/扫码——正好复用已有 DevPush/LAN 能力，这是星坞的差异化卖点：手机把站点推到电视上跑）。
- **分发**：侧载 APK 零成本先行（TV 用户侧载接受度高）；Google Play TV 需 $25 一次性 + TV 质量审核，后置。Fire TV（Fire OS）同 APK 大概率可跑，需实测 WebView 版本。
- **价值 3**：人群小于手机，但场景真实（大屏展示、联机小游戏上电视、信息屏），且是「多端停靠」叙事的加分项。成本 1、风险 1。

### 3.2 tvOS / Apple TV（不做）

- **不可行 ❌**：tvOS **没有公开 WebView**（WKWebView 不在 tvOS SDK，HIG 明示不支持），也不能自带引擎（无 JIT entitlement + 审核准则 2.5.6 要求网页浏览用 WebKit）[8]。星坞的核心就是跑用户 HTML，tvOS 上无路可走；原生重写等于做一个不跑 HTML 的「星坞」，失去产品定义。tvOS 本地存储还只有可被系统清掉的 Cache。**结论：明确写入不做清单，等 Apple 开放 WebView 再议。** 替代叙事：iPhone/iPad/Mac AirPlay 投屏到 Apple TV，安装页可加一句指引。

### 3.3 车载（CarPlay / Android Auto 不做；安卓车机大屏低优先级）

- **CarPlay ❌**：只开放约 11 个品类（音频、导航、消息、充电/停车、快捷点餐等），每类需 Apple 单独 entitlement 审批；浏览器/通用 HTML 容器不在品类内，模板化 UI 也无法承载 WebView [9]。
- **Android Auto ❌/⚠️**：品类同样受限；「停泊应用」含视频/游戏/浏览器三类，但浏览器类仅 AAOS（车载原生系统）beta、Android Auto 不支持，且上架需 Play 审核与车载质量准则 [10]。为停泊浏览器场景投入不划算。
- **安卓车机大屏（后装/国产车机直接装 APK）⚠️**：技术上就是大屏 Android，现有 APK 多半能装能跑；要做的是横屏大屏适配与驾驶安全自律（行车中禁用交互类站点？至少加停泊提示）。价值 2、风险 3（安全与合规口碑），优先级 1——**只做「能跑不崩」的兼容性确认，不做专门适配与宣传**，更不要宣传行车使用。

### 3.4 手表（watchOS / Wear OS 不做；伴侣小组件可议）

- **不可行 ❌**：watchOS 无 WKWebView（WebKit 不在 watchOS SDK，私有 API 过不了审；系统仅提供给链接用的基础查看器，第三方 App 无法嵌入）[11]；Wear OS 同样无可用 WebView 承载任意 HTML。表盘尺寸跑用户站点本身也无场景。
- **唯一合理形态**：原生伴侣（手表上看站点列表、点一下在手机上打开/推送状态），但这要求先有 $99 会员 + SwiftUI watch target，且价值存疑。**结论：不做；若将来 $99 包落地且有余力，再评估 iOS 小组件/Live Activity（同样需原生 target）而非手表端。**

### 3.5 顺带评估的两个「新端」

- **鸿蒙 HarmonyOS NEXT（价值 4 / 优先级 3）**：国内用户基数真实，华为开发者注册免费，ArkWeb 可承载 HTML 壳（需 ArkTS 原生壳 + 文件/权限桥接，等于第四个原生端）；上架需实名、App 备案、隐私政策，网页封装类同样面临「缺原生价值」驳回风险 [12]。工作量 10–20 人日且需鸿蒙真机验证。**建议：列入中期候选，触发条件=国内用户反馈中鸿蒙需求明确出现，或安卓版真机矩阵稳定后。**
- **Linux 桌面（价值 2 / 优先级 2）**：electron-builder 现成支持 AppImage/deb；Flathub 分发免费且有签名/更新托管。改动小、人群小，适合当「顺手」项与桌面版打包流水线一起做。ChromeOS 由 PWA + 安卓版覆盖，不单独做。

---

## 4. App Store $99 路径（优先级 4，设触发条件）

### 4.1 $99 买到什么

一份 Apple Developer Program 会员（个人或组织同价 $99/年）覆盖全部 Apple 平台分发 + TestFlight + App Store Connect + Mac 公证/Developer ID + Xcode Cloud 基础额度 [6]。对星坞即：**iOS 免自签官方版 + Mac DMG 双击即开 + TestFlight 内测渠道**，三件当前最大的分发摩擦一次解决。个人账号的代价：商店卖家名显示**个人法定姓名**（组织账号需法人实体 + D-U-N-S）；年费停缴则应用下架、公证失效，已装用户不受影响但无法更新。

### 4.2 审核风险：空壳类应用的真实关口

- **准则 4.2（最低功能）**：应用须超越「重新包装的网站」，无持续娱乐价值或足够实用性的薄壳会被拒 [13]。星坞的抗辩点是真实的：本地文件导入/整站运行、多开隔离存储、屏幕适配、局域网联机、离线运行——这些 Safari 做不到。提审时必须**预装示例站点**让审核员打开即有内容、附审核说明逐条映射原生能力，否则「打开是空的」极易触发 4.2。
- **准则 4.7（小程序/小游戏）**：明确允许 HTML5/JavaScript mini apps 不内嵌于二进制，但开发者对其中全部软件负责（合规、内容、不得向第三方软件暴露原生 API、数据/权限共享需用户同意）[13]。星坞的 LAN API（`window.StarDockLAN`）向用户导入站点暴露原生能力，**正踩 4.7.2 的字面红线**，提审版可能需要对 App Store 版做能力裁剪或向 Apple 说明/申请——这是最需要提前研讨的一条。
- **执行下载代码（2.5.2 精神）**：用户导入本地 HTML 运行，与「下载代码执行」的边界靠 4.7 框架与本地文件属性抗辩；同类 HTML 预览/代码编辑应用在商店有先例，但无保证。局域网推送（DevPush）让代码从另一设备进入，更敏感，商店版可能需关闭或加显著用户确认。
- **内容责任**：用户导入内容不受控，审核可能要求内容过滤/举报机制（1.2 用户生成内容）的类比适用；至少要有「导入前权限声明」（`.stardock` 清单已在做）与本地-only、无分发/无社交的定位说明。
- **许可与商店条款**：免费应用 + 非商业许可本身不冲突；但若将来商店版收费/IAP，需复核 PolyForm 条款与 Apple 标准 EULA/自定义 EULA 的衔接，且商业授权收入与商店分成叠加。此项建议付费前做一次法务自查（非本组能定论）。

### 4.3 中国大陆 ICP 备案（容易漏的硬关）

在中国大陆店面提供 App 需 ICP 备案号（工信部要求，Apple 在 App Store Connect 校验；无备案号则大陆店面不可见，其他地区不受影响）[14]。备案经云服务商接入系统办理，需主体证件、App 名称三处一致、发布证书指纹等，周期约 2–3 周 [14]。**若目标用户以国内为主，备案是与 $99 同级的关键路径**，应与提审并行启动；也可先上其他地区、大陆后补。

### 4.4 建议的触发条件（满足其一再付费）

1. 打赏/商业授权等收入累计覆盖首年 $99（与 `distribution.md` 既有顺序一致）；或
2. 自签摩擦成为用户反馈第一痛点（掉签/续签类 issue 占比显著）；或
3. Mac 桌面版用户量起来、Gatekeeper 放行成为主要流失点。
付费前先完成两件零成本准备：① 提审包预演（示例站点、审核说明、4.7 能力裁剪清单、隐私标签/政策）；② ICP 备案材料清单与接入商选型。**不要在没准备好审核叙事时先交钱**——会员期从付款起算，审核拉锯烧的是年费。

---

## 5. 汇总建议与顺序

1. **立即（零成本）**：Microsoft Store MSIX 立项（Alejandro 注册验证是唯一外部依赖，尽早启动）；PWA 二期 A 立项。两者并行，互不阻塞。
2. **并行快赢**：Android TV 同包适配（侧载先行）；Linux AppImage 顺手产出。
3. **准备但不付费**：Apple $99 决策包的提审预演 + ICP 备案材料；触发条件达成即付款提审，Mac 公证随会员同步落地（Hardened Runtime entitlements 改造可提前在本地验证）。
4. **中期候选**：鸿蒙端（等需求信号）；Google Play（含 TV）$25 一次性——注意 Play 个人账号有封闭测试等额外要求，且与安卓正式签名迁移（路线图 P0）绑定决策。
5. **明确不做并写入路线图不做清单**：tvOS、watchOS/Wear OS、CarPlay/Android Auto；SignPath/F-Droid/Apple 年费豁免等与非商业许可冲突的免费计划不再尝试（除非许可策略变更）。

## 6. 待 Alejandro 拍板

- Microsoft Store：是否愿意以个人身份注册（需证件+自拍验证，卖家名公开显示）？
- PWA 二期：导入站点存储的沙箱取舍（安全优先 vs 好用优先 vs 按站点二选一）？
- Apple $99：认可 §4.4 的触发条件，还是直接付费抢跑？个人姓名作为商店卖家名是否可接受？
- 鸿蒙：是否列入中期路线（需实名与备案投入）？

---

### 来源

[1] SignPath Foundation 免费签名条件（OSI 许可、无商业双重许可等）：https://signpath.org/terms.html
[2] Microsoft Store 发布与免费注册、MSIX 重签：https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/publish-first-app
[3] Windows 代码签名选项对比（Store 免费重签、Azure 区域限制、OV 价格、自签名无效）：https://learn.microsoft.com/en-us/windows/apps/package-and-deploy/code-signing-options
[4] electron-builder appx/MSIX target 与商店发布注意点：https://storefast.app/guides/publish-electron-app-to-microsoft-store ；https://www.electron.build/docs/targets/
[5] Mac 公证须付费会员、Developer ID、Sequoia 后 Gatekeeper 变化：https://tokyomac.com/guides/macos-app-notarization-notarytool-remote-mac/
[6] Apple $99 会员覆盖范围（全平台+TestFlight+公证）：https://storeboard.digitalsauce.io/blog/apple-developer-account
[7] Android TV WebView 与 Leanback 清单要求：https://www.webtoapkfree.com/blog/webview-app-android-tv/
[8] tvOS 无 WebView：https://github.com/screentinker/screentinker/blob/HEAD/docs/tvos-player.md
[9] CarPlay 品类与 entitlement 限制：https://dev.mercdev.com/what-we-do/all-services/articles/carplay-android-auto-automotive-app-development-2026/
[10] Android 车载停泊应用品类（浏览器仅 AAOS beta）：https://composables.com/skills/android-android-for-cars-parked-apps
[11] watchOS 无 WKWebView：https://appnative.io/blog/can-a-web-app-run-on-apple-watch.html
[12] 鸿蒙上架流程/费用/备案/网页封装驳回风险：https://developer.cloud.tencent.com/article/2771257
[13] App Store 准则 4.2/4.7 要点：https://digitalsitesco.com/guides/website-to-app-store-guideline-4-2/ ；https://github.com/fabiofranco85/ios-app-scaffold/blob/HEAD/kb/app-store-review/design.md
[14] 中国大陆 App Store ICP 备案要求与流程：https://devoria.fr/zh-hans/blog/app-store-icp-filing-number-china

*注：外部政策（商店费用、品类开放、审核准则）会变，执行前以官方页面复核为准；本文未改动任何代码。*
