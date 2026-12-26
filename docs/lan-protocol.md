# 星坞 StarDock 局域网联机协议 v1 + v2 能力增补（caps 协商，向后兼容）

> ⚠️ **试验性功能（Experimental）**：仅限同一局域网（同一 Wi-Fi）内使用，不暴露公网、不经任何云服务器。v2 起经 caps 协商可加密（§12：扫码已验证 / 手动码未验证 / 旧端明文分级）；未协商加密时仍为**明文**，请勿传输敏感数据。iOS、Android 与电脑版共用本协议。
>
> English version: [lan-protocol.en.md](lan-protocol.en.md)（两文件参数表必须一致，改一处改两处）
>
> 本文件是 LAN 协议的**唯一规范**。`docs/lan/` 下的调研/研讨/设计稿为**非规范**探索稿，与本文件冲突时以本文件为准。
> 机器可读测试向量：[lan-test-vectors.json](lan-test-vectors.json)（v2.1.0，107 条）；互通一致性检查：`node tools/lan-conformance.js`（§13）。
>
> **定版状态**：wire `v=1` + caps 增补为现行定版（`stardock-lan/1`）。新能力一律走新 cap 只增不改义；破坏性变更升 `v` 并回 `bad_version`。本文件与英文版参数表、错误码表、§13 必须同步。

## 0. 规范性语言与版本化

- **MUST（必须）**：影响互通或安全的参数与字段，三端实现不得偏离。
- **SHOULD（应）**：默认照做，偏离须记录理由。**MAY（可）**：可选。
- 三个版本号各管一件事：
  - 协议大版本 `v`（整数，TXT `v` + `hello.v` + `welcome.v`）：破坏性变更才升；不兼容时回 `bad_version`，不静默错乱。
  - 能力集 `caps`（v1.1 新增，`hello.caps[]` / `welcome.caps[]`）：可选功能，只增不改，双方取交集，未知 cap 忽略。现行 cap 全集（10 个）：`resume`、`clock`、`sync-hook`、`bye-reason`（v1.1）+ `enc`、`replay-log`、`chunk`（v2，§12）+ `approve`、`roles`（社交增补，§12.8）+ `device-proof`（设备身份证明，§12.9）。其中 `clock` 为**可选宣告**：宣告表示支持以 `ping/pong ts` 做时钟估算；未宣告不豁免 §5.3 的 `ts` 回显义务，也不影响互通（现行 Android/iOS 未宣告、桌面宣告，属已登记差异，§13.3）。其余 9 个 cap 现行三端均宣告。
  - 应用版本 `app`（v1.1 新增，`hello.app{platform,version}`）：仅排障，不参与协商判定。
- 字段只增不删不改义；删字段/改义 = 升 `v`。功能增补走 caps，永不靠偷偷改字段。
- 未知 `t`、未知字段：忽略，不回错误、不断线（向前兼容）。

## 1. 总览

- **发现**：mDNS / DNS-SD（iOS Bonjour、Android NSD、桌面 mDNS），服务类型 `_stardock._tcp`。
- **传输**：TCP 长连接，UTF-8，newline-delimited JSON（每行一个完整 JSON 对象，以 `\n` 结尾）。
- **拓扑**：星型。建房者为**主机（host）**，其余为**加入者（peer）**；所有消息经主机中继，加入者之间不直连。房主离开 = 房间解散（无房主迁移）。
- **信任**：4 位数字配对码，主机显示、加入者输入确认。未经验证的连接不进入房间。
- **应用层**：HTML 页面通过 JS API `window.StarDockLAN`（§6）收发任意 JSON；原生层负责发现、连接、握手、心跳、重连与中继，页面不接触 socket。

## 2. 参数总表（MUST，单一事实源）

三端常量必须与本表一致；向量认证以本表为准。

| 参数 | 标准值 |
|---|---|
| 单行上限 | 256KB = 262144 字节（不含换行，字节计） |
| 无换行缓冲上限 | 512KB，超过断开连接 |
| hello 时限 | 5s 绝对时限（连接建立起算，滴漏字节不重置） |
| ping 间隔 / 判死 | 10s / 30s 无任何入站数据 |
| 房间上限 | 16 人（含房主，含 away 保留席位） |
| 配对码限流 | 同来源连续失败 5 次 → 冷却 30s（冷却期内 `rate_limited`） |
| 应用消息限流 | 300 条/s/连接，令牌桶突发 600，超限丢弃不断线 |
| 非法 JSON 行 | 连续 10 行 → 断开 |
| 超限行 | 连续 3 行 → 断开（单行超限先丢弃计数） |
| 写背压 | 单连接写积压 >4MB → 断开该成员 |
| 连接上限 | 主机总连接 32，未认证（hello 前）连接 16 |
| 名字 / 房间名截断 | 32 / 48 字符（清洗控制字符） |
| hello.id | 非空、≤64 字符、不得等于房主 id |
| resume 席位保留 | 90s（`peers` 标注 `away:true`） |
| 自动重连 | 退避 1/2/4/8/15s（末值重复），总窗口 120s |
| 重连 send 排队 | ≤100 条，溢出 `send_queue_full` error 事件 |
| 单次加入尝试时限 | 5s |
| approve 申请限流 | 同来源 5 次/分钟、全房 60 次/分钟（先计数后判定，未开启/拉黑/熟设备同样占额）；同时待批 ≤8；批准等待 30s（§12.8） |
| device-proof 证明时限 | enc-hello 后 10s 内收到合法 enc-ack+deviceProof，否则断开（§12.9） |
| 观战/大屏名额 | 独立 +32（不占 16 人玩家席位，§12.8） |
| 拉黑 IP 临时封禁 | MAY：拉黑时同 IP 临时封禁，推荐 10 分钟（防换 id/换钥匙绕过；现行桌面实现） |

