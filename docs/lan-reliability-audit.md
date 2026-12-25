# 星坞 StarDock LAN 组网可靠性审计（核心地基线）

> 📌 **历史快照（非当前状态）**：本文记录当时（2026-12-25 前后）的基线、调研与结论，其中版本 / 签名 / 加密口径均为当时状态，不代表当前；当前版本与口径以仓库根 `version.json`、README 与 `CHANGELOG.md` 为准。


> 审计日期：2026-12-25 · 范围：仓库本地快照 `~/workspace/htmlshell-repo`（只读，未改仓库；审计时仓库有其他线未提交改动，结论以当时工作区代码为准）
> 基线：协议 v1 = mDNS/Bonjour+NSD 发现 `_stardock._tcp`、TCP newline-JSON 星型主机中继、4 位配对码、`window.StarDockLAN` JS API、试验性明文；iOS 3.7 / Android 1.6 / 桌面 1.0 三端。
> 审计对象：`docs/lan-protocol.md`（协议正文）、`ios/HSLAN.m`+`ios/main.m` 桥、`android/.../LanManager.java`+`LanProtocol.java`+`MainActivity.java` 桥、`desktop/lan.js`+`guest-preload.js`、`examples/lan-party.html`、三端测试。
> 配套产出：`lan-protocol-standardization.md`（版本化/兼容矩阵/测试向量）+ `test-vectors.json` + 两个联机精品示例（`examples/draw-guess/`、`examples/sync-metronome/`）。

## 0. 一句话结论

**地基的骨架是对的（星型中继、配对码、`from` 主机盖章、256KB 行上限、全量 `peers`），但三端是「同协议、不同方言」：参数、字段、JS API 形状各写各的，且已有两处实打实的跨端断裂。** 在把 LAN 当护城河核心地基之前，第一优先级不是加新功能，而是**收敛方言 + 补重连/状态同步 + 把互通做成可自动验证的测试向量**。否则示例越多、生态越大，方言债越贵。

### P0 断裂（已在代码中证实，非推测）

| # | 断裂 | 证据 | 后果 |
|---|---|---|---|
| P0-1 | **桌面建房 + Android 加入必失败**：桌面 `welcome` 不带 `v`（`desktop/lan.js` `_handleHello` 只发 `{t,room,peers}`），Android 加入端要求 `welcome.v==1` 否则判 `connect_failed`（`LanManager.joinLoop`） | 两处代码对照 | 三端互通矩阵有一格是死的；CHANGELOG「电脑与手机互通」在此组合不成立 |
| P0-2 | **官方示例在 iOS/Android 上发不出消息**：`examples/lan-party.html` 用桌面形状 `state().connected/role/selfId` 判断连接并门控 `broadcast()`；iOS `state()` 是 `{state,isHost,selfId,peers[]}`、Android 是 `{state,role:'client',id,peers:<人数>}`，均无 `connected` | 示例 `isConnected()` vs iOS `stateDictionary` / Android `stateJson()` | 移动端打开示例永远显示「未连接房间」、聊天/画板/竞速广播全被本地拦截。用户会判定「联机坏了」 |
| P0-3 | **iOS 房主无配对码限流**：iOS `handleHostPacket` 码错只回 `bad_code` 断开，无失败计数/冷却（Android 10 次/分钟、桌面 5 次→冷却 30s）；且非常量时间比较 | `ios/HSLAN.m` vs 另两端 | 同网攻击者可对 iOS 房间无限枚举 0000–9999（1 万种），配对码防线在 iOS 上形同虚设 |
| P0-4 | **iOS 写 socket 在主队列阻塞发送**：`sendDictionary` 同步 `send()` 循环，注释明言「Writes happen on main only」；一个慢/假死成员可堵住主线程 | `ios/HSLAN.m` `HSLANConnection.sendDictionary` | 房主 UI 冻结、心跳定时器同在主队列被饿死 → 全房掉线。慢客户端 = 全房 DoS |
| P0-5 | **无自动重连、无状态同步原语**：三端断线即回 `idle/none`，重连要用户手动重新搜索+输码；协议无 resume token、无 seq/ack、无离线队列、无 snapshot 约定 | 三端均无 reconnect 逻辑；协议 §8 把补发状态推给应用层但未给模式 | 锁屏/切后台/Wi-Fi 抖一下 = 对局结束。这是「组网不可靠」体感的最大来源 |

