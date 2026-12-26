# StarDock API 标准（v2 定版）

> Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock。本标准可自由实现，
> 实现时请注明出处「StarDock API by StarDock (xiaoyuzhou21)」。
>
> **规范状态：定版。** 本文是 `window.StarDock` 运行时接口的
> 规范性文档（v2 表面、能力协商、权限分级、错误模型、四端一致性
> 要求以本文为准）；逐方法用法与四端能力矩阵见
> [capability-api.md](capability-api.md)，包格式与权限枚举见
> [stardock-package.md](stardock-package.md)，权限审计模型见
> [permission-audit.md](permission-audit.md)。
> 一致性验证：向量集 [stardock-api-test-vectors.json](stardock-api-test-vectors.json)
> （表面清单 + 行为期望）+ `tools/check-stardock-conformance.py api`
> （与单一真源 `api/stardock-api.js` 静态比对）+
> `tools/test-stardock-conformance.py`（Node 运行时行为实测）+
> [examples/api-conformance](../examples/api-conformance)（四端真机自测页）。
> 规范用语：**必须/不得** = 一致性要求，**应** = 强烈建议，**可** = 可选。

## 表面（v2）

宿主在内容页面注入 `window.StarDock`。四端（iOS / Android / 桌面 /
PWA）共用同一套 JS 实现（`api/stardock-api.js`，同步副本进各端），
差异只在宿主适配器。v2 表面定版如下，新增能力只能做加法
（新方法/新能力键），不得改变既有签名与语义；破坏性变更必须升
`version` 并记录迁移路径。

```js
const SD = window.StarDock;
SD.available;     // true（注入成功；无宿主时 window.StarDock 不存在）
SD.version;       // 2（API 版本，数字；与 SD.apiVersion 同值）
SD.appVersion;    // 宿主应用版本字符串（与 API 版本无关，勿混用）
SD.platform;      // 'ios' | 'android' | 'desktop' | 'pwa'
SD.capabilities(); // 22 项能力键 -> 布尔，见下
```

方法清单（39 个，含嵌套对象方法；`kind` 与所需权限以向量集为准）：

| 类别 | 方法 | 所需权限 |
|---|---|---|
| 协商 | `capabilities()`（同步）、`permissionState()`、`requestPermission(perm)` | — |
| 文件/媒体 | `pickFile`、`saveFile` | `files` |
| | `pickMedia` | `photos` |
| | `takePhoto` | `camera` |
| | `recordAudio` | `microphone` |
| 位置/传感 | `getLocation`、`watchLocation(cb)`（订阅） | `location` |
| | `onMotion(cb)`、`onOrientation(cb)`（订阅） | `sensors` |
| 系统 | `haptics` / `vibrate` / `keepAwake` / `device()`（同步为主） | — |
| | `notify` | `notifications` |
| | `addShortcut`、`updateWidget`、`share`、`openExternal(url)` | —（系统确认/限频代偿） |
| | `clipboard.readText/writeText` | `clipboard` |
| 连接 | `requestBluetooth` | `bluetooth` |
| | `readNFC` / `writeNFC` | `nfc` |
| | `discoverLAN` | `lan` |
| 数据 | `db.put/get/delete/list/clear` | `storage` |
| | `secureStore.get/set/remove`（含 `secureStore.backing` 只读标注） | `secureStore` |
| | `backgroundSync.register/unregister/list/onSync(cb)` | `backgroundSync` |

说明：`saveFile` 与 `pickFile` 同属 `files` 能力/权限（四端实现
一致）；`downloads` 权限管导航下载拦截，不对应 API 方法。
`network` 权限不对应 API 方法，管页面联网与域名白名单。
旧 v1 方法（`haptics/vibrate/keepAwake/share/openExternal/device`）
签名保持不变；两处历史迁移见 capability-api.md（Android
`version` 由应用版本字符串改为数字 `2`；`keepAwake/openExternal`
由同步 boolean 改为 Promise，`await` 兼容）。

## 能力协商

- **先探测再调用**：`capabilities()` 返回 22 项能力键
  （`files photos camera microphone location sensors vibrate haptics
  keepAwake notifications shortcut widget share bluetooth nfc lan
  database secureStore backgroundSync openExternal device clipboard`），
  值恒为布尔，反映「当前平台实现 ∧ 当前有效权限集」。
- 权限被撤销后对应能力**必须立即**变 `false`，且后续调用随之拒绝；
  宿主经内部通道推送新有效集，内容页无需重载即可感知（探测时）。
- 能力为 `false` 的原因不区分（平台不支持 / 未声明 / 已撤销 /
  系统未授权），内容页不得据此推断用户意图；需要细分时用
  `permissionState()`（其结果形态见 capability-api.md，
  查不到报 `unknown`，不得编造 `granted`）。
- 宿主原生实现的能力，拒绝即拒绝，**不得**回退到 Web 标准入口
  绕过权限闸；宿主未实现时才可走 Web 回退，且仍受有效权限集约束。
- `requestPermission(perm)` 只对已声明权限触发时效确认；
  未声明/未知权限必须直接 resolve `false`，不得借此扩权。

## 权限分级