## 3. 服务发现与手动加入

主机建房后宣告 mDNS 服务：

| 项 | 值 |
|---|---|
| 服务类型 | `_stardock._tcp`（域 `local.`） |
| 实例名 | `StarDock-<短id>`（冲突时按 mDNS 规则自动改名） |
| 端口 | 主机 TCP 监听端口（以 SRV 记录为准） |
| TXT 记录 | `v=1`、`room=<房间名>`、`host=<主机设备名>`、`caps=resume,clock,sync-hook,bye-reason,enc,replay-log,chunk,approve,roles,device-proof`（可选；v2 端宣告全集） |

规则（MUST）：

- TXT 只放展示与版本信息，**绝不放配对码、resumeToken、设备 id 全量或任何秘密**。发现 ≠ 信任。
- TXT `v` 不兼容的房间**显示但标注「需升级」**（`compatible:false`、`needsUpgrade:true`），不得静默过滤；不可点选加入。
- 主机退出/关闭联机时注销 mDNS（goodbye）；已连接的以 TCP 断开为准。
- 平台要点：iOS Info.plist 须含 `NSLocalNetworkUsageDescription` 与 `NSBonjourServices`（含 `_stardock._tcp`）；Android 注意旧系统 `MulticastLock`；桌面注意防火墙与 Windows 网络类型。
- 组播被拦截（AP 隔离/访客网络）时发现会失败，UI 须给出排障提示，并提供**手动 IP:端口加入**兜底（握手语义不变）。
- 手动加入 MUST 做私网校验：只允许回环、私网（10/8、172.16/12、192.168/16）、链路本地（169.254/16、fe80::/10）、唯一本地 IPv6（fc00::/7）与 `.local` 名字；公网地址与普通域名本地拒绝，错误码 `not_lan`，不发起连接。

## 4. 传输层与握手

### 4.1 传输层

- TCP，UTF-8，每行一个 JSON 对象，以 `\n`（0x0A）分隔；容忍任意分片/粘包与 CRLF；空行忽略。
- 单行上限与超限/非法行处理见参数总表。发送方不得把一个 JSON 拆到多行。
- SHOULD 开启 `TCP_NODELAY`。

### 4.2 配对码

- 主机生成 4 位数字配对码（`0000`–`9999`，保留前导零），UI 醒目显示；加入者在自己设备上输入。
- 主机 MUST：同来源失败限流（参数总表）、常量时间比较、配对码不进 TXT/日志/广播、关房即失效、重新建房生成新码。
- 二维码配对见 §12.2/§12.3（扫码秘密入 HKDF，`auth:"qr"` 已验证分级）。

### 4.3 首包与回应（schema）

加入者首包（且只能是首包，握手前非 `hello` 直接断开）：

```json
{"t":"hello","v":1,"code":"1234","name":"设备名","id":"uuid",
 "caps":["resume","clock","sync-hook","bye-reason"],
 "app":{"platform":"desktop","version":"1.0.1"},
 "resumeToken":"<可选，v1.1 重连时携带>"}
```

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `t` | string | MUST | 固定 `"hello"` |
| `v` | int | MUST | 协议版本，v1 为 `1`；不兼容回 `bad_version` |
| `code` | string | MUST* | 4 位配对码；*有效 resumeToken 恢复时可为空 |
| `name` | string | SHOULD | 设备名，主机清洗截断 32 字符 |
| `id` | string | MUST | 设备 id，同一设备重连不变；拒空/>64/等于房主 id（`bad_hello`） |
| `caps` | string[] | MAY | v1.1 能力集 |
| `app` | object | MAY | `{platform,version}`，仅排障 |
| `resumeToken` | string | MAY | v1.1 免码恢复凭据（仅内存保存，不落盘、不进日志） |

主机回应其一：

```json
{"t":"welcome","v":1,"id":"<加入者id>","room":"房间名",
 "peers":[{"id":"...","name":"...","host":true,"away":false}],
 "host":{"id":"...","name":"..."},
 "caps":["resume","clock","sync-hook","bye-reason"],
 "resumeToken":"<协商到 resume 时下发>","resumed":true}
{"t":"reject","reason":"bad_code"}
```

| 字段 | 必填 | 说明 |
|---|---|---|
| `welcome.v` | MUST | 固定 `1`（缺失会被部分加入端拒绝，属断裂缺陷） |
| `welcome.id` | MUST | 加入者本人 id |
| `welcome.room` | MUST | 房间名（截断 48） |
| `welcome.peers` | MUST | 全部成员含房主与本人；每项 MUST 含 `id/name/host`，SHOULD 含 `away`；恰一个 `host:true` |
| `welcome.host` | SHOULD | `{id,name}` 房主信息 |
| `welcome.caps` | MAY | 协商交集（v1.1） |
| `welcome.resumeToken` | MAY | 协商到 `resume` 时下发，每次 welcome 轮换 |
| `welcome.resumed` | MAY | 本次为 resume 恢复时为 `true` |
| `reject.reason` | MUST | 错误码表（§8）；收到后主机关闭连接 |

- 同一 `id` 重复连接：主机以新连接替换旧连接（旧连接收到 `bye` reason `replaced` 后关闭，避免旧端自动重连互踢），成员不重复，广播一次 `peers`。
- 人数已满（含 away 席位）回 `room_full`；已有席位重连/恢复不占新名额。

### 4.4 caps 与 resume（v1.1，向后兼容）

