# 细粒度权限与审计（已实现 + 残余）

> **实现状态（API v2 落地）**：本文设计已在四端实现——16 项权限
> 枚举、声明 ∩ 用户开关、授权时效（仅一次/本次运行/始终）、
> 每域名白名单、更新变更对比、访问日志（仅元数据，90 天滚动）、
> 一键撤销（单项/整应用/全局敏感）。共享逻辑在
> `api/permission-core.js`，各端原生同语义移植。已知残余：
> 页面直读传感器事件在移动 WebView 无原生闸；Web 标准入口
> （getUserMedia/定位）不弹时效确认（可用 requestPermission
> 预授权）；PWA 域名闸为 fetch 包装尽力而为；小组件四端未实现。
> 下文保留原始设计与差距分析作对照。

本文是星坞权限体系的**审计层设计**：每应用 / 每次授权 / 每域名的细粒度
授权、权限变更对比、访问日志、一键撤销。能力面见
[capability-api.md](capability-api.md)，包声明格式与现行权限模型见
[stardock-package.md](stardock-package.md)，安全边界见仓库根 `SECURITY.md`。

> **状态标注约定**：每节先写「现状」（已实现，如实），再写「设计」（未实现
> 的目标形态）。设计部分不是已交付功能，不得在对外文案中宣称已具备。
> English summary at the end.

## 现行模型（基线，v3.14.2）

- 权限枚举（9 项）：`network` · `lan` · `storage` · `camera` ·
  `microphone` · `location` · `clipboard` · `downloads` · `notifications`。
- `.stardock` 包在 `manifest.json` 声明，导入前逐项确认，未声明默认拒绝；
  未声明内容（ZIP/裸 HTML/文件夹/粘贴/分享/深链）导入前弹未声明确认，
  只保留 `network` + `storage` 基线，敏感权限默认拒绝。无 manifest
  绝不比声明了权限的包权限更高；旧配置按默认集收紧。
- 执行层：相机/麦克风/定位/剪贴板桥/LAN/下载在原生桥与权限委托层拦截；
  `network` 拒绝覆盖三端导航、Android/桌面子资源、桌面 WebSocket；
  `storage` 拒绝在 Android 可关 DOM 存储/cookie，iOS/桌面无法完全禁用
  网页存储；移动端 `notifications` 无原生能力（恒拒绝桩）。
- 权限确认不是完整沙箱：基线仍可联网、存数据、消耗资源、展示任意界面。

这套模型解决的是「导入时知情同意 + 运行时闸门」。本文补的是导入之后
用户看不见、改不了、查不到的三件事：**粒度、变更、日志、撤销**。

## 1. 每应用细粒度（per-app）

**现状**：授权单位是「配置（profile）」——每个导入内容一个配置，
权限集在导入确认时一次性定死，存于配置元数据；运行时按配置闸门。
用户事后**不能**在设置里逐项开关某应用的某个权限：想收紧只能删配置
重导入（数据随之丢失），想放宽只能重新打包声明。同一包导入两次是
两个独立配置、两份授权，互不感知。

**设计**：

- 配置详情页新增「权限」区：9 项权限逐项开关，状态三值
  `已授权 / 已拒绝 / 未声明（不可开）`。未声明项不可由用户单方面开启
  （声明是作者意图 + 确认是用户同意，两者缺一不可）；已声明项用户可
  随时关、再开，立即生效于下一次能力调用，不重启页面不丢数据。
- 开关状态与 manifest 声明分离存储：`declared[]`（导入时快照，不可变）
  与 `granted{}`（用户当前选择，可变）；有效权限 = `declared ∩ granted`，
  未声明内容 `declared = [network, storage]`。
- `capabilities()` 与 Web 标准闸门读有效权限（capability-api.md 协商
  规则 4），关掉即探测为 `false`、调用被拒。
- 同 `manifest.id` 的多个配置在列表中聚合提示「同应用 N 个副本」，
  权限开关提供「应用到全部副本」选项，避免逐个改。

## 2. 每次授权细粒度（per-use / 一次性授权）

**现状**：只有「导入时全有/全无」一种时效。相机/定位等敏感能力一旦
声明并确认，页面在任何时刻（包括后台切回、无用户手势时）都可调用，
宿主仅限频，无「仅本次」概念；系统层授权（iOS/Android 系统权限框）
是宿主 App 级而非配置级，一个配置获准约等于全部配置搭车。

**设计**：授权时效三档，导入确认与配置权限区均可设，默认档按敏感度：

| 时效 | 语义 | 默认适用 |
|---|---|---|
| `always` 始终 | 声明 ∩ 开关即放行（现状行为） | `network`/`storage`/`lan`/`downloads` |
| `session` 本次运行 | 每次打开配置后首次调用弹宿主确认，本次运行内有效，退出即失效 | `clipboard`/`notifications` |
| `once` 仅一次 | 每次调用（或每组连续调用，如一次 `getUserMedia`）弹确认，单次有效 | `camera`/`microphone`/`location` |

