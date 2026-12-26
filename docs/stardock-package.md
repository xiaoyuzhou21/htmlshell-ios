# .stardock 包格式规范（定版 v1 / 加密包 v2）

> Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock。本规范可自由实现，
> 实现时请注明出处「.stardock format by StarDock (xiaoyuzhou21)」。
> English: [stardock-package.en.md](stardock-package.en.md)
>
> **规范状态：定版。** 本文是 `.stardock` 格式的规范性文档
> （字段、权限枚举、provenance、版本兼容、严格校验与错误码以本文为准）；
> 加密包字节级细节见 [package-encryption.md](package-encryption.md)，
> 运行时能力接口见 [stardock-api-standard.md](stardock-api-standard.md)。
> 一致性验证：向量集 [stardock-format-test-vectors.json](stardock-format-test-vectors.json)
> （55 例合法/非法/带警告案例）+ 工具
> `tools/check-stardock-conformance.py`（`vectors` 跑向量出报告，
> `check <包>` 严格校验单包）。规范用语：**必须/不得** = 一致性要求，
> **应** = 强烈建议（偏离须有理由），**可** = 可选。两级校验并存：
> 宿主导入校验宽容向前兼容（未知字段/权限忽略并标注），
> 标准一致性校验更严（同类问题以 warning 报告，结构性问题 error）。

`.stardock` 是星坞 StarDock 的应用包格式：一个 ZIP 压缩包，根目录
放 `manifest.json`，其余为 HTML 整站文件。星坞识别后在导入前显示
图标、名称、版本与权限清单，用户确认后才导入。

它和裸 HTML 本质一样：内容都是同一套 HTML 整站，包只是多了一份
`manifest.json` 元数据。裸 HTML / 普通 ZIP 仍可导入运行，但属于
**未声明权限内容**：导入前弹未声明权限确认，运行只保留
`network` + `storage` 基线，敏感权限默认拒绝（见下「权限模型」）；
`.stardock` 的好处是带图标、名称、版本、权限确认、联机标记与
下文的 provenance 溯源信息，分享时更清楚、更可追溯，所以星坞
App 内分享默认打包成 `.stardock`，AI Skill 也默认交付 `.stardock`。
将来上架官方精选时须用 `.stardock` 包格式；日常自用与分享不强制。

## 结构

```
my-app.stardock (ZIP)
├── manifest.json      # 必填，根目录
├── index.html         # 入口（manifest.entry 指定）
├── icon.png           # 图标（manifest.icon 指定，建议 512×512 PNG）
└── ...                # css/js/图片等整站文件
```

## manifest.json 字段

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `formatVersion` | 整数 | 是 | 格式版本：普通包 `1`；加密包 `2`（仅官方精选，见 [package-encryption.md](package-encryption.md)） |
| `id` | 字符串 | 否 | 反域名唯一标识，如 `com.example.myapp` |
| `name` | 字符串 | 是 | 应用名称（≤ 60 字符） |
| `version` | 字符串 | 否 | 应用版本，如 `1.0.0` |
| `author` | 字符串 | 建议 | 作者名，防冒充与版权归属 |
| `description` | 字符串 | 否 | 一句话介绍 |
| `icon` | 字符串 | 否 | 包内相对路径，如 `icon.png`（建议 PNG/SVG，≤ 1 MB） |
| `entry` | 字符串 | 否 | 入口 HTML 相对路径，默认 `index.html` |
| `permissions` | 字符串数组 | 否 | 权限声明，见下；未声明默认拒绝 |
| `networkAllowlist` | 字符串数组 | 否 | 联网域名白名单（精确域名或 `*.example.com` 单层通配）；声明后只许连这些域名，导入确认明示 |
| `permissionReasons` | 对象 | 否 | 每项权限的用途说明，导入确认与权限面板展示 |
| `lan` | 对象 | 否 | 联机标记，见下 |
| `minAppVersion` | 字符串 | 否 | 最低星坞版本，如 `3.7` |
| `themeColor` | 字符串 | 否 | `#RRGGBB` 主题色 |
| `homepage` | 字符串 | 否 | 主页 URL |
| `license` | 字符串 | 否 | 包内容许可证，如 `MIT` |
| `sha256` | 字符串 | 否 | 内容哈希（算法同 `provenance.packageSha256`，见下） |
| `signature` | 字符串 | 否 | 作者签名（可选，防冒充；v1 仅预留字段） |
| `provenance` | 对象 | 否（推荐） | 溯源信息：作者/来源/时间/内容哈希，见下节 |
| `encryption` | 对象 | 否 | 加密字段，仅官方精选包启用、普通包不加密不设限，见 [package-encryption.md](package-encryption.md) |