- 旧端（无 caps）与新端互通：旧端忽略 `caps/resumeToken/away/fromName/ts/reason` 等新字段；新房主对旧加入者不下发 resumeToken，旧加入者断线席位立即释放。
- 新加入者意外断线：房主保留席位 90s，`peers` 标注 `away:true`，定向给 away 成员的消息丢弃；90s 内带有效 `resumeToken` 的 hello 免码恢复（`resumed:true`），过期席位释放并广播 `peers`。
- 加入端自动重连：退避与总窗口见参数总表；期间 JS 状态 `reconnecting`（§6），`send` 有界排队；明确拒绝（`bad_code/bad_version/room_full/bad_hello/not_lan`）停止重试，`rate_limited` 与网络错误继续退避；收到房主 `bye` 不重连。
- resumeToken 是房间内恢复凭据：只存内存、不进 TXT/日志/广播，关房即失效。
  每次 `welcome` 轮换新 token，旧 token 立即失效；仅 away 保留席位可凭
  token 免码恢复，在线成员不得被 token 顶替（须走正常认证）。

## 5. 消息

### 5.1 应用消息 `msg`

```json
{"t":"msg","data":<任意JSON>}
{"t":"msg","data":<任意JSON>,"to":"<peerId>"}
{"t":"msg","data":{...},"from":"<senderId>","fromName":"<senderName>","to":"<peerId>"}
```

- 无 `to` 广播：主机转发给除发送者外全部在线成员；主机发出时发给全部在线加入者。发送者本地不回显。
- 有 `to` 定向：只给该成员；目标不存在或 away 时丢弃，不报错不断线。
- 定向给自己（`to` = 发送者 id）：**本地回送**一份（带 `to/from/fromName`），其他成员不收；JS API `send(data, selfId)` 同样本地回送并返回 `true`。
- 主机转发 MUST 以连接真实身份覆盖 `from` 与 `fromName`，加入者不得伪造；主机自身消息 `from` 为主机 id。
- 应用消息限流见参数总表（令牌桶，超限丢弃）。

### 5.2 成员列表 `peers`

```json
{"t":"peers","peers":[{"id":"...","name":"设备名","host":true,"away":false}]}
```

主机在加入、离开、掉线（away）、恢复、席位过期、重连替换时向全部在线成员广播**全量**列表。顺序不保证，UI 自行排序（建议房主置顶、away 标注「暂时离开」）。

### 5.3 心跳 `ping` / `pong`

```json
{"t":"ping","ts":1730000000000}
{"t":"pong","ts":1730000000000}
```

- 任一端可发 `ping`，对方 MUST 回 `pong`；`ping` SHOULD 带毫秒时间戳 `ts`，`pong` MUST 回显同一 `ts`（供 RTT/时钟同步估算）。
- 间隔与判死见参数总表（10s / 30s 无入站）。房主判死成员转 away/移除；加入端判死房主进入自动重连并派发 `host_timeout` error 事件。

### 5.4 离开 `bye`

```json
{"t":"bye","reason":"host_left"}
```

- 主动离开/关房前尽量发 `bye` 再关闭。`reason` 取值：`host_left`（房主解散）、`left`（成员主动离开）、`replaced`（同 id 新连接替换）、`kicked`（被房主移除，预留）。
- 成员 `bye`：房主立即释放席位（不保留 resume）并广播 `peers`。房主 `bye`：房间解散，加入端明确提示、状态回未连接、**不自动重连**。
- 未收到 `bye` 的断开按掉线处理（away/重连流程）。

### 5.5 未知与非法消息

未知 `t` 忽略；非法 JSON/超限行按参数总表计数断开；握手前非 `hello` 直接断开。

## 6. JS API 契约（`window.StarDockLAN`，规范）

```js
window.StarDockLAN = {
  available: true,       // 布尔：当前 App 是否提供局域网联机能力
  send(data, to),        // 返回 bool；省略 to = 广播；to=peerId 定向；to=selfId 本地回送
  broadcast(data),       // 返回 bool
  onMessage(cb),         // cb({data, from, fromName, to?})，仅应用消息；返回取消订阅函数
  peers(),               // [{id, name, host, away}]（含自己；未连接为空数组）
  state()                // 状态对象（见下）
};
window.addEventListener('stardock-lan', (e) => {
  // e.detail: {kind:'message', data, from, fromName, to?}
  //           {kind:'peers', peers:[...]}
  //           {kind:'state', state:{...}}
  //           {kind:'error', reason:'...'}
  //           {kind:'sync', syncKind:'peer-joined'|'peer-resumed'|'peer-away'|'peer-left'|'reconnected', peer?, peers, reason?}
});
```

`state()` 规范形状（MUST，任何桥实现偏离即缺陷）：

```json
{"connected":true,"role":"host","state":"hosting","reconnecting":false,
 "room":"房间名","selfId":"...","peerCount":3}
```

| 字段 | 说明 |
|---|---|
| `connected` | boolean；在房间会话中为 `true`（含 reconnecting，席位保留、send 排队） |
| `role` | `'host' \| 'peer' \| 'none'` |
| `state` | `'idle' \| 'joining' \| 'hosting' \| 'connected' \| 'reconnecting'` |
| `reconnecting` | boolean，自动重连中 |
| `room` | 房间名或 `null` |
| `selfId` | 本机设备 id |
| `peerCount` | 成员数（含 away 席位） |

状态机：`idle → joining → connected ⇄ reconnecting → idle`；`idle → hosting → idle`。房主 `bye`/明确拒绝/重连窗口耗尽回 `idle` 并派发对应 `error` 事件。

约定（MUST）：

- `available === false` 或 API 不存在时页面必须明确提示，不得静默失败（示例已示范）。
- `send` 数据须可 JSON 序列化且单行 ≤256KB（字节计）；未连接/超限/不可序列化/队列满时返回 `false` 并派发 `kind:'error'`，不静默丢弃。
- `onMessage` 与 `kind:'message'` 是同一批应用消息，不含协议内部消息；成员/状态经 `peers()/state()` 或 `kind:'peers'/'state'` 事件。
- `kind:'sync'` 是状态同步钩子：房主页面收到 `peer-joined/peer-resumed` 应向该成员定向发 snapshot；加入端收到 `reconnected` 可向房主请求补发。
- 建房/加入/输码由 App 原生 UI 完成，不在 JS API 内；页面不接触 socket、IP、配对码、resumeToken。