> 本次两个新示例内置了**方言归一化垫片**（同时吃三端 `state/peers`/事件形状）并演示应用层 snapshot 同步，可直接当 P0-2 的修复参照；但垫片是止血，**原生层收敛到协议 §6 形状才是正解**（见 §11 清单 R-01）。

---

## 1. 协议层审计

**现状（好的一面，先肯定）**：NDJSON + 256KB/行、UTF-8、容忍分片/粘包、`TCP_NODELAY` 三端都有；主机转发盖 `from` 防伪造；未知 `t` 忽略（向前兼容）；握手前非 `hello` 断开；`peers` 全量广播防漂移；TXT 不放配对码。这些是合格的地基设计。

**风险与方言**：

| 项 | 协议文档 | iOS | Android | 桌面 | 分级 |
|---|---|---|---|---|---|
| hello 时限 | 5s | 10s | 10s（且逐字节读，`SoTimeout` 每字节重置 → 滴漏可无限拖） | 5s | P2 |
| `welcome` 字段 | `{room,peers}` | `+v,id,host{id,name}` | `+v,id,name` | 仅 `{room,peers}`（见 P0-1） | **P0** |
| `peers[]` 元素 | `{id,name,host}` | ✓ | **无线上 `host` 字段**（`rosterJson` 只写 id/name；JS 层 `peersJson` 才补） | ✓ | P1 |
| `msg` 附加字段 | `from`（`to` 可选） | `+fromName` | `+fromName` | 无 `fromName` | P2（页面依赖 `fromName` 在桌面拿到 undefined） |
| 定向给自己 | 未定义 | 房主自发定向：无人匹配、返回假 | 房主自发定向：本地回送页面 | 直接丢弃/返回 false | P2 |
| `hello.id` 校验 | UUID、重连不变 | 清洗截断 64；空则**随机生成**（身份漂移）；不拒 `id==房主id` | 拒空/>64/`==房主id` | ≤128；不拒 `==房主id` | P1（同 id 冒充房主进成员表、定向路由歧义） |
| 名字截断 | 清洗截断 | 40 | 32 | 32 | P3 |
| 房间人数上限 | 「如实现设上限」 | 16 个连接（含未认证）+房主=17 | 16 个加入者+房主=17 | 含房主共 16 | P2（`room_full` 边界三端不一；未认证连接占 iOS 名额可被占坑） |
| ping 载荷 | `{t:"ping"}` | 无 ts | 带 `ts`，pong 回显 | 无 ts | P2（无统一 RTT/时钟同步原语，同步类玩法只能应用层自建——见节拍器示例） |
| 明文 | 明示试验性 | ✓ | ✓ | ✓ | 已知边界，v2 TLS 前不可宣传「安全」 |

**结构性缺口**：无消息序号/确认/去重（TCP 只保证单连接有序，跨重连、跨发送者无序）；无能力协商（caps）；无协议子版本（只有整数 `v`，任何小改都要么偷偷改方言、要么升大版本断兼容——本次方言就是这么来的）。

## 2. 发现（mDNS/Bonjour/NSD）审计

| 项 | 现状 | 风险 |
|---|---|---|
| iOS | `NSNetService` 发布 + `NSNetServiceBrowser` 浏览，resolve 5s；TXT `v/room/host`；房间名固定=设备名（不可自定义）；**无手动 IP 兜底、不显示本机 IP:端口** | P1：发现失败即死路（见 §6 AP 隔离） |
| Android | NSD 注册/发现，resolve 串行队列（旧系统兼容做得对），`MulticastLock` 有申请/释放；手动 IP:端口 ✓ 且校验私网地址；显示本机地址 ✓ | 相对最完整；`resolveService` 已 deprecated（API 34+），长期需迁 `registerServiceInfoCallback` |
| 桌面 | **手写 mDNS**（零依赖，含冲突改名、goodbye TTL=0、QU 单播、双 socket 浏览）——工程质量高，但仅 IPv4；`discover()` 是一次性快照（默认 3s），非持续浏览 | P2：IPv6-only 网络不可见；房间上下线要靠 UI 反复重扫；手写 DNS 解析是长期维护面（已有指针环防护） |
| 通用 | 实例名 `StarDock-<shortid6>`；TXT `v` 不兼容时**静默过滤**房间 | P2：版本不兼容的用户看到「搜不到房间」而非「请升级」，排障被误导；shortid 6 位十六进制碰撞时 iOS/Android 靠系统改名、桌面自改名，行为不一 |
| 通用 | 发现只在面板打开时跑（iOS 关面板停浏览、Android 进房停发现） | 合理省电，但「房间列表新鲜度」无 TTL/时间戳展示，列表可能已过期 |