### permissions 枚举

`network`（联网）· `lan`（局域网联机）· `storage`（本地存储）·
`camera`（相机）· `microphone`（麦克风）· `location`（定位）·
`clipboard`（剪贴板）· `downloads`（下载文件）·
`notifications`（通知）· `sensors`（运动传感器）·
`bluetooth`（蓝牙）· `nfc`（NFC）· `secureStore`（加密存储）·
`backgroundSync`（后台同步）· `files`（文件选取）·
`photos`（相册）

有效权限 = 声明 ∩ 用户开关：导入后可在每应用「权限」面板逐项
撤销/恢复、改授权时效（仅一次/本次运行/始终）、看访问日志、
一键撤销全部或全局撤销敏感权限。更新包（同 `id`）导入时展示
权限变更对比（新增/移除/白名单放宽或收紧），既有开关保留。
详见 [permission-audit.md](permission-audit.md)。

**未声明 = 默认拒绝**：运行时页面请求未声明权限会被拦截并提示。
未知权限字符串忽略并在导入确认中标注。

### 权限模型（包声明 vs 未声明默认）

三端（iOS / Android / 桌面）统一：

| 权限 | `.stardock` 已声明 | `.stardock` 未声明 | 未声明内容（普通 ZIP/裸 HTML/文件夹/粘贴/分享） |
|---|---|---|---|
| `network` 联网 | 允许 | 拒绝 | **允许（基线，确认时明示）** |
| `storage` 本地存储 | 允许 | 拒绝* | **允许（基线，配置隔离）** |
| `lan` 局域网联机 | 允许 | 拒绝 | 拒绝 |
| `camera` 相机 | 允许† | 拒绝 | 拒绝 |
| `microphone` 麦克风 | 允许† | 拒绝 | 拒绝 |
| `location` 定位 | 允许† | 拒绝 | 拒绝 |
| `clipboard` 剪贴板桥 | 允许 | 拒绝 | 拒绝 |
| `downloads` 下载 | 允许 | 拒绝 | 拒绝 |
| `notifications` 通知 | 允许 | 拒绝 | 拒绝 |
| `sensors`/`bluetooth`/`nfc`/`secureStore`/`backgroundSync`/`files`/`photos` | 允许† | 拒绝 | 拒绝 |

未声明内容导入前必须经用户确认（明示未声明、默认限制与下述边界），
不静默导入；无 manifest 绝不比声明了权限的包权限更高。本模型之前
导入的旧配置同样按未声明默认集收紧。需要敏感能力的普通内容应
打包为 `.stardock` 并声明权限，导入时逐项确认。

**权限确认不是完整沙箱**：`network`/`storage` 基线仍可联网请求、
存数据、消耗资源、展示任意界面；声明权限是能力不是意图。执行
程度以各平台网页引擎接口为限（*`storage` 拒绝在 iOS/桌面无法完全
禁用网页存储；†仍受系统权限与用户授权约束；`network` 拒绝覆盖
导航，子资源覆盖 Android/桌面、WebSocket 仅桌面）。完整边界见
仓库根 `SECURITY.md`「权限模型与边界」。

### lan 联机标记

```json
"lan": { "supported": true, "required": false, "protocol": "stardock-lan/1" }
```

`supported` 支持联机；`required` 必须联机才能用（`required=true`
时 `supported` 必须为 `true`）；`protocol` 为星坞 LAN 协议版本
（见 [lan-protocol.md](lan-protocol.md)），**定版写法为字符串
`"stardock-lan/<主版本>"`**；旧式整数写法（如 `1`）永久兼容，
读取方必须两者都接受并归一化为同一主版本，打包工具应写字符串形式。
`supported=true` 的包应同时声明 `lan` 权限，否则联机能力会被
权限闸拒绝。配置列表对 `supported` 的包显示联机徽标。

### provenance 溯源（可选，推荐填写）

`provenance` 记录这个包「谁做的、从哪来、何时打包、经谁分享、
内容有没有被改过」，让 `.stardock` 分享可溯源。整个对象可选，
子字段也全部可选；但只要填写，就必须如实——尤其哈希不得编造。
上架官方精选的包应填写 `author` / `source` / `packageSha256`。