## 7. 状态同步四模式（应用层官方约定）

原生协议只保证消息经房主中继；对局一致性用以下模式（示例为参考实现）：

1. **房主权威**：判定/计分/轮次只由房主页面裁定并广播结果，成员只发意图。
2. **Snapshot 同步**：新成员加入或重连恢复后（`sync` 钩子触发）向房主请求/由房主定向发全量状态；超 256KB 分片定向发送（带应用层 `part/total`）。
3. **增量事件 + 序号**：高频增量（笔迹、位置）批量打包（≤40ms 一包）、带应用层 `seq`，接收端容忍乱序、丢弃过期。
4. **时钟同步**：用 `ping/pong` 的 `ts` 估算偏移（取最小 RTT 样本）；同步开始等调度用「房主时钟的未来时刻」下发，各端本地换算执行，不用「收到即开始」。

## 8. 错误码表

`reject.reason`、`bye.reason`、JS `error` 事件共用；新增只增不改义。分两类：**线缆码**（`reject`/`bye`/`pending`/`error` 帧在连接上传输，三端 MUST 一致、不得自创）与**本地码**（仅本机 JS `error` 事件/UI，如 `enc_replay`、`host_timeout`，各端 MAY 增补本地码，但不得冒充线缆码发给对端）。未知线缆码：加入端按加入失败处理并提示升级/重试，不断言具体语义。

| 错误码 | 场景 | 用户文案方向 | 下一步 |
|---|---|---|---|
| `bad_code` | 配对码错 | 配对码不对，再看一眼房主屏幕 | 重输 |
| `rate_limited` | 失败冷却中 | 尝试太多次，稍等半分钟 | 等待 |
| `bad_version` | 协议不兼容 | 对方版本较新/旧，请升级星坞 | 升级 |
| `room_full` | 人数已满 | 房间已满（16 人） | 等人离开 |
| `bad_hello` | 握手非法 | 连接异常，请重试 | 重连 |
| `host_left` | 房主解散 | 房主已关闭房间 | 回列表 |
| `host_timeout` | 心跳判死房主 | 与房主连接已断开，正在重连 | 自动重连 |
| `reconnecting` | 进入自动重连 | 连接中断，正在自动重连 | 等待/离开 |
| `disconnected` | 重连窗口耗尽 | 连接已断开 | 手动重连 |
| `replaced` | 同 id 新连接替换 | 已在其他窗口/设备加入 | 回列表 |
| `not_lan` | 目标非局域网 | 只能加入同一局域网的房间 | 检查 Wi-Fi |
| `message_too_large` | 发送超限 | 内容太大，未能发送 | 应用层分片 |
| `not_serializable` | 数据不可序列化 | 内容无法发送 | 检查数据 |
| `not_connected` | 未进房发送 | 还没加入房间 | 建房/加入 |
| `send_queue_full` | 重连排队溢出 | 重连中发送过多 | 等恢复后重发 |
| `kicked` | 被房主移除（预留） | 你已被房主移出房间 | 回列表 |
| `enc_required` | 房主仅加密、加入端无 enc（§12.3） | 该房间仅允许加密加入，请升级星坞 | 升级 |
| `bad_enc` | enc 握手字段畸形（§12.2） | 加密握手失败，请重试 | 重连 |
| `enc_replay` | enc 重放帧被丢弃（§12.2，本地码） | —（内部事件） | 无需处理 |
| `approve_disabled` | 房主未开启附近申请（§12.8） | 房主未开启附近加入，请输配对码 | 输码/扫码 |
| `awaiting_approval` | `pending` 帧：等待房主批准（§12.8） | 已发送申请，等待房主批准 | 等待 |
| `approval_denied` | 房主拒绝申请（§12.8） | 房主拒绝了加入申请 | 输码/扫码 |
| `approval_timeout` | 30s 未决（§12.8） | 房主未及时批准 | 重试/输码 |
| `approval_pending` | 同 id 已有待批申请（§12.8） | 申请已发送，请勿重复 | 等待 |
| `id_in_use` | approve 的 id 已是在线成员（§12.8） | 该设备已在房间中 | 检查其他窗口 |
| `blocked` | 设备已被房主拉黑（§12.8/§12.9，全路径生效） | 你已被房主拉黑 | 联系房主 |
| `role_readonly` | spectator/display 发 msg 被拒（§12.8，`error` 帧） | 观战/大屏为只读 | 申请改角色 |

## 9. 安全设计

1. **仅局域网**：不做端口映射、不连公网、不经服务器；手动加入私网校验（§3）。文档与 UI 不得暗示可跨网使用。
2. **加密分级边界**：协商到 `enc` 的连接握手后加密（§12）；`qr` 已验证、`code/none` 未验证（防被动窃听、防不了主动中间人）、无 enc 明文。UI MUST 按 §12.3 分级标注；明文时醒目标注「试验性 · 局域网明文传输，请勿发送敏感信息」，未验证不得描述为已验证/安全。
3. **配对码与 resumeToken**：见 §4.2/§4.4；限流、常量时间比较、不进 TXT/日志、关房失效。
4. **身份不可伪造（房间内）**：`from/fromName` 由房主按连接覆盖；`name` 仅展示、清洗截断，不得当身份凭据；`hello.id` 校验防冒充房主。
5. **资源上限**：参数总表全部上限（行长、人数、连接数、限流、背压）MUST 实现，防坏客户端拖垮房主与房间；慢成员背压断开不得阻塞房主 UI/中继其他成员。
6. **页面隔离**：JS API 只暴露消息与成员/状态；页面数据按不可信 JSON 处理（渲染转义，防 XSS 借联机注入）。
7. **权限最小化**：只申请本地网络权限（及 Android 旧系统组播所需权限）。

