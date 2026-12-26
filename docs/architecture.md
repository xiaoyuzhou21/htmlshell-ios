# 星坞 StarDock 架构

> 公开技术文档。描述内核分层、性能三档与温控状态机、跨端一致性
> 契约与工具链。版本号以仓库根 `version.json` 为准，本文不写死
> 当前版本；性能模式的数值细节见 [perf-modes.md](perf-modes.md)，
> 包格式见 [stardock-package.md](stardock-package.md)，权限语义见
> [permission-audit.md](permission-audit.md)，能力 API 见
> [capability-api.md](capability-api.md)。
>
> 星坞是源码开放（source-available）非商业许可，见仓库 `LICENSE`。

星坞是一个 HTML 空壳：用户导入的 HTML / ZIP / `.stardock` 包在
系统 WebView 内核里运行，壳负责导入、多开配置隔离、权限治理、
局域网联机与分发。**壳不限制导入页面的帧率与脚本**；性能治理
只针对壳自己的开销（玻璃、悬窗、快照、缓存、后台任务）。

## 1. 内核模块化分层

四端（iOS / Android / 桌面 Electron / PWA）共用同一套分层，
每层只依赖下层；纯逻辑层不碰平台 API，可在桌面上单测。

```mermaid
flowchart TB
  subgraph L5["L5 内容层（用户导入，不可信）"]
    PAGE["导入页面 HTML/JS<br/>window.StarDock / StarDockLAN"]
  end
  subgraph L4["L4 桥接层"]
    API["api/stardock-api.js（四端逐字一致）"]
    GUARD["桥守卫：来源校验 / 参数限额 / 速率限制"]
  end
  subgraph L3["L3 策略纯逻辑层（无平台依赖）"]
    PERM["permission-core<br/>declared ∩ granted = effective"]
    PERF["perf-core / HSPerformanceCore.h / PerfPolicy<br/>三档 + 温控调速器"]
    BACKUP["backup-core / identity-core"]
  end
  subgraph L2["L2 平台服务层"]
    RENDER["渲染：WebView 容器 / 悬窗 / 玻璃"]
    STORE["存储：配置隔离 / 本地站点 / 快照"]
    NET["网络：本地站点协议 / LAN v2 / DevPush"]
    IMPORT["导入：流式解包 / staging + 回滚"]
  end
  subgraph L1["L1 平台内核"]
    KERNEL["WKWebView / Android WebView / Chromium / 浏览器"]
    OS["热状态 / 省电模式 / 内存压力信号"]
  end
  PAGE --> API --> GUARD --> PERM
  GUARD --> RENDER & STORE & NET
  PERF --> RENDER & STORE & NET
  OS --> PERF
  IMPORT --> STORE
  RENDER --> KERNEL
```

### 1.1 渲染管线

| 端 | 容器 | 壳 UI | 关键实现 |
| --- | --- | --- | --- |
| iOS | `WKWebView`，共享 `WKProcessPool` | 原生悬窗 + 液态玻璃三档 | `ios/main.m` |
| Android | 系统 WebView，后台 `onPause` 停定时器 | 原生悬窗，API 31+ `RenderEffect` 背景模糊 | `MainActivity.java`、`Glass.java` |
| 桌面 | Electron `WebContentsView` 多窗格 | 渲染进程 UI，虚拟列表 + `content-visibility` | `desktop/main.js`、`desktop/renderer/` |
| PWA | 浏览器 iframe | 同桌面策略表驱动 | `docs/pwa/` |

渲染层只读 L3 策略表（模糊半径、动画开关、缓存上限、冻结时限），
不在各子系统里写死数字；策略表是三档语义的唯一数值真源。

### 1.2 存储管线

- **配置隔离**：每个配置（profile）独立的网站数据存储，互不串
  数据——iOS 用独立 `WKWebsiteDataStore`（iOS 17+），桌面用
  Electron session partition `persist:stardock-<id>`，Android 与
  PWA 用各自的配置目录/命名空间。默认新建配置，不复用旧数据。