## 3. 重连审计（最大体感短板）

- **现状**：三端均无自动重连。主机侧有「同 `id` 新连接替换旧连接」（好），但触发它需要用户手动重新走一遍搜索+输码；加入者掉线后状态直接回未连接，页面只收到 state 变化。
- **后果**：Wi-Fi 漫游、锁屏、切后台、路由器重启——任何一次抖动都终局。游戏类玩法（画板猜词、棋类）没有「回来接着玩」的路径，生态作者只能各自发明恢复逻辑且必然不一致。
- **升级方向**（详见 §11 R-03）：resume token（welcome 时下发、重连 hello 携带、免码恢复席位 60–120s）+ 指数退避自动重连（1/2/4/8/15s，总窗口 ~2min）+ `reconnecting` 状态进 JS API + 房主保留席位并在 `peers` 标注。注意 `docs/lan/联机设计规范.md` §5.5 已设计过这套（token/退避/席位保留/离线队列），但**未落地且与现行协议 v1 是两套设计**——文档漂移本身是风险（见 §10）。

## 4. 掉线检测 / 心跳审计

| 项 | iOS | Android | 桌面 | 协议建议 |
|---|---|---|---|---|
| ping 间隔 | 15s（NSTimer，主队列） | 20s | 10s | 10s |
| 判死 | 45s 无有效 JSON 包 | 读超时 70s（逐字节重置，滴漏永生） | 25s 无入站 | 25s |
| lastSeen 更新 | 仅成功解析的 JSON 字典 | 任意字节（读超时语义） | 任意行 | — |

- 同一房间里房主是 Android、成员是桌面时，双方对「对方是否还活着」的判断窗口差近 3 倍（25s vs 70s）：成员已判房主死、房主还以为成员在。**心跳参数必须进协议规范并三端统一**（建议 10s ping / 30s 判死，容忍一次丢包+后台节流）。
- iOS 心跳与写 socket 同在主队列：P0-4 阻塞时心跳停摆，健康成员被误判/真掉线无人发现。
- 无「弱连接」中间态：只有连着/断了，用户在判死窗口内（最长 70s）面对的是「点了没反应」。

## 5. 房主离开审计

- 现状：房主退出发 `bye` 后关监听、注销 mDNS，房间解散（协议明示、CHANGELOG 明示）——语义诚实，但**无房主迁移、无对局托管**；`bye` 是尽力而为（发完立即 close，靠 TCP 缓冲兜底，一般可达但无确认）。
- 房主**异常**离开（杀进程/断电/切网）：成员靠心跳判死，最长等 70s（Android 房主场景）才知道房间没了，且提示与普通断线无区别。
- 升级方向：短期把判死窗口统一缩短 + `bye` 带 `reason`（`host_left/host_closed/kicked`）+ JS API 区分事件；中期评估房主迁移（成员中选举新房主、状态 snapshot 交接）——这是星型拓扑的固有单点，护城河叙事里要么解决、要么明确写进产品边界（「房主在，房间在」也可以是清晰定位，但要有重连+快速重建房补位）。

## 6. AP 隔离 / 访客网络 / 复杂网络审计

- mDNS 组播被 AP 隔离、访客网络、企业网、部分 mesh/双频合一路由器拦截时：发现全灭。此时**手动 IP:端口是唯一兜底**——Android ✓（且有私网校验）、桌面 ✓（但**不校验私网**，可被诱导连公网地址，与「仅局域网」定位矛盾，P2）、**iOS ✗（无入口、不显示地址）**。iOS 做房主时其他设备连手动兜底都无从下手。
- 即使手动连上，AP 隔离同样可能拦 TCP 单播——UI 排障文案需区分「搜不到」（组播问题）与「连不上」（单播也被隔离），现文案基本合并处理。
- IPv6：iOS 监听仅 IPv4（`INADDR_ANY`），桌面发现/宣告仅 IPv4，Android 单地址解析。IPv6-only / NAT64 环境、链路本地地址 zone-id 均未处理。家庭网暂时够用，校园/企业网会露怯。
- 双网卡/VPN：三端监听都绑全接口（`0.0.0.0`/`INADDR_ANY`/Java 通配），VPN/虚拟网卡接口也在监听面内；桌面宣告遍历所有 IPv4 接口。功能上方便，安全叙事上「只在局域网接口监听」（协议 §7.1）与实现不完全一致，应改文案或改绑定。
- Windows 防火墙/网络类型、macOS 本地网络权限：桌面有文案引导（技能文档已覆盖），属体验项非协议项。