## 10. 兼容矩阵

目标：三端 9 格全互通，且每格有自动化证据（向量 + 跨端冒烟）；发版时更新本表与 CHANGELOG。未做跨端实测的版本必须明示，不得默认宣称互通。

| 房主＼加入者 | iOS | Android | 桌面 |
|---|---|---|---|
| **iOS** | 向量+冒烟待齐 | 向量+冒烟待齐 | 向量+冒烟待齐 |
| **Android** | 向量+冒烟待齐 | 向量+冒烟待齐 | 向量+冒烟待齐 |
| **桌面** | 向量 ✓（桌面侧） | 向量 ✓（桌面侧，welcome.v 已补） | 向量 ✓ |

协议版本轴：v1/v1.1/v2 任意组合 MUST 互通（wire `v=1` 不变、caps 交集、旧端忽略新字段；encOnly 房主对明文加入者回 `enc_required`，§12.7）；未来破坏性升版回 `bad_version`，发现列表标注需升级。

`.stardock` 包衔接：`lan.protocol` 统一为字符串 `"stardock-lan/1"`；联机包作者应省略单值 `minAppVersion`（无法表达三端不同版本号）、只声明 `lan.protocol`，直至包规范支持按平台对象。

## 11. 版本演进与变更日志

- v2 已落地为 caps 增补（§12）：P256-AES256GCM 加密 + 扫码秘密验证、replay-log 补发、chunk 分片、DevPush 断点续传。后续预留：手动码指纹确认（PAKE 评估）、房主迁移评估；分级诚实标注不变。

| 日期 | 变更 | 兼容影响 |
|---|---|---|
| 2026-12-25 | v1 定版：mDNS 发现 + TCP NDJSON 星型中继 + 4 位配对码 + JS API | — |
| 2026-12-25 | v1 收敛：参数总表 MUST 化；`welcome` 补 `v/id/host`、`peers[]` 补 `host/away`、`msg` 补 `fromName`；`hello.id` 校验；定向给自己本地回送；心跳统一 10s/30s 且 `ping ts/pong` 回显；配对码冷却回 `rate_limited`；应用消息限流统一 300/s 令牌桶突发 600；手动加入私网校验 `not_lan`；发现不兼容版本标注需升级 | 不升版，旧端忽略新字段 |
| 2026-12-25 | v2 能力增补（§12）：caps `enc/replay-log/chunk`；ECDH P-256 + HKDF-SHA256 + AES-256-GCM enc 帧（counter 防重放）；扫码秘密已验证 / 手动码未验证 / 明文三级 + 房主仅加密 `enc_required`；房主 seq 环形日志补发与 `need_snapshot`；传输层 chunk 分片（≤8MB）；DevPush 分片位图/offset 断点续传 + HTTP Range；固定测试向量入 `lan-test-vectors.json` v2 组 | 向后兼容 v1（wire `v=1`，caps 交集） |
| 2026-12-26 | 协议定版：cap 全集与 `clock` 可选宣告口径、approve/device-proof/roles 参数入总表、线缆码/本地码分界与新错误码（approve_*/approval_*/id_in_use/blocked/role_readonly）、enc counter 边界语义、chunk 并发重组 ≤4/连接（修正旧 ≤8 表述，与三端实现一致）、§13 互通一致性与认证 + `tools/lan-conformance.js`、向量 v2.1.0（107 条，新增 device-proof/approve-roles/resume-replay 组） | 不升版，wire 与语义不变，仅规范收敛 |
| 2026-12-25 | v1.1 增补：`caps/app` 协商、resumeToken + 90s away 席位、加入端自动重连（退避 1/2/4/8/15s、窗口 120s、send 排队 ≤100）、`state:'reconnecting'`、sync 钩子事件、`bye reason`、错误码表、状态同步四模式、测试向量入仓 | 向后兼容 v1（caps 交集） |

## 12. v2 能力增补（enc / replay-log / chunk，caps 协商）

> v2 不是新的 wire 大版本：`v` 仍为 `1`，三项能力经 `caps` 交集协商（§0/§4.4），
> 旧端忽略未知 cap 与字段、继续明文 v1 互通。房主可开启「仅加密」（encOnly）
> 拒绝明文加入。首次实现于 iOS 3.10.0 / Android 1.8.0 / 桌面 1.3.0（v3.10.0，历史版本，非当前）；当前版本以仓库根 `version.json` 为准。

### 12.1 caps 与参数（MUST）

现行 cap 全集见 §0（10 个，含 §12.8 `approve`/`roles` 与 §12.9
`device-proof`；`clock` 可选宣告）。TXT `caps` 同步宣告本端支持集
（仍绝不放秘密）。