```json
"provenance": {
  "author": "小明",
  "source": "ai-skill",
  "createdAt": "2026-12-25T06:48:00Z",
  "sharedBy": "阿星",
  "sharedAt": "2026-12-25T08:00:00Z",
  "packageSha256": "<64 位小写十六进制，由打包工具计算，勿手填>",
  "parentSha256": "<上一版的 packageSha256，可选>"
}
```

| 子字段 | 类型 | 说明 |
|---|---|---|
| `author` | 字符串 ≤60 | 原作者显示名（自称，未经验证，见防冒充说明） |
| `source` | 字符串 | 打包来源枚举，见下 |
| `createdAt` | 字符串 | 当前内容打包时间，ISO 8601 带时区，建议 UTC `…Z` |
| `sharedBy` | 字符串 ≤60 | 最近一次分享者显示名（转分享时更新） |
| `sharedAt` | 字符串 | 最近一次分享时间，ISO 8601 带时区 |
| `packageSha256` | 字符串 | 内容哈希，64 位小写十六进制，算法见下 |
| `parentSha256` | 字符串 | 派生/上一版包的 `packageSha256`，可选，用于版本谱系 |
| `forkedFromName` | 字符串 ≤60 | Fork/Remix 原作名称（`stardock-cli fork` 自动记录） |
| `forkedFromAuthor` | 字符串 ≤60 | Fork/Remix 原作者显示名 |
| `forkedFromSha256` | 字符串 | 原作 `packageSha256`，64 位小写十六进制 |
| `forkedFromAt` | 字符串 | Fork 时间，ISO 8601 带时区 |
| `forkNote` | 字符串 ≤200 | 二创说明（改了什么） |
| `distributionId` | 字符串 | 加密分发指纹，32 位小写十六进制，每份分发包唯一，由 `--encrypt` 生成，与 `encryption.watermark.distributionId` 必须一致 |
| `officialSource` | 字符串 ≤128 | 预留标识（官方目录条目引用）；未经签名验证，读取方不得据此显示官方来源，见防冒充说明 |

`source` 枚举：`app`（星坞 App 内打包/分享导出，也可写更具体的
`stardock-desktop` / `stardock-ios` / `stardock-android`）·
`ai-skill`（AI 经星坞 Skill 打包）· `website`（网站/在线工具生成）·
`cli`（`tools/pack-stardock` 等命令行工具）· `manual`（手工打包）·
`unknown`（来源不明）。未知取值接收方按原文显示，不拒绝导入。

#### packageSha256 定义（规范化内容哈希）

`packageSha256` 是**除 provenance 外的规范化内容哈希**，不是
`.stardock` 文件本身的哈希——文件哈希无法写回文件内部（自引用），
且 ZIP 时间戳/压缩方式/条目顺序不同文件哈希就不同，无法复算。
算法固定如下，任何实现都必须得到同一结果：

1. 取包内全部文件条目（不含目录条目），路径为包内相对路径、
   POSIX 分隔符 `/`、无前导 `./`；重名条目视为非法包。
2. `manifest.json` 的内容替换为其规范化 JSON 字节：解析后删除
   顶层 `provenance`、`sha256`、`signature` 三个自引用字段，
   再按对象 key 递归字典序排序、`separators=(",", ":")`、UTF-8 编码
   （非 ASCII 不转义）序列化。其余文件用原始字节。
3. 按路径 UTF-8 字节序排序，逐项喂入 SHA-256：
   `路径字节 + 0x00 + 内容字节长的十进制 ASCII + 0x00 + 内容字节 + 0x00`。
4. 结果为 64 位小写十六进制。顶层 `sha256` 若填写，必须用同一
   算法；与 `provenance.packageSha256` 同时存在时两者必须相等。

由此：转分享时只改 `sharedBy` / `sharedAt` 不改变哈希；改动任何
内容文件或 manifest 核心字段（名称、权限、版本等）哈希必变。
内容改版重新打包时应重算 `packageSha256`、更新 `createdAt`，
并把上一版哈希填入 `parentSha256` 形成谱系；内容未改的转分享
应保留 `author` / `source` / `createdAt` / `packageSha256` 原样，
只更新 `sharedBy` / `sharedAt`（且须经分享者同意，见隐私）。