- 确认框必须显示：应用名、权限名、人话用途（作者在 manifest 可选
  `permissionReasons{}` 填写，未填显示通用文案并标注「作者未说明用途」）、
  时效选择（仅本次 / 本次运行 / 始终，默认最严档）。
- 拒绝不惩罚：页面收到标准拒绝语义（`false`/`denied`/Promise reject
  按 Web 标准），宿主不重复弹框骚扰——同一运行内同一权限拒绝后
  冷却期内静默拒绝，用户可在配置权限区改判。
- 系统层授权与配置层授权取交集：系统拒绝时宿主引导去系统设置，
  不假装已授权。

## 3. 每域名细粒度（per-origin，network 专项）

**现状**：`network` 是布尔量：开了可连任意域名（含第三方追踪、数据
外发），关了全断（且子资源/WebSocket 覆盖各端不一，见基线）。作者
无法声明「只连我自己的 API」，用户也看不到内容实际连了谁。

**设计**：

- manifest 可选 `networkAllowlist: ["api.example.com", "*.cdn.example.com"]`
  （精确域名或单层通配，不支持路径/端口细化以免误配）；声明后
  `network` 有效范围 = 白名单内域名，名单外请求在导航/子资源/
  WebSocket/fetch 层拦截（覆盖面与现 `network` 拒绝同级并逐步补齐）。
- 导入确认明示白名单；未声明白名单 = 任意域名，确认文案须明示
  「可连接任意服务器」而非只写「联网」。
- 运行时新域名（未声明白名单时）不弹框（避免骚扰），但计入访问日志
  （见 §5）；声明了白名单时名单外拦截并记日志，配置详情可查看
  「被拦截的域名」并一键加入用户侧放行名单（用户放行与作者声明
  分开存储、分开展示）。
- 本地域名（配置自身源、LAN peer）不走白名单，分别由 `storage`/
  `lan` 权限管辖。

## 4. 权限变更对比（更新/重导入 diff）

**现状**：重导入/更新包时只展示新包的完整权限清单，用户需自己回忆
旧版声明了什么；新增敏感权限与「一直就有」在界面上无区别。DevPush
自动同步路径在「索取超出声明」时弹完整确认，但同样不做 diff 展示。

**设计**：

- 以 `manifest.id`（无 id 时以配置来源/内容哈希弱匹配并标注）找到
  被更新的旧配置，导入确认顶部展示 diff 区：
  `＋ 新增`（红，敏感项加粗）/ `－ 移除`（绿）/ `＝ 不变`（折叠）。
- 新增敏感权限（camera/microphone/location/clipboard/lan/notifications）
  必须逐项勾选才可继续，默认不勾；移除/不变项无需操作。
- 白名单变更同理 diff：新增域名逐条列出，`任意域名 → 白名单` 视为
  收紧（绿），反之为放宽（红）。
- diff 结果写入访问日志（§5），含旧/新权限集与用户选择。
- 无旧配置可比时（首次导入）维持现行全量确认，不显示空 diff。

## 5. 访问日志（access log）

**现状**：无面向用户的访问日志。宿主内部有崩溃日志与 LAN/桥的限频
记录，但用户无法回答「这个应用昨天用过我的定位吗、连过哪些域名、
被拒过几次」。拒绝事件仅当场提示（且有去重），事后无据可查。

**设计**：

- 每配置一条本地日志（不出设备、不上报），事件类型：
  `grant`/`deny`（导入确认、开关变更、once/session 弹框结果）、
  `use`（敏感能力实际调用：camera/mic/location/clipboard/downloads/
  lan 建房入房/notifications）、`network`（新域名首次连接、被白名单
  拦截）、`diff`（更新权限变更）、`revoke`（撤销动作）。
- 记录字段最小化：时间、配置 id、事件类型、权限/域名、结果；
  **不记录**内容数据（定位坐标、剪贴板内容、请求路径/参数、消息体）。
- 保留期：默认 90 天滚动删除，每配置上限条数封顶防膨胀；
  配置详情「访问记录」页按天分组、可筛选、可一键清空、可导出文本。
- 全局视图：设置里「隐私与权限」汇总页——按权限反查「哪些应用
  有相机权限/最近用过定位」，点进配置详情处理。
- 日志本身受保护：页面 JS 无任何读取接口；清空日志是用户动作并
  在全局视图留一条「已清空」标记（防内容诱导用户清痕后无迹）。

## 6. 一键撤销（revoke）

**现状**：无撤销入口。收回授权的唯一办法是删除整个配置（连数据
一起没）或去系统设置关宿主 App 的系统权限（影响全部配置）。
已打开页面中正在用的能力（如相机流）更无紧急切断手段。

**设计**：三级撤销，全部即时生效、不删数据（删数据是独立动作）：

| 级别 | 入口 | 效果 |
|---|---|---|
| 单权限 | 配置权限区开关关 | 该权限有效集移除；进行中的流/订阅宿主主动终止（停相机轨、断 LAN、取消通知排期） |
| 单应用 | 配置详情「撤销全部权限」 | `granted` 全关（基线 `network`/`storage` 一并关，页面变纯离线静态）；可一键恢复到声明集 |
| 全局 | 设置「隐私与权限 → 撤销所有应用的敏感权限」 | 全部配置敏感项（camera/mic/location/clipboard/lan/notifications）批量关，基线保留；操作前列影响清单确认 |