## 7. 后台保活审计

- **iOS**：无后台模式声明，心跳 NSTimer 与 socket 在后台被挂起；面板注释称房间「keeps running in the background」仅指关面板不停房，**切后台/锁屏实际即断**，回前台无自动恢复（见 §3）。
- **Android**：无前台服务、无 WakeLock（仅 MulticastLock）；Doze/OEM 省电可杀连接与进程；`web.onPause()` 后页面定时器停摆。规范文档明确「禁止前台服务保活」是产品取舍——可以，但必须用重连补位，否则取舍等于「切出去回个消息对局就没了」。
- **桌面**：主进程定时器不受页面节流影响，但系统睡眠唤醒后心跳超时会瞬间判死全员（无唤醒宽限期）。
- 结论：三端后台行为 = 「断」，且断得悄无声息。地基级修复不是保活（平台不允许/不划算），而是 **§3 重连 + 状态 snapshot + 回前台自动恢复**，并在 UI 明示「联机时请保持 App 在前台」。

## 8. 限流 / 防滥用审计

| 防线 | iOS | Android | 桌面 |
|---|---|---|---|
| 配对码失败限流 | **无（P0-3）** | 10 次/分钟/IP，超限静默断开（不回 reject，正常用户无反馈） | 5 次→冷却 30s/IP |
| 应用消息频率 | 无 | 无 | 500 条/s/连接，超限丢弃 |
| 非法 JSON 行 | 忽略、无计数 | 忽略、无计数 | 连续 10 行断开 |
| 超限行 | 立即断开 | 立即断开（抛异常） | 丢弃计数，连续 3 行断开；无换行增长 >512KB 断开 |
| 慢客户端背压 | **主队列阻塞（P0-4）** | 阻塞写：一个慢成员堵住房主中继线程，拖住全房广播与 ping 线程 | 写缓冲 >4MB 断开 ✓ |
| 未认证连接 | 占 16 名额、10s hello 时限 | 无连接数上限（线程-per-连接，洪水可耗线程）、10s 时限（滴漏可绕） | 无连接数上限、5s 时限 |
| 页面发消息 | 无频率/大小前置校验（超限静默失败，send 无返回值） | 大小校验 ✓ 返回 bool；无频率限制 | 大小+可序列化校验 ✓ `error` 事件 ✓ |

- 画板类高频玩法（pointermove 每帧一条）在 iOS/Android 房主上无任何节流保护，生态作者若不自律，一台设备就能把房主中继打满——**限流既是防滥用，也是给生态定规矩**（本次示例已示范 40ms 批量打包笔迹）。
- 限流参数应进协议规范统一（见 §11 R-06），且超限行为要可观测（错误码/事件），不能静默丢弃让作者猜。

## 9. 消息上限审计

- 单行 256KB 三端一致且有测试（Android 纯逻辑测试覆盖字节级上限；桌面行读取器处理最细：丢弃模式+无界增长熔断）。
- 但**应用层没有分片/大状态传输约定**：画板全量 snapshot、棋局历史、图片同步很容易超 256KB，作者要么失败、要么各发明分片。本次画板示例示范了应用层分片 snapshot（`snap-strokes` 分包定向发送）——这类模式应沉淀为官方「联机应用模式库」，而不是每个作者重发明。
- 发送侧超限反馈三端不一：桌面有 `error/message_too_large` 事件，Android `send` 返回 false，iOS 无返回值无事件（静默丢）。统一为「返回 bool + error 事件」是小改动大收益。

## 10. JS API 与文档漂移审计

### 10.1 `window.StarDockLAN` 三端形状对照（生态作者实际面对的 API）

