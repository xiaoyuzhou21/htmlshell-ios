# 星坞 StarDock 三轮轮审汇总（2026-12-25）

> 📌 **历史快照（非当前状态）**：本文记录当时（2026-12-25 前后）的基线、调研与结论，其中版本 / 签名 / 加密口径均为当时状态，不代表当前；当前版本与口径以仓库根 `version.json`、README 与 `CHANGELOG.md` 为准。


中文默认，英文摘要见文末。本报告汇总 2026-12-25 三轮轮审（崩溃 / 安全 /
交互 / 桌面遮罩）的发现、修复与残留，修复随 **v3.9.4（iOS 3.9.4 /
Android 1.7.4 / 桌面 1.2.4）** 发布。严重级：P0 = 可远程或常规触发整进程
崩溃、挂死、数据丢失；P1 = 特定条件崩溃 / ANR / 功能砖化 / 安全绕过；
P2 = 卡顿、泄漏、状态错乱；P3 = 小概率 / 体验。

## 第一轮：五组并行审计

| 组 | P0 | P1 | 要点 |
|---|---|---|---|
| iOS 崩溃 | 9 | 18（另 P2×14） | ZIP 空名越界读、ZIP64 extra 死循环（ASan/超时实证）；manifest/profile.json 先全量读入后查上限、非字典类型混淆可致启动崩溃循环；网页脚本桥、LAN hello/peers、DevPush header 字段类型混淆，未认证 LAN 对端与任意网页可触发 |
| Android 崩溃 | 4 | 27 | `onRenderProcessGone` 对已死 WebView reload 违反平台契约；LAN 深嵌套 JSON 栈溢出（Error 未捕获）；导入 swap 非原子且无启动恢复；accept 无上限 spawn 线程。另主线程大 IO、Activity 重建丢状态、对话框无 destroyed 守卫等 |
| 桌面崩溃 | 1 | 15（另 P2×27、P3×8） | 更新站点先删后验、失败毁原站；无全局异常兜底；注册表畸形每次启动砖化；renderer/guest 崩溃零恢复；DevPush 接收缓冲无界；LAN 建房并发竞态 |
| 模糊测试 | 高×3（F1–F3） | 中高/中×6（F4–F9） | 113 个畸形样本实喂解析器：Android 确认框与实际导入内容可不一致（中央目录 vs 本地流解析差，F1）；iOS ZIP64 死循环（F2）、类型混淆（F3）；桌面 .stardock 无 manifest 校验（F5）；pack-stardock 符号链接外泄（F6） |
| 交互/视觉 | 0 | 7 | 液态玻璃三端一致性、桌面键盘/焦点/读屏/空状态、一屏多主按钮、深浅色残留、对比度不达标；另桌面舞台空状态遮罩未隐藏、窗格偏移（dom-ready 前 `executeJavaScript` 同步抛错中断打开流程） |

共性根因：外部输入（网页 JS、LAN 对端、导入包内 JSON）只校验容器类型、
未校验字段类型；先全量读入内存、后检查大小上限；破坏性操作先删后验、
失败无回滚。

### 第一轮修复（全部落地）

- **iOS**：ZIP 解析越界/死循环/尺寸撒谎/CRC 校验；限读（stat 先行）+
  profile 白名单净化 + 坏 meta 隔离；脚本桥/LAN/DevPush 全字段类型校验；
  导入 staging 原子提交 + 启动恢复；下载流式上限；toast/modal/popup 队列
  有界；内容进程熔断；accept 背压与 generation 防 fd 复用；DevPush 慢滴灌
  与授权收紧。
- **Android**：渲染进程崩溃销毁重建 + 熔断；JSON 深度预检 + 连接线程
  `catch Throwable`；swap 原子化 + `www_prev` 启动恢复；accept 信号量限流；
  peek 与导入同源校验（堵 F1 确认绕过）、重复条目/GBK/CRC32 校验；未知
  权限上限；主线程 IO 后台化；configChanges 补齐 + 对话框注册表；
  prefs 安全读取防启动崩溃循环。
- **桌面**：`materializeSite` 临时目录构建 + 原子换名、失败保旧站；注册表
  schema 净化 + `.bak` 回退 + 限读；全局异常兜底 + 日志落盘；renderer/guest
  崩溃恢复；DevPush 接收上限 + 绝对截止；LAN host 互斥；更新检查 res
  error/超时/单飞；舞台遮罩/窗格布局修复（dom-ready 守卫 + 列宽约束）。
- **工具**：`tools/pack-stardock` 符号链接拒绝、manifest 限读、异常收敛为
  友好报错、打包限额。
- **回归测试新增**：iOS `test_unzip_regressions.c`（含 ASan+UBSan）+
  `check_crash_audit.py` 静态断言；Android `CrashAuditRegressionTest.java`；
  桌面 `crash-regression-test.js` + `stage-layout-test.js`。

## 第二轮：交叉复审残留

两组交叉复审第一轮修复（Android+模糊复测、iOS+桌面安全组）：

- **Android + 模糊**：无残留 P0/P1，原 P0 四件 + F1 确认绕过真修且样本
  实测复现修复；残留 P2/P3 四项（R1 对话框注册表只加不减、R2 图标缓存
  HashMap 跨线程、R3 DevPush 导入未置 importing、R4 ZIP CRC 不再校验，
  其中 R1/R2 为第一轮修复新引入）。