| 参数 | 标准值 |
|---|---|
| 加密套件 | `P256-AES256GCM`（唯一；suites 不含它 = 按无 enc 处理） |
| 临时密钥 | ECDH P-256，每连接全新；公钥未压缩 65B（`0x04‖X‖Y`）base64 |
| 握手 nonce | 每端随机 16B，base64 |
| 密钥派生 | HKDF-SHA256，`ikm=ECDH shared(32B X 坐标)‖psk`，`salt=clientNonce‖hostNonce`，`info="stardock-lan-v2/c2h"` / `"stardock-lan-v2/h2c"`，L=32 |
| 帧加密 | AES-256-GCM，AAD=`"stardock-lan-v2"`，tag 16B |
| GCM nonce | 4 零字节 ‖ counter 大端 8 字节；双向 counter 独立、自 1 单调递增 |
| 扫码秘密 psk | 128-bit（16B），二维码 `stardock://join?…&s=<base64url 16B>`；仅 `auth:"qr"` 时入 ikm，其余为空 |
| enc 解密失败 | 连续 3 次断开；重放帧（counter 未递增）只丢弃不断开 |
| replay 日志 | 房主环形日志 ≤500 条且 ≤2MB（按帧 JSON 计），至少保留最新一条 |
| chunk 分片 | 每片内层 ≤96KB（base64 后约 128KB，加密后仍 <256KB 行限）；重组后 ≤8MB；单帧 ≤128 片；并发重组 ≤4/连接；全连接共享重组字节预算 32MB；未完成 30s 清理 |
| DevPush 续传分片 | 默认 64KB（`chunkSize` 协商） |

### 12.2 enc 握手与 enc 帧

加入者在 `hello` 中携带（`caps` 含 `enc` 时）：

```json
{"t":"hello","v":1,"code":"1234","id":"uuid",
 "caps":["resume","clock","sync-hook","bye-reason","enc","replay-log","chunk"],
 "enc":{"suites":["P256-AES256GCM"],"eph":"<base64 65B>","nonce":"<base64 16B>","auth":"qr"}}
```

- 房主接受加密时先回明文 `{"t":"enc-hello","enc":{同结构，auth 回显协商结果}}`，
  此后该连接**全部帧（含 `welcome`）**走 enc 帧；加入端解开 `welcome` 即证明
  房主持有扫码秘密。移动端加入者 MAY 回密封的 `{"t":"enc-ack"}` 向房主证明
  持有秘密；房主收到首个合法 enc 帧（或 enc-ack）后标记该成员已验证。
  不认识 `enc-ack` 的端按未知 `t` 忽略（§5.5）。
- enc 帧：`{"t":"enc","n":<counter>,"d":"<base64(nonce12‖ciphertext‖tag16)>"}`，
  明文为内层帧 JSON 的 UTF-8 字节。接收端以 counter 严格递增防重放，
  nonce 取自 `d` 前 12B 且 MUST 等于 `encNonce(n)`（改号重放解密前拒绝）。
  counter 自 1 起；`n=0`/非安全整数丢弃；允许跳号（丢帧不锁死），
  `n ≤ 已收最大` 按重放丢弃；recvCounter 只在 AEAD 校验成功后推进
  （伪造高 counter 不得锁死会话）。已协商 enc 的连接上收到明文帧一律
  丢弃（降级注入防护），不投递、不回错误。
- `hello` 本身仍为明文（配对码/resumeToken 暴露面与 v1 相同）；加密保护的是
  握手之后的内容。`enc` 字段畸形（eph 非 65B/首字节非 `0x04`、nonce 非 16B、
  auth 非法）房主回 `reject bad_enc`，加入端加入失败——**绝不静默降明文**。
  suites 不含 `P256-AES256GCM` 按无 enc 能力处理（明文或 encOnly 拒绝）。

### 12.3 信任分级（UI MUST 如实标注）

| `auth` | 加入方式 | psk | 分级 |
|---|---|---|---|
| `qr` | 扫码（二维码含 128-bit 秘密） | 有 | **加密 · 已验证**（防同网窃听与中间人） |
| `code` | 手动输入 4 位配对码 | 无 | **加密 · 未验证**（防被动窃听；主动中间人可冒充，未做指纹确认） |
| `none` | 无凭据（resume 等） | 无 | 加密 · 未验证 |
| 无 enc | 旧端/不支持 | — | **明文**（`peers[].enc:"plain"`） |

- `peers[]` 每项带 `enc:"qr"|"code"|"none"|"plain"` 与 `encVerified` 布尔；
  旧房主不下发时不带字段，UI 按会话级 `encMode` 标注。`state()` 增
  `encMode`（加入端 `qr|code|none|plain`，房主 `mixed` 逐成员看 `peers[].enc`）、
  `encVerified`、`encOnly`。
- **仅加密（encOnly）**：房主开启后，无 enc 能力的明文加入回
  `reject enc_required`；已在房的明文成员不受影响（建议建房时开启）。
- 不得把 `code/none` 标注为「已验证/安全」；明文成员存在时房间整体不得
  标注为加密房间。

### 12.4 replay-log：seq 补发与 need_snapshot

- 房主为每条广播/定向应用消息分配全局单调 `seq`（自 1），帧带 `seq` 入环形
  日志（上限见 §12.1，超限从最旧淘汰）。定向给房主/不存在目标的消息 seq 照常消耗。
- 协商到 `replay-log` 时 `welcome` 带 `seq`（房主当前最大 seq）；首次加入对齐
  该基线、不补历史。加入端按 `seq` 去重（`seq ≤ 已收最大` 丢弃），JS
  `message` 事件带 `seq` 与 `replay` 标记。
- 重连/恢复时 `hello` 带 `lastSeq`（已收最大 seq）：缺口全在日志内则房主按
  seq 升序补发受众含该成员的条目（帧带 `replay:true`）；缺口超出日志（或
  `lastSeq` 大于房主当前 seq，如房主重启）回
  `{"t":"need_snapshot","seq":<房主当前 seq>}` 并触发 `sync` 钩子
  （`kind:'need-snapshot'`），房主页面据此定向发全量 snapshot（可走 chunk）。

### 12.5 chunk：传输层分片

超单行上限（256KB）的内层帧在传输层分片（应用层无需再手动 `part/total`）：

```json
{"t":"chunk","id":"<同连接唯一>","idx":0,"total":3,"data":"<base64 内层字节切片>"}
```