| 面 | 协议 §6（规范） | 桌面 | iOS | Android |
|---|---|---|---|---|
| `state()` | `{connected,role:'host'\|'peer'\|'none',room,selfId,peerCount}` | ✓ 与规范一致 | `{state:'idle'\|'hosting'\|'connected'\|'joining',isHost,selfId,selfName,room,peers[],code?,error?}` | `{state,role:'host'\|'client'\|'none',id,name,room,code?,peers:<人数>,v}` |
| `peers()` | `[{id,name,host}]` | ✓ | ✓（来自房主广播） | `[{id,name,self,host}]` |
| `onMessage` 载荷 | `{data,from,to?}` 仅应用消息 | ✓ | `{data,from,fromName,to?}` ✓仅应用消息 | **原始信封 `{t:'msg',data,from,fromName}`，且 `peers/state` 信封也进 onMessage 回调** |
| DOM 事件 | `stardock-lan` + `detail.kind` | ✓ | 消息走 `stardock-lan`（detail 无 kind）；状态走另一个事件 `stardock-lan-state` | `stardock-lan` + `detail.t` |
| `send` 返回 | 未定义（超限经 error 事件） | bool + error 事件 | **undefined** | bool |
| `onMessage` 退订 | 返回取消函数 | ✓ | ✓ | **无返回值** |
| 错误事件 | `kind:'error'` | ✓ | ✗ | ✗ |

这就是 P0-2 的根源：**只有桌面实现了协议 §6，移动端各有一套**。生态作者按文档写代码 → 只在桌面能跑。修复路径二选一：(a) 移动端桥改齐 §6 形状（推荐，桌面已证明可行，且可保留旧字段做兼容垫片一版）；(b) 改文档承认三套形状——等于放弃「一次编写三端互通」的护城河叙事，不可取。

### 10.2 文档漂移

- `docs/lan-protocol.md`（v1 现行）与 `docs/lan/联机设计规范.md`（token/房主批准/8 人上限/48KiB/PAKE 远期）是**两套不同设计**并存于仓库，后者更像未落地的理想稿。外部贡献者/生态作者会引用错的那套。应明确标注后者为「设计探索/未实现」或归档。
- 协议 §2 说手动 IP 为「v1.x 兜底预留」，实际 Android/桌面已实现、iOS 未实现——文档落后于实现。
- `.stardock` 包 `lan.protocol` 字段类型不一致：Android `PackageManifest` 示例为字符串 `"stardock-lan/1"`，仓库示例包 `examples/stardock-hello/manifest.json` 写的是数字 `1`。且该示例 `minAppVersion:"3.7"` 会在 Android 1.6/桌面 1.0 上被拒装——**`minAppVersion` 单值无法表达三端不同版本号**（iOS 3.7/Android 1.6/桌面 1.0），联机包作者极易踩坑。本次示例因此**不写 `minAppVersion`**，只声明 `lan.protocol`。标准文档中给出修法（按平台对象或只认 protocol）。
- 测试覆盖：Android 纯逻辑单测（行 framing/配对码/地址校验）✓；桌面 `lan-test.js` 414 行真 socket 测试 ✓；iOS 只有静态字符串检查（`check_lan.py`，查关键字存在）——**iOS 是三端中测试最弱、且恰好有 P0-3/P0-4 的一端**。跨端互通无任何自动化测试（P0-1 正是这样漏过去的）。

## 11. 可靠性升级清单（按优先级）

> 每项标注：改动面 / 是否破坏兼容 / 验收方式。原则：先收敛方言与断裂（不升协议版），再补重连与同步（协议 v1.1 向后兼容），最后 v2 安全与迁移。

### 第一梯队：止血（不升版，三端小改）

- **R-01 JS API 收敛到协议 §6**：iOS/Android 桥补齐 `{connected,role:'host'|'peer'|'none',room,selfId,peerCount}`、`detail.kind` 事件、`onMessage` 仅应用消息且返回退订函数、`send` 返回 bool + `error` 事件；旧字段保留一版做兼容。验收：`lan-party.html` 不改一行在三端可玩；新增桥形状契约测试。
- **R-02 修 P0-1/P0-3/P0-4**：桌面 `welcome` 补 `v/id`、Android 线上 `peers` 补 `host`；iOS 配对码限流（与桌面统一 5 次→冷却 30s，常量时间比较）；iOS 写 socket 移出主队列（串行写队列+背压上限，超限断开该成员）。验收：桌面建房+Android 加入真机/模拟互通；脚本枚举配对码被冷却；iOS 房主+假死成员不冻结 UI。
- **R-03 心跳与上限参数统一进规范**：ping 10s / 判死 30s / hello 5s（绝对时限，滴漏不重置）/ 人数上限含房主 16 / 名字 32。验收：参数表进协议文档，三端常量对照表无差异。
- **R-04 iOS 手动 IP 兜底 + 显示本机地址**；桌面手动加入补私网校验；发现列表对版本不兼容房间显示「需升级」而非隐藏。验收：AP 隔离路由器下 iOS↔Android 靠手动地址可连（单播未隔离时）。