- **iOS + 桌面**：残留 **P0×1、P1×7**——R2-P0-1 修复新引入 unzip 两处
  use-after-free（ASan 当场抓到）；R2-P1-1 iOS DevPush 自动同步仍可冒名
  （只认自报 sender+projectId）；R2-P1-2 内存警告丢 modal 队列不回调用；
  R2-P1-3 熔断被 didFinish 清零；R2-P1-4 恶意房主 `peers:[null]` 打崩
  桌面主进程；R2-P1-5 桌面 .stardock 仍无 manifest 校验/权限确认；
  R2-P1-6 换名窗口 + 启动清理可删唯一副本；R2-P1-7 注册表无上限 +
  失败后退出覆盖空表。

第二轮残留全部修复：EOCD 字段先读入局部变量再释放；DevPush 配对令牌
（256-bit 随机、手机只存 SHA-256、常量时间比对、无/错令牌降级手动确认、
授权导入成功后落盘、令牌进 shell/UI/日志前剥离，桌面 600 权限存储）；
modal 队列取消语义完成；熔断计数不清零；桌面 peers 清洗 + 行处理异常
隔离；桌面 manifest 门控 + 权限确认 + 落盘复验防换包；先恢复后清理；
注册表限读 + 降级禁回写；Android R1–R4 逐项修复。

## 第三轮：终审

终审逐项核验第二轮 12 项残留（P0×1、P1×7、Android R1–R4）：**12/12
真修**，三端测试全绿。但终审新发现同类问题跨端未闭环两件：

- **R3-P1-1**：Android DevPush 自动同步仍可冒名（iOS 已上配对令牌、
  Android 未同步，header 自报 manifest 权限可覆盖实际包权限静默覆盖）。
- **R3-P2-1**：桌面 manifest 门控边缘绕过——文件夹导入不校验根
  manifest；zip 包内有 manifest 而 confirmed=null 时不拒绝（确认后换包
  窗口）。

两件均已在本版修复：Android 镜像 iOS 配对令牌（令牌决策 + 显示净化 +
回归测试：无令牌/错令牌不静默、令牌正确静默、旧 grant 失效）；桌面
文件夹分支校验根 manifest + 权限确认、confirmed=null 且包内有 manifest
时拒绝（普通 ZIP 照常），各加回归用例。

## 最终结论

**无 P0/P1 残留。** 三轮发现的全部 P0/P1（含修复新引入的 R2-P0-1 与
跨端未闭环的 R3-P1-1）均已修复并有回归测试锁定；三端测试全跑通过后
随 v3.9.4 发布。

### 未修 P2/P3（不阻塞发版，排入后续版本）

- 桌面令牌存储键不含手机身份：同一项目推两台手机令牌互相覆盖，另一台
  降级手动确认（P3）。
- Android importing 检查与 switch/delete 动作之间仍有 check-then-act
  竞态窗，靠 `www_prev`/orphan 清理兜底不砖化（P3）。
- iOS 熔断打开后手动回首页/刷新不重置计数，60 秒窗口内再终止重弹错误卡，
  窗口过后自动衰减（P3）。
- iOS QR 扫码确认 modal 队列满时静默丢失（不挂死）（P3）。
- 桌面损坏文件保留/令牌 store 的 lstat 检查与拷贝之间有本地 TOCTOU 窗口，
  userData 本地可写前提下影响有限（P3）。
- 交互组 P2/P3 若干：玻璃参数三端漂移、圆角词表、动效曲线、间距离群值、
  术语漂移、实验性标注重复等，按高价值低风险排序渐进落地。
- 三端 manifest 语义宽松残留（F13）：如 formatVersion `01`/`+1` 接受、
  entry 穿越静默回退自动探测、重复 JSON key last-wins；确认与落盘内容
  一致，非绕过。

### 待真机 / 真运行时验证

1. iOS/Android 配对令牌端到端：授权→发放→桌面存储→热推送免确认；撤销后
   降级确认；旧授权记录升级后首次热推送弹确认；多手机场景。
2. iOS 内存警告下 JS 对话框/权限/DevPush 决策以取消语义完成、不挂死；
   内容进程连崩熔断与重试恢复。
3. Android 深嵌套 JSON 在各 API org.json 的实际行为、渲染进程崩溃重建、
   深色模式切换重建、GBK 文件名 peek（桌面 JDK 与真机可能不一致）。
4. 桌面 Electron GUI：manifest 权限确认弹窗、注册表损坏恢复提示、site.old
   恢复提示、舞台遮罩/窗格布局的实际呈现。
5. Android 版为模拟器轻度验证，欢迎社区真机测试反馈。

## English summary

Three audit rounds on 2026-12-25 (crash / security / interaction /
desktop stage overlay), shipped in v3.9.4 (iOS 3.9.4 / Android 1.7.4 /
Desktop 1.2.4). Round 1 (five parallel groups): iOS P0×9/P1×18,
Android P0×4/P1×27, desktop P0×1/P1×15, fuzzing 3 high + 6
medium-high/medium findings over 113 malformed samples, interaction
P1×7 — all fixed with new regression suites on every platform.
Round 2 cross-review found residuals P0×1 (a fix-introduced
use-after-free, caught by ASan) + P1×7 on iOS/desktop and P2/P3-only
residuals on Android; all fixed, including DevPush pairing tokens.
Round 3 final review verified 12/12 round-2 residuals fixed and found
two cross-platform gaps (Android pairing token not yet mirrored,
R3-P1-1; desktop manifest-gate edge bypasses, R3-P2-1) — both fixed
in this release. **No P0/P1 residuals remain.** Remaining items are
P2/P3 polish and the on-device verification list above. StarDock is
source-available under a noncommercial license (free for personal use,
commercial use requires written authorization).