打包工具已实现：`tools/pack-stardock <文件夹> --provenance
author=小明 --provenance source=ai-skill` 自动计算并写入哈希
（裸 `--provenance` 自动填 `source=cli` 与当前 UTC 时间；
也接受逗号分隔 `key=value` 或 JSON 对象）。`--check` 会重算
并校验哈希，不一致报错退出。

#### 接收方显示与警告规则

- 导入确认在名称/图标/版本/权限之外显示 provenance：作者
  （标注「作者自称」）、来源（枚举转中文标签）、打包时间、
  分享者与分享时间（如有）、哈希指纹（`packageSha256` 前
  8–12 位，供口头/跨渠道核对）、`parentSha256` 存在时标注
  「由上一版派生」。
- 无 `provenance`：显示「来源未知」，照常导入，不警告、不拦截
  （兼容旧包与裸 HTML 习惯）。
- 哈希一致：只能表述为「内容与打包时一致」，不得表述为
  「来源可信 / 作者真实」。
- **哈希不一致**（声明值与按上算法重算不符）：醒目警告
  「内容与溯源哈希不一致，可能已被篡改或改后未重新打包」，
  默认焦点放在取消；用户明确再次确认后才可继续导入，
  不得静默放行。`tools/pack-stardock --check` 对此直接报错。
- provenance 格式异常（类型错误、哈希非 64 位十六进制、时间
  非 ISO 8601 等）：忽略异常字段并提示「溯源信息格式异常」，
  不因 provenance 本身拒绝整个包；未知子字段忽略（向前兼容）。

#### 防冒充说明（哈希 ≠ 身份）

哈希只能防篡改、不能证明身份：任何人都能在 manifest 里写任意
`author`，也能改完内容后重算哈希让它「一致」。哈希的价值在于
与**可信渠道另行获得的哈希**（作者主页、官方精选页、口头指纹）
比对时，能发现中途被换包。要证明作者身份须靠签名：顶层
`signature` 为可选预留字段，v1 未定义算法；将来启用时接收方
只能在用可信渠道获得的作者公钥验签通过后，才可显示「已验证
作者」，未验签一律按「作者自称」显示。工具与 AI 不得自动填入
真实姓名、邮箱、设备标识充当 `author` / `sharedBy`，只写用户
提供或同意的显示名；分享者应知晓 `sharedBy` 会随包传播。

## 示例

```json
{
  "formatVersion": 1,
  "id": "com.example.hello",
  "name": "你好星坞",
  "version": "1.0.0",
  "author": "example",
  "description": "第一个 .stardock 示例包",
  "icon": "icon.png",
  "entry": "index.html",
  "permissions": ["lan", "storage"],
  "lan": { "supported": true, "required": false, "protocol": "stardock-lan/1" },
  "minAppVersion": "3.7",
  "themeColor": "#0B2A4A",
  "license": "MIT"
}
```

可运行示例：[examples/stardock-hello](../examples/stardock-hello)，
打包工具：[tools/pack-stardock](../tools/pack-stardock)。

## 版本兼容规则

| 情形 | 读取方（宿主）必须 | 打包方应 |
|---|---|---|
| `formatVersion=1` 普通包 | 正常导入流程 | 默认写 1，不加密 |
| `formatVersion=2` + `encryption` | 按 [package-encryption.md](package-encryption.md) 处理；不支持加密的旧宿主拒绝并提示升级，不得把密文当 HTML 运行 | 仅官方精选/加密分发场景写 2 |
| `formatVersion` 高于宿主支持 / 非整数 / 缺失 | 拒绝导入并说明原因，提示升级星坞 | 恒写整数 |
| 未知顶层字段 / 未知权限 / 未知 provenance 子字段 | 忽略并在导入确认标注（向前兼容），不得因此拒绝 | 只写本文已定义字段 |
| `lan.protocol` 整数旧式 / 字符串定版式 | 两者都接受，归一化为同一主版本 | 写 `"stardock-lan/<主版本>"` |
| `minAppVersion` 高于当前宿主 | 警告并允许用户取消；注意单值无法表达三端不同版本号，联机包优先声明 `lan.protocol` | 谨慎填写，不写则不限 |
| 同 `id` 更新包 | 展示权限变更对比，既有用户开关保留（见权限模型） | `id` 一经发布不得改名，改名即新应用 |
| 无 manifest 的普通 ZIP / 裸 HTML / 文件夹 / 粘贴 / 分享 | 弹未声明权限确认（默认限制见上「权限模型」），用户确认后才导入，运行只保留 `network` + `storage` 基线 | `.stardock` 是默认交付与官方精选上架格式，也是声明敏感权限的唯一途径 |
| `provenance` 缺失 / 格式异常 | 显示「来源未知」照常导入；异常字段忽略并提示，不拒绝整个包 | 推荐填写且必须如实 |
| 哈希不一致 | 醒目警告、默认取消、用户明确再次确认才放行，不得静默放行 | 改内容必须重新打包重算哈希 |