- **本地站点**：导入包解到配置目录后经本地协议
  （桌面 `sdock://p-<profileId>/…`，移动端本地站点服务）提供，
  路径解析有界缓存，防目录穿越与符号链接逃逸。
- **导入原子性**：ZIP 中央目录流式解析 → staging 目录 → 校验
  通过才切换生效；失败回滚，不破坏原站点。单文件/总量/条目数
  均有硬上限，声明大小与实际解压量双重计数（防解压炸弹）。
- **快照与挂起**：挂起页面只留有界缩略图（张数与单张字节双
  上限，质量阶梯压缩）；内存压力时先舍装饰缓存，永不动站点
  数据。

### 1.3 网络管线

- **页面联网**：受权限管线治理（见 1.4），`network` 可被域名
  白名单收窄；访问日志只记元数据（时间/类型/域名/结果），
  页面 JS 无读取接口。
- **局域网联机**：LAN v2 加密分级协议，协议向量
  （`docs/lan-test-vectors.json`）为跨端契约，见
  [lan-protocol.md](lan-protocol.md)。承载联机房间的窗格永不
  被自动冻结。
- **DevPush**：开发机到手机的一次性推送信道，与联机协议分离，
  独立鉴权与限额，见 [dev-to-phone.md](dev-to-phone.md)。
- **精选目录**：只认官方签名目录（`official:true` 校验，见
  [official-source.md](official-source.md)）；没有公开上传/
  投稿审核通道，目录内容由官方渠道分发，第三方源会被明确
  标注为非官方。

### 1.4 权限管线

每次敏感能力调用依次过五道门，任一拒绝即拒绝（fail-closed）：

```mermaid
flowchart LR
  A["1 声明<br/>manifest.permissions<br/>导入时快照，不可变"] -->
  B["2 授权<br/>用户开关 granted<br/>+ 时效 tier"] -->
  C["3 收窄<br/>networkAllowlist<br/>域名白名单"] -->
  D["4 桥守卫<br/>来源 / 参数 / 速率"] -->
  E["5 执行 + 元数据日志<br/>90 天滚动，条数封顶"]
```

- 模型：`effective = declared ∩ granted`；tier
  （`always` / `session` / `once`）决定每次调用是否还要宿主
  确认。未声明内容（裸 HTML/普通 ZIP）只有基线权限
  `network` + `storage`。
- 权限清单（16 项）与默认 tier 的单一真源是
  `api/permission-core.js`；Android `PermissionCore.java` 与
  iOS `main.m` 内同语义函数为移植实现（见第 3 节契约）。
- 工具侧 `tools/stardock-cli infer` 静态推断代码用到的权限并
  给证据（文件:行），是**建议声明集**，不替代运行时管线。

## 2. 性能三档与温控状态机

用户可见三档：**性能 / 均衡（默认）/ 节能**，另有「智能温控」
开关（默认开）。核心不变量：

1. **用户档位是上限**：温控只能往下压
   （性能 → 均衡 → 节能），永不越过用户选择往上提；用户档位
   本身永不被温控改写，关掉智能温控立即回到用户档。
2. **降档立即、恢复带迟滞**：升压（更热）快，恢复慢且逐步，
   避免阈值附近反复横跳。
3. **先降装饰、永不降功能**：按键、返回语义、数据安全、配置
   隔离在所有模式下完全一致；冻结后台窗格（丢页面内状态）是
   破坏性动作，只在用户自选节能或温控压满两级时发生。
4. **无障碍优先**：降低透明度 → 玻璃按节能；减弱动态效果 →
   无动画，与模式无关，手动性能也突破不了。

优先级（高 → 低）：无障碍 > 热临界/严重降档 > 系统省电
（至少均衡）> 用户手动选择 > 设备自动基线。

### 2.1 状态机

```mermaid
stateDiagram-v2
  [*] --> L0: 温控开 / 信号正常
  L0 --> L1: fair/light（观察）或 CPU 持续高
  L1 --> L2: serious/severe 或 CPU 极高持续
  L0 --> L2: critical（立即，不受驻留限制）
  L1 --> L0: 冷却持续 + 最小驻留后回退一级
  L2 --> L1: 冷却持续 + 最小驻留后回退一级
  L1 --> L0: 关闭智能温控（立即）
  L2 --> L0: 关闭智能温控（立即）
  note right of L0
    生效模式 = 用户档下压 level 级（封顶节能）
    L0 不压 / L1 压一级 / L2 压两级
  end note
```