- `data` 为内层帧 JSON UTF-8 字节切片的 base64；接收端集齐后重组并按内层帧
  处理。重复 `idx` 忽略；发送方 MUST NOT 产生同 `idx` 内容不同的冲突重复片，
  接收方对冲突重复片忽略该片或丢弃整个重组均合规（不得拼出混合内容）；
  `total` 不一致、总量超 8MB、单片异常大直接丢弃该重组。
- 仅对协商到 `chunk` 的连接分片；对端无 chunk 能力时超限帧按 v1 规则处理
  （发送失败派发 `message_too_large`，不静默截断）。chunk 帧本身在 enc
  连接上同样被密封（先分片、后加密）。

### 12.6 DevPush 断点续传

- 发送端 `dev-push` 头增 `caps:["chunk-resume"]`、`chunkSize`（默认 64KB）、
  `chunkCount`。接收端存有同 `sha256` 的部分数据时，`accept` 回
  `have:"<base64 位图>"`（bit i = 第 i 片已收，字节 `i>>3`、位 `i&7`、LSB 优先），
  发送端只补发缺片，帧式传输：`[4B 大端 idx][4B 大端 len][数据]`，
  结束帧 `idx=0xFFFFFFFF,len=0`；移动接收端亦可按已收偏移（offset）续传，
  部分文件按 sha256 缓存、校验后复用。
- `accept` 无 `have` = 旧接收端，走 legacy 整包原始字节流（向后兼容）。
  发送端自动重试时接收端按 sha256 回已有进度，即断点续传；完整性仍以
  全包 sha256 校验为准，续传不降低校验。
- 扫码一次性 HTTP 下载支持单区间 `Range: bytes=start-end|start-|-suffix`，
  回 `206` + `Content-Range`（越界 `416`），响应带 `Accept-Ranges: bytes`；
  客户端中断不作废链接，完整下完或 TTL 到期才失效。

### 12.7 兼容策略

- wire `v=1` 不变：v2 房主 × v1 加入者 = 明文 v1（或 encOnly 时
  `enc_required` 明确拒绝）；v1 房主 × v2 加入者 = 房主忽略 `enc/lastSeq`
  等新字段、明文互通，加入端 UI 标注明文；v2 × v2 按 caps 交集逐项启用。
- 未来破坏性变更仍升 `v` 并回 `bad_version`（§0）；v2 能力只增不改义，
  新套件经 `suites` 列表协商。
- 诚实边界：`hello` 明文、`code/none` 未验证防不了主动中间人、DevPush
  仍为明文信道（续传只解决断点，不解决保密）；真机跨端互通以发版说明为准，
  未实测不得宣称。

### 12.8 社交增补 caps：approve / roles（只增不改）

现行 cap 全集再增 `approve`、`roles`（wire `v=1` 不变，旧端忽略未知
cap 与未知字段，行为不变；加密分级不因新 cap 降级）。

**approve（附近一键入房）**：房主默认关闭、显式开启「允许附近申请」后，
加入者 `hello` 可带 `approve:true` 而不带正确配对码。房主回
`{"t":"pending","reason":"awaiting_approval"}` 并弹批准请求（显示名/角色/
设备指纹，指纹绝不进 mDNS TXT；指纹口径见 §12.9）；批准后照常走 enc
协商与 `welcome`（`trust:"approve"`，UI 标注「房主批准」，不与扫码已验证
混称），拒绝回 `reject approval_denied`，30s 未决回 `approval_timeout`，
未开启回 `approve_disabled`，拉黑设备回 `blocked`。批准并信任只对
device-proof 已证明设备登记（TOFU 熟设备，`trust:"trusted"`，下次免批准；
仅存房主本地、可撤销/拉黑），旧端批准入房但不登记信任。申请限流：
同来源 5 次/分钟、全房 60 次/分钟（先计数后判定：未开启/被拉黑/熟设备
的申请同样占额，防轮换来源刷提示）、同时待批 ≤8；同 id 已有待批回
`approval_pending`（不顶掉先到者），id 已是在线成员回 `id_in_use`。
带错误配对码的 hello 即使带 `approve:true` 也按 `bad_code` 计失败拒绝
（不转批准，防猜码 oracle）；配对码冷却期内 approve/trusted 不豁免
（回 `rate_limited`）。TXT 可带非秘密 `approve=1` 与
`tpl=<模板id>` 供附近列表展示。

**roles（玩家/观战/大屏/手柄）**：`hello.role` ∈
`player|spectator|display|controller`（无 roles cap 时房主按 player）；
`welcome.role/trust/template` 回告实际角色，`peers[]` 每项带 `role/trust`。
配额：player+controller 占 16 人上限，spectator+display 独立 +32 名额。
spectator/display 只读在原生层强制：其 `msg` 被房主拒绝并回
`{"t":"error","reason":"role_readonly"}`，本机 `send` 同样返回失败。
房主可中途改角色：下发 `{"t":"role","role":...}` 并广播 peers。
观战延迟由房主/模板声明（你画我猜 10s、桌游 15s 量级；模板声明值
SHOULD ≤30s 以保证三端可移植，各端本地硬上限 MAY 更严），应用消息延后
投递给 spectator（peers/welcome 不延迟）；脱敏责任在页面。
手机手柄高频输入建议 ≤40ms 批量打包（`{kind:"input-batch",inputs:[...]}`）。

**房间模板**：`quiz/draw/board/vote/class/party` 六模板 = 联机包 + 预设
（人数、角色、席位保留、观战延迟、附近批准默认开）。包清单
`lan.template{id,minPlayers,maxPlayers,roles,spectator}` 供目录/邀请页
展示，字段只增不改。邀请链接 fragment 增 `role=`（预选角色）与
`pkg=<包id>`（先导入再入房），口径见 lan-social.md §3；NFC 碰一碰 =
把邀请链接写成 NDEF URI 记录，零协议改动。