新增字段/权限的演进规则：只做加法（新字段可选、新权限默认拒绝），
不改变既有字段语义；破坏性变更必须升 `formatVersion` 并在本文
记录迁移路径。旧包在新宿主上必须继续可导入（加密包与
`formatVersion` 超限除外）。

## 严格校验与错误码

标准一致性校验（`tools/check-stardock-conformance.py check`）
分三层，结论三档：`valid` / `valid-with-warnings`（可导入，
有向前兼容或旧写法提示）/ `invalid`（结构性问题，必须拒绝）。
宿主导入校验至少覆盖全部 error 项；warning 项宿主可忽略或标注。

| 错误码 | 层 | 含义 |
|---|---|---|
| `SD-FMT-100`–`109` | 容器 | 非 ZIP、条目过多、符号链接、ZIP 加密条目、非法路径（绝对/穿越/反斜杠）、超限、重名条目、缺 manifest、manifest 解析失败、CRC 失败 |
| `SD-FMT-110`–`113` | 格式版本 | manifest 非对象、`formatVersion` 非法、与 `encryption` 不匹配、加密结构非法 |
| `SD-FMT-120`–`123` | 基本字段 | `name` 缺失/超长、`id` 类型/超长、`version` 类型/超长、`author`/`description`/`license` 类型/超长 |
| `SD-FMT-130`–`133` | 入口与图标 | 入口路径非法/文件不存在、图标路径非法/文件不存在、图标超 1 MB |
| `SD-FMT-140`–`142` | 权限声明 | `permissions` 非字符串数组/过多、`networkAllowlist` 条目非法、`permissionReasons` 结构/超长 |
| `SD-FMT-150`–`152` | lan 标记 | `lan` 结构/布尔类型、`required` 与 `supported` 矛盾、`protocol` 写法非法 |
| `SD-FMT-160`–`162` | 展示字段 | `themeColor` 非 `#RRGGBB`、`homepage` 非 http(s)、`minAppVersion` 类型错误 |
| `SD-FMT-170`–`171` | 哈希与签名 | `sha256` 非 64 位十六进制、`signature` 类型/超长 |
| `SD-FMT-180`–`181` | provenance | 子字段格式非法；声明哈希与规范化内容哈希不一致（含顶层与 provenance 互相矛盾） |
| `SD-FMT-190`–`199` | warning | 未知字段/权限（向前兼容）、`id` 非反域名、版本非点分数字、缺 `author`、图标非 PNG/SVG、重复声明、白名单/理由/lan 与权限声明不一致、`lan.protocol` 整数旧式等 |

字段约束速查：`name` ≤60 字符；`id` ≤128、应反域名形式；
`version` ≤32、应点分数字；`author` ≤80；`description` ≤500；
`license` ≤64；`permissions` ≤64 项、单项 ≤48 字符；
`networkAllowlist` ≤64 条、精确域名或 `*.` 单层通配；
`permissionReasons` 值 ≤200 字符；`homepage` http(s) ≤2048；
manifest ≤1 MB；条目 ≤10000；单文件 ≤256 MB；解压总量 ≤512 MB。
向量集逐条覆盖上表主要情形，运行
`tools/check-stardock-conformance.py vectors --report 报告.md`
可生成一致性报告。

## 安全

- 路径穿越（`../`、绝对路径、符号链接）一律拒绝。
- 解压总量与文件数上限沿用宿主 ZIP 导入限额；图标 ≤ 1 MB。
- 权限确认不可绕过：包确认弹窗显示全部声明权限；未声明内容弹
  未声明权限确认明示默认限制；拒绝即取消导入并清理临时文件。
  换成普通 ZIP/裸 HTML 不能绕过——敏感权限默认拒绝与未声明一致。
  权限确认不是完整沙箱（见上与 `SECURITY.md`）。
- 包内容在独立配置（单独存储）中运行，与其他配置隔离。
- `provenance` 哈希防篡改不防冒充（见上节）；未验签的作者名
  一律按自称显示，不给「可信来源」类徽标。