各端信号与阈值（数值真源在各端纯逻辑核心，改动须同步本文与
[perf-modes.md](perf-modes.md)）：

| 端 | 纯逻辑核心 | 热信号 | 恢复迟滞 |
| --- | --- | --- | --- |
| iOS | `ios/HSPerformanceCore.h`（纯 C） | `thermalState`：fair 至少均衡，serious/critical 节能（critical 另清装饰缓存、跳过快照）；低电量至少均衡，变化实时监听 | 每步驻留 20 s（`HS_PERF_RECOVERY_DWELL_SECONDS`） |
| Android | `PerfPolicy.java` | `PowerManager` 热状态（API 29+）：moderate 至少均衡，severe+ 节能，critical+ 跳过快照；省电模式广播实时监听；API 28 退化为仅省电信号 | stepwise 恢复并复核信号 |
| 桌面/PWA | `desktop/perf-core.js` = `docs/pwa/perf-core.js`（逐字一致） | macOS 热状态（桌面）/ 电量与长任务代理（PWA）+ 全应用 CPU 采样：≥180%（电池 ≥140%）持续 3 样本压一级，≥280% 持续 2 样本压两级 | CPU <90% 且不热持续 4 样本、距上次变化 ≥60 s 回退一级 |

三档策略表（模糊、动画、后台节流、冻结、缓存、光栅线程等）
见 `perf-core.js` 的 `POLICIES` 与 perf-modes.md 第 2 节；
宿主只读策略表执行采样与动作，调速器本身是纯状态机
（`governorStep(state, sample, now)`），可离线回放测试。

诚实边界：真机帧率/发热/耗电基线与验收门槛见 perf-modes.md
第 4 节，未实测项不宣称具体改善数字。

## 3. 跨端一致性契约

跨端一致分三类，强度不同，改动流程也不同：

### 3.1 逐字一致（byte-identical）

`api/` 是单一真源，`tools/sync-stardock-api.py` 同步到四端
载入位置；桌面测试断言副本不漂移，`--check` 可独立校验。

| 真源 | 副本位置 |
| --- | --- |
| `api/stardock-api.js` | `desktop/`、`docs/pwa/`、`android/app/src/main/assets/`、`ios/www/` |
| `api/permission-core.js` | 同上 |
| `api/backup-core.js` | 同上 |
| `desktop/perf-core.js` | `docs/pwa/perf-core.js`（perf-test 断言逐字一致） |

改这类文件：只改真源 → 跑同步工具 → 跑桌面测试。直接改副本
会被测试打回。

### 3.2 同语义移植（semantic port）

平台语言不同、语义必须一致的纯逻辑，各端有自己的单测：

| 语义 | JS | iOS | Android |
| --- | --- | --- | --- |
| 权限模型 | `api/permission-core.js` | `ios/main.m` 内 `HS*` 函数 | `PermissionCore.java` |
| 性能三档/温控 | `desktop/perf-core.js` | `ios/HSPerformanceCore.h`（纯 C） | `PerfPolicy.java` |
| 包加密（可选） | `desktop/crypto-package.js` | `ios/HSPackageCrypto.m` + `HSGCMCore.h` | `PackageCrypto.java` |
| LAN 协议 | `desktop/lan.js` | `ios/HSLAN.m` | `LanProtocol.java` |

注：三档的数值编码方向各端不同（iOS 0=性能，Android 0=节能，
桌面/PWA 用字符串枚举），**语义对齐、编码不对齐**，跨端传值
必须经语义名转换，禁止直接传裸数字。

### 3.3 字节级规范（wire/package format）

- `.stardock` 包格式与 `provenance.packageSha256` 内容哈希
  算法：[stardock-package.md](stardock-package.md)。哈希与 ZIP
  元数据无关（条目顺序/时间戳/压缩方式不影响），转分享改
  `sharedBy` 不改变哈希。