**回放与排行榜**：房主显式开启录制（全员可见标识）后，事件流
`{ts,from,to?,seq,data}` + 清单导出为 `.stardock-replay`（NDJSON，
消息流回放非录像，页面只读重放）。排行榜分房内实时榜（包内）与本机
历史榜（按模板本地累计，设备 id 为身份、房主权威计分，不联网、无全球榜）。
断线重连沿用 resume + replay-log；模板可声明更长席位（课堂/桌游 10 分钟）。


### 12.9 device-proof：设备身份持有证明（三端统一）

现行 cap 全集再增 `device-proof`（wire `v=1` 不变）。三端同一语义，
不再有各端自有变体（旧桌面 trust-challenge、旧 iOS hello deviceSig
均已移除；旧端按下方降级规则互通）。

- **身份**：每设备持久 P-256 密钥对（私钥不出设备）；指纹 =
  SHA-256(65B 未压缩公钥) 前 32 hex。`hello` 带
  `devicePub:"<base64 65B 公钥>"` 且 caps 含 `device-proof` 时为
  proofBound；公钥畸形/不在曲线上回 `reject bad_hello`，proofBound
  无 enc 回 `reject enc_required`（证明必须走密封信道）。
- **证明**：房主只回明文 `enc-hello`（带 `caps` 全集），**扣留**
  `welcome`/成员表/resumeToken/replay；加入端立即回密封
  `{"t":"enc-ack","deviceProof":"<base64 DER 签名>"}`，签名为
  ECDSA-P256-SHA256，transcript 为 UTF-8 文本
  `stardock-lan-device-proof/v1|<peerId>|<clientNonceB64>|<hostNonceB64>`
  （nonce 为标准 base64 的 16B 握手 nonce）。验过才入席并下发
  welcome；验不过/超时（10s）断开，绝不按自报指纹放行。
  QR/code/approve/trusted/resume 全部路径同此门控；QR 秘密证明与
  设备证明在同一 enc-ack 完成。
- **信任与席位**：熟设备免批准只认已登记指纹 + 本次证明验过；
  批准并信任的登记延后到证明验过才落盘。resume 席位绑已证明
  指纹时，resumeToken 单独不够，须同设备证明；角色以席位为准。
  拉黑对全部路径生效（已证明指纹、旧自报指纹、公钥指纹、id/IP
  临时封禁任一命中即 `blocked`）。
- **旧端降级**：无 `device-proof` cap 的旧端（即使带 devicePub）
  按未验证处理：可走配对码/QR/房主手动批准入房，永不自动信任、
  信任不登记；其 welcome 时序保持旧方言（先 welcome 后首个密封
  帧入席）。新端连旧房主同理降级批准/手动，不冒充已验证。

## 13. 互通一致性与认证（定版）

### 13.1 一致性等级

| 等级 | 含义 | 证据 |
|---|---|---|
| L1 向量一致 | 固定 crypto 向量复算一致（派生/密封/指纹/验签） | `tools/lan-conformance.js` 第 2 层 |
| L2 语义一致 | caps/线缆错误码/transcript/关键常量与规范对表 | 同工具第 3–4 层（桌面实跑 + 三端静态核对） |
| L3 互通实测 | 两端真机/模拟器建房→加入→互发→断开重连走通 | 发版说明逐格记录（§10 矩阵） |

宣称「三端互通」MUST 有 L3 证据逐格支撑；只有 L1/L2 时只能宣称
「向量/语义一致，跨端实测待齐」。静态核对通过不等于真机互通。

### 13.2 版本协商判定（互通要求汇总）

1. 发现：TXT `v` 不兼容显示「需升级」不静默过滤（§3）；TXT 不带秘密。
2. 握手：`hello.v` 不兼容回 `bad_version`；caps 取交集、未知 cap/字段
   忽略；`suites` 不含 `P256-AES256GCM` 按无 enc 处理，enc 字段畸形
   回 `bad_enc` 绝不静默降明文；encOnly 房主对明文加入回 `enc_required`。
3. 身份：proofBound（cap+devicePub）必须 enc 且 welcome 扣留至
   device-proof 验过（§12.9）；QR proof 前不接纳为已验证成员；
   approve 限流与拉黑全路径生效，任何新 cap 不得绕过。
4. 旧端：无新 cap 的旧端按 §12.7/§12.9 降级互通，永不自动信任、
   信任不登记；新端不得把降级连接标注为已验证。

### 13.3 已知差异登记（WARN，不阻断；修掉即移除登记）

| 差异 | 影响 | 口径 |
|---|---|---|
| Android/iOS 未宣告 `clock` cap | 无（可选宣告） | §0；`ping ts` 回显义务不变 |
| Android 未见 `id_in_use` 线缆码 | approve 撞在线 id 时 Android 回码待对齐 | 规范码已定版（§8）；对齐前工具报 WARN |
| chunk 冲突重复片：桌面忽略、Android 丢弃重组 | 发送方合规时不触发 | 两者均合规（§12.5） |
| 拉黑 IP 临时封禁仅桌面 | 防绕过强度差异 | MAY（§2），推荐 10 分钟 |
| 观战延迟本地硬上限各端不同 | 模板声明 >30s 时可能被截断 | 模板 SHOULD ≤30s（§12.8） |

### 13.4 认证流程（发版门）

1. `node tools/lan-conformance.js` 全 PASS（WARN 仅限 §13.3 登记项）。
2. 桌面向量/社交/v2 测试全过（`desktop/test/lan-*.js`）。
3. 改协议语义 MUST 同步：本文件 + 英文版参数/错误码/§13 + 向量
   （新语义加新向量 id，只追加不改旧 id）+ 工具规范镜像。
4. L3 跨端冒烟逐格记录进 §10 矩阵与发版说明；未测格明示待齐。