### 第二梯队：可靠性地基（协议 v1.1，向后兼容）

- **R-05 自动重连 + resume**：`welcome` 下发 `resumeToken`；`hello` 可带 token 免码恢复（席位保留 90s，`peers` 标注 `away:true`）；加入端退避重连 1/2/4/8/15s、总窗口 120s；JS API 新增 `reconnecting` 状态与事件；重连期间 `send` 有界排队（≤100 条，溢出 error 事件）。旧端忽略新字段，兼容 v1。
- **R-06 状态同步模式库（官方应用层约定）**：定义并文档化四种模式——房主权威（host-authoritative）、snapshot 请求/分片应答、增量事件+序号、时钟同步（ping/pong 带 ts 的统一格式）。本次两个示例即参考实现（画板猜词=房主权威+分片 snapshot；同步节拍器=时钟同步+未来时刻调度）。原生层可选提供 `StarDockLAN.requestSync()` 钩子事件（新成员加入时通知房主页面发 snapshot）。
- **R-07 版本协商**：`hello` 增加 `caps:[...]` 与 `app:{platform,version}`；`welcome` 回协商结果；TXT 增加 `caps` 位图或 `pv` 子版本。破坏性变更才升 `v`，功能增补走 caps——终结「偷偷改方言」。
- **R-08 错误码体系**：统一错误码表（见标准文档 §5）：`bad_code/rate_limited/bad_version/room_full/bad_hello/host_left/host_timeout/not_lan/message_too_large/not_connected/kicked`，`reject` 与 JS `error` 事件共用；每个错误码配用户文案与「下一步操作」。`bye` 带 `reason`。
- **R-09 限流统一**：应用消息 300 条/s/连接（突发桶）、非法行连续 10 断开、超限行连续 3 断开、未认证连接上限与总连接上限、写背压 4MB 断开——三端同参数、同行为、同错误码。

### 第三梯队：护城河加深（v2 规划）

- **R-10 加密与身份**：TLS 或 PAKE + 指纹确认（协议已预留）；在此之前所有文案保持「试验性明文」诚实标注。配对码可升级为二维码（含房间标识+码+指纹）。
- **R-11 房主迁移**：成员选举+snapshot 交接，或明确产品边界二选一并写进协议。建议先做「房主离开→剩余成员一键重建房并自动重连」的轻量版。
- **R-12 互通认证**：测试向量（见 `test-vectors.json`）进 CI：三端各跑同一组向量 + 至少一对真机/模拟跨端冒烟（桌面↔Android、iOS↔Android）作为发版门。没有这道门，方言会再次长出来。

## 12. 风险分级汇总

| 级别 | 项 |
|---|---|
| **P0** | 桌面↔Android 加入断裂；官方示例移动端不可发消息；iOS 配对码无限枚举；iOS 主队列阻塞写；无重连/无状态同步 |
| **P1** | JS API 三套形状；iOS 无手动 IP 兜底；Android 线上 peers 缺 host；hello.id 校验不一（可冒充房主 id）；心跳判死窗口 25–70s 不一；后台即断且无恢复；文档双设计并存 |
| **P2** | 人数上限边界不一；fromName 有无不一；定向给自己语义不一；桌面手动加入不校验私网；发现静默过滤不兼容版本；IPv6 缺位；监听全接口与文案不符；限流参数/行为不一；`lan.protocol` 类型与 `minAppVersion` 跨端陷阱 |
| **P3** | 名字截断长度；房间名可否自定义；发现列表新鲜度展示；ping ts 有无（统一后自然解决） |

## 13. 审计方法与局限

- 方法：逐行读三端 LAN 实现与桥代码、协议文档、示例与测试，交叉对照参数与字段；未改仓库、未跑真机。
- 局限：真机行为（Bonjour/NSD 在各路由器下的表现、OEM 省电、iOS 本地网络权限弹窗时序）未实测；P0-1/P0-2 为代码级确定性结论（字段缺失+门控逻辑），其余为代码推断+平台常识，已在文中区分。建议 R-12 落地后用真机矩阵复核本报告 P1/P2 项。