- 可选加密包：[package-encryption.md](package-encryption.md)，
  测试向量 `docs/crypto-test-vectors.json` 三端共用。普通包
  默认不加密、不设限；加密仅用于官方精选/作者自愿的加密
  分发，授权 `.key` 与包分开交付。
- LAN 协议向量：`docs/lan-test-vectors.json`。
- ZIP 只用 store（0）/ deflate（8）两种方法：三端解包器都
  支持；工具对已压缩媒体（图片/音视频/压缩包/woff2 等大文件）
  用 store 直存，避免对不可压缩数据白做 deflate，内容哈希
  不受影响。

### 3.4 版本与文档锁步

- `version.json` 是版本真相源；README、安装页、AltStore 源
  （`apps.json`）随 Release 由 `tools/sync-versions.py` 同步，
  `tools/check-doc-consistency.py` 在 CI 门禁版本/许可口径
  漂移（本文与英文版也在其检查清单内）。
- 改语义先改规范文档与向量，再改各端实现与测试；只改一端
  实现而不同步规范，视为未完成。

### 3.5 改动检查表

| 你改了 | 必须同步 |
| --- | --- |
| `api/*.js` | `tools/sync-stardock-api.py` + 桌面测试 |
| 权限语义 | permission-core + Java/ObjC 移植 + 三端测试 + permission-audit.md |
| 三档/温控阈值 | perf-core + HSPerformanceCore.h + PerfPolicy + perf-modes.md + 本文第 2 节 |
| 包格式/哈希 | stardock-package.md + tools + 三端导入器 + 向量 |
| LAN 协议 | lan-protocol.md + 向量 + 三端实现 |
| 工具链性能 | `tools/bench-core` 改前/改后对比（见第 4 节） |

## 4. 工具链

`tools/` 全部零第三方依赖（Python 3 标准库），与三端源码解耦：

| 工具 | 职责 |
| --- | --- |
| `pack-stardock` | 文件夹 → `.stardock`（含 provenance、可选加密）/ `--check` 校验 |
| `unpack-stardock` | 解包（含加密包带钥匙解密） |
| `stardock-cli` | AI 创作闭环：infer / manifest / check / pack / preview / share / import / fork |
| `stardock_pkg.py` | 加密共享实现（AES-256-GCM 三后端：cryptography / OpenSSL / 纯 Python 兜底） |
| `bench-core` | 工具链性能基准：确定性语料、多次中位数、峰值 RSS、JSON 对比 |
| `sync-stardock-api.py` / `sync-versions.py` | 跨端副本与版本锁步 |
| `check-doc-consistency.py` | 文档/版本/许可口径 CI 门禁 |

打包管线（普通包）全程流式，内存与包大小解耦：

```mermaid
flowchart LR
  A["扫描目录<br/>符号链接/上限校验"] --> B["流式内容哈希<br/>分块读，不整包入内存"]
  B --> C["流式写 ZIP<br/>文本 deflate / 媒体 store"]
  C --> D["打包后自检<br/>单遍流式验 CRC + 哈希"]
```

`--check` 同样单遍流式：按内容哈希的规范顺序逐条目解压，
同时验 CRC、计数实际解压量、喂哈希，不整包入内存、不重复
解压。加密包校验需要密文字节做 framing/解密，保留入内存
路径（仍受总量上限约束）。

性能改动用 bench-core 量化，禁止凭感觉宣称提速：

```sh
python3 tools/bench-core -o before.json   # 改前（同机同语料）
# ... 改动 ...
python3 tools/bench-core -o after.json    # 改后
python3 tools/bench-core --compare before.json after.json
```

语料指纹（SHA-256）写进结果 JSON，指纹不同拒绝对比；任一
项目中位数回归超阈值（默认 10%）退出码为 1，可作 CI 门禁。
绝对数字只对本机有意义，跨机器只比相对涨跌。`--quick` 为
小语料冒烟档；语料与产物峰值约 3 倍语料体积，`/tmp` 为小
tmpfs 的机器用 `--workdir` 指到真实磁盘。