- 撤销后页面侧语义与「未声明」一致：`capabilities()` 为 `false`、
  Web 标准入口拒绝态，不弹框、不报错弹窗。
- 撤销与恢复都写访问日志；恢复不自动恢复 `once`/`session` 时效
  授权（重新走弹框）。
- 系统层权限不在撤销范围（那是宿主 App 的），界面明示区别并给
  系统设置跳转。

## 差距清单（按优先级）

| # | 差距 | 影响 | 建议落点 |
|---|---|---|---|
| P-1 | 无事后逐项开关/撤销，收紧只能删配置丢数据 | 用户对已导入内容失去控制，是审计体系最大缺口 | §1 权限区 + §6 单权限/单应用撤销，先做 |
| P-2 | 无访问日志，敏感能力用没用过无据可查 | 出事无法追溯，权限确认沦为一次性仪式 | §5 本地日志（先记 grant/deny/use/revoke，network 后补） |
| P-3 | 更新不做权限 diff，新增敏感权限混在全量清单里 | 作者可借更新悄悄扩权 | §4 diff 区 + 新增敏感逐项勾选 |
| P-4 | 授权只有「始终」一档，无 once/session | 相机/定位一次确认、永久可用 | §2 时效三档，敏感项默认 once |
| P-5 | `network` 布尔化，无域名白名单与连接可见性 | 开了即任意外发，用户/作者都无法收窄 | §3 白名单声明 + 拦截日志 |
| P-6 | 传感器（陀螺/方向）不在权限枚举内，未声明即可读 | 可做指纹/行为推断，与「未声明默认拒绝」口径不一致 | 新增 `sensors` 权限枚举并纳入闸门（capability-api.md v2） |
| P-7 | `capabilities()` 不反映权限状态（v1 六项均无需权限，暂无实际影响） | v2 敏感能力上线时若不修，页面探测与实际放行不一致 | 协商规则 4 落地：有效权限驱动 capabilities |
| P-8 | 系统层授权是宿主级，一个配置获准、全配置搭车（宿主闸是唯一隔离） | 宿主闸若有 bug，系统层无第二道防线 | 维持宿主闸为第一防线并加测试覆盖；文档明示（已明示） |
| P-9 | `storage` 拒绝在 iOS/桌面无法完全禁用网页存储 | 「拒绝存储」承诺打折 | 维持如实标注；探索 WKWebView/Electron 存储隔离的更强手段 |
| P-10 | 蓝牙/NFC/加密存储/后台同步无权限枚举（能力本身未实现） | v2 做能力时若先能力后权限，重蹈 P-6 | 能力与权限枚举同批设计（capability-api.md v2 预留） |

## 实施顺序建议

1. **P-1 + P-2 最小集**：`declared/granted` 分离存储、配置权限区开关、
   单应用撤销、grant/deny/revoke/use 本地日志——纯宿主侧，不改包格式，
   旧配置自动迁移（`granted` 初始化为导入时确认集）。
2. **P-3 diff**：导入确认加 diff 区（依赖 id 匹配，弱匹配标注）。
3. **P-4 时效**：once/session 弹框与冷却；manifest 可选
   `permissionReasons`（向后兼容的增字段）。
4. **P-5 白名单**：manifest 可选 `networkAllowlist` + 三端拦截对齐。
5. **P-6/P-7/P-10**：随 capability v2 同批：`sensors`/`bluetooth`/
   `nfc`/`secureStore`/`backgroundSync` 权限枚举与 capabilities 联动。

每步三端同形、旧包/旧配置向后兼容；包格式新增字段均为可选，
未知字段忽略（与现行未知权限字符串标注不静默丢弃的口径一致）。

---

## English summary

Current model (v3.14.2): nine manifest permissions, confirm-on-import,
undeclared content runs on a `network`+`storage` baseline with sensitive
capabilities denied by default, enforced at native bridges/permission
delegates (with honestly documented limits — not a complete sandbox).
This document designs the missing audit layer on top: per-app
permission toggles after import (declared vs granted stored separately,
effective = intersection), per-use grants (`always`/`session`/`once`
tiers, sensitive capabilities defaulting to `once`), per-origin network
scoping via an optional manifest `networkAllowlist`, permission-diff
review on package update (added sensitive permissions need explicit
opt-in), a local-only access log (grant/deny/use/network/diff/revoke,
metadata only, 90-day retention, no page-readable API), and three
levels of one-tap revocation (single permission / single app / global,
immediate, data-preserving, terminating live streams). The prioritized
gap list (P-1…P-10) leads with: no post-import toggles or revocation
(tightening means deleting the profile and its data), no access log,
no update diff, always-only grant duration, boolean network permission,
and sensors readable without any manifest declaration. Suggested order:
declared/granted split + toggles + minimal log first (host-only, no
package-format change), then diff, grant tiers, allowlist, and new
permission enums alongside capability API v2.