有效权限 = manifest 声明 ∩ 用户开关（见 stardock-package.md
「权限模型」；未声明内容只有 `network` + `storage` 基线）。
每项权限带授权时效档位，宿主必须按档裁决每次调用：

| 档位 | 语义 | 新授权默认 |
|---|---|---|
| `always` | 声明且开关开即放行 | `network`、`storage`、`lan`、`downloads`、`backgroundSync` |
| `session` | 本次运行首次调用需宿主确认，之后放行 | `clipboard`、`notifications`、`sensors`、`files`、`photos`、`secureStore` |
| `once` | 每次调用都需宿主确认，只放行这一次 | `camera`、`microphone`、`location`、`bluetooth`、`nfc` |

用户可在每应用权限面板改档/撤销；撤销不删数据、不改声明。
系统级权限（相机/定位等）仍叠加在宿主闸之上：宿主放行不等于
系统放行，系统拒绝同样以 `false` 呈现（见错误模型）。
`networkAllowlist` 收窄 `network` 到域名（精确或 `*.` 单层通配），
后台同步的宿主侧请求同样必须过此闸并在触发时复核。

## 错误模型

v2 的错误模型是**值式**的，不是异常式的：

- **永不抛错、永不 reject**：参数不合法、不支持、未授权、
  用户取消、超时、宿主桥失败，同步方法返回 `false`，
  异步方法 resolve `false`，订阅型方法返回 `false` 或
  空取消订阅函数且不回调。内容页只需判真值。
- **永不假装成功**：返回真值必须意味着动作真的发生或已如实
  登记（如 iOS `addShortcut` 返回 `true` = 已注册 + 引导已展示，
  语义在 capability-api.md 明示）；做不到就返回 `false`。
- 数据形态定版：文件/照片/录音以 `{name,size,type,dataUrl}`
  返回（选取上限 10 MB、保存上限 50 MB）；定位以
  `{lat,lng,accuracy,timestamp}` 返回；订阅回调参数形态见
  capability-api.md。
- `openExternal` 只接受 http(s)，其余 scheme 必须 resolve `false`。

一致性报告/宿主日志可使用下列诊断码归类失败原因（**不改变 v2
运行时表面**，内容页不依赖它们）：

| 诊断码 | 含义 |
|---|---|
| `SD-API-100`–`103` | 表面不一致：版本、能力→权限映射、方法缺失、映射引用未知权限 |
| `SD-API-200` | 能力不可用（平台不支持或宿主未实现） |
| `SD-API-201` | 权限未声明或已撤销 |
| `SD-API-202` | 时效确认被用户拒绝 / 系统权限拒绝 |
| `SD-API-203` | 用户取消（选取器/分享面板等） |
| `SD-API-204` | 参数不合法（类型/超限/scheme 不允许） |
| `SD-API-205` | 宿主桥错误或超时 |

## 四端一致性要求

1. **同一表面**：四端注入的方法集、能力键集、签名、返回形态
   必须与本文及向量集一致；平台做不到的能力以
   `capabilities()` 报 `false` + 调用返回 `false` 呈现，
   不得缺失方法、不得抛错、不得假装成功。
2. **同一权限语义**：声明∩开关、时效档位、撤销即时生效、
   未声明内容基线，四端一致（细则 permission-audit.md）。
3. **如实标注后端**：`secureStore.backing` 必须如实
   （`keychain` / `keystore` / `os-safe-storage` / `webcrypto`）；
   系统钥匙串不可用时桌面必须拒绝写入，不得明文落盘冒充加密。
   小组件/快捷方式/NFC 等部分实现的能力，`capabilities()`
   必须按真实可用性报告（矩阵见 capability-api.md），
   签名/entitlement 不满足时报 `false`。
4. **配置隔离**：`db` / `secureStore` / 后台同步注册按配置
   命名空间隔离，跨配置不可见；撤销权限不删数据。
5. **后台语义**：系统唤醒的是宿主不是页面 JS；事件排队，
   `onSync` 订阅时先拉排队、后收实时；周期是下限不是承诺。
6. **同步纪律**：`api/stardock-api.js` 是单一真源，各端副本由
   `tools/sync-stardock-api.py` 同步并以哈希校验；改表面必须
   同步更新向量集与本文，跑 `check-stardock-conformance.py api`
   与运行时行为测试全过才算完成。

## English summary

StarDock API v2 is the finalized `window.StarDock` surface shared by
iOS, Android, desktop and the PWA from one JS source
(`api/stardock-api.js`) with per-host adapters. Probe first with
`capabilities()` (22 boolean keys reflecting platform support and the
effective permission set; revocation takes effect immediately).
Effective permissions are declared ∩ user toggles, with
`always`/`session`/`once` authorization tiers. The error model is
value-based: nothing throws or rejects — unsupported, undeclared,
revoked, cancelled or invalid all return/resolve `false`, and a truthy
result must mean the action really happened or was honestly
registered. All four hosts must expose the same 39-method surface and
permission semantics, honestly reporting unavailable capabilities as
`false` (including truthful `secureStore.backing`). Conformance:
[stardock-api-test-vectors.json](stardock-api-test-vectors.json),
`tools/check-stardock-conformance.py api`, and the on-device self-test
in [examples/api-conformance](../examples/api-conformance).
