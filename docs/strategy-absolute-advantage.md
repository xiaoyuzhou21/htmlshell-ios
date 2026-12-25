# 星坞绝对优势战略七条 · 路线图

© 2026 xiaoyuzhou21 / 星坞 StarDock。个人自用免费（PolyForm
Noncommercial 1.0.0），商业使用须书面授权。

> 2026-12-25 超级专家团队研讨定稿（产品增长 / 运行时安全 /
> AI 生态许可三组 + 七条线并行推进）。**许可证变更需用户拍板，
> 本文不改变现行许可。** 各条详细设计见链接文档；标注「已落地」
> 的才可对外宣称，其余为路线。

## 排序总判断

**1 进得来 → 6 值得来 → 2/3 敢留下来 → 5 供给自转 →
4 带朋友来 → 7 标准定版。**

- 第 1 条分享零门槛是所有增长的入口，先做。
- 第 6 条旗舰内容紧随：通道需要值得分享的东西。
- 第 2 条兼容可靠先于第 3 条能力扩充，但 API 格式骨架同步冻结。
- 第 5 条 AI 闭环是供给侧发动机；第 4 条联机是护城河与留存，
  不是增长引擎（要求同场两人，天然低频）。
- 第 7 条换证不可逆，等触发条件与用户拍板；预备动作现在做。

## 第 1 条 分享零门槛（已落地 v3.15.0）

没装星坞点开链接先在浏览器/PWA 玩，装了深链导入保存进度。
衡量：收到链接到第一次玩上 ≤60 秒（中位 <15 秒、P90 <60 秒，
60 秒玩上转化率目标 ≥40%）。

- 已落地：分享页「立即玩（免安装）」浏览器内下载解包沙箱运行
  （镜像优先、零依赖 ZIP 核心、限额与穿越防护、加密包引导装
  App、联机件单人试玩标注、用时显示）；PWA `?id=/?url=` 打开
  即玩；`&autoplay=1` 自动开玩。详见 [share-card.md](share-card.md)。
- 实测（2026-12-25）：28/28 精选包解包+入口识别通过；真实镜像
  下载+解包 0.5–2.3 秒/件；无头浏览器全链路 2.0 秒玩上。
  真机微信/Safari 手感待实测，不得宣称已验证。
- 后续：短链+二维码+预览图分享卡全量、导入失败降级留在试玩、
  匿名聚合打开/玩上数据回流作者（不做用户追踪）。
- 不做：账号、分享前登录、关注作者。微信内置浏览器拦截时给
  「复制链接去浏览器打开」兜底，不假装绕过。

## 第 2 条 运行时无聊地可靠

公开兼容测试集：ESM/Worker/WASM/WebGL/WebGPU、IndexedDB/OPFS/
localStorage/Cookie 隔离、fetch/上传下载/媒体/相机麦克风定位、
Vite/React/Vue/Three 真实构建产物、大包低内存断网后台崩溃恢复；
每应用独立存储、快照、回滚、导出、崩溃隔离。宣传语从「支持很多
功能」改为「AI 生成的项目拿过来基本都能跑，而且数据不会丢」。

- 形式：公开仓库+机器可读清单、一键自测包出报告卡、每版兼容
  报告 diff、失败清单同样公开。详见
  [compat-testset.md](compat-testset.md)。
- 指标：分平台通过率每版只升不降、存档丢失为 0、无崩溃会话率、
  大包打开成功率。平台差异三档承诺：保证 / 尽力 / 不支持。

## 第 3 条 原生能力统一标准

版本化 StarDock API：capabilities() 探测为唯一协商依据、只增
不改、统一错误码；文件/相册/相机/麦克风/定位/传感器/震动/
通知/快捷指令/小组件/分享/蓝牙/NFC/局域网发现/本地数据库/
加密存储/后台同步按平台矩阵分级。权限细到每应用/每次/每域名，
变更对比、访问日志（本地优先）、一键撤销；LAN 通道与原生桥
严格隔离（对端永不能借道调用本机能力）为安全红线。
详见 [capability-api.md](capability-api.md)、
[permission-audit.md](permission-audit.md)。

## 第 4 条 局域网联机社交网络效应

扫码/NFC/附近一键入房、跨设备同房、手机手柄+大屏、断线重连/
观战/回放/排行榜、本地优先（加密中继只评估触发条件）、房间
模板（抢答/你画我猜/桌游/投票/课堂/派对）。指标：开房到
第二人加入成功率 ≥80%、加入中位 <30 秒、局完成率 ≥70%。
不做公网匹配/陌生人组队/聊天语音。详见
[lan-social.md](lan-social.md)。

## 第 5 条 AI 创作闭环

一句话 → AI 生成 → 自动检查 → 打包 → 二维码 → 手机预览 →
分享/发布。Skill/MCP/CLI、自动推断权限与 manifest/图标/截图、
不兼容 API 与安全风险检测、GitHub 与构建产物导入、Fork/Remix
保留来源链、日志截图回 AI 修改。谁掌握 AI 小应用交付格式，
谁掌握入口；.stardock 要成为默认交付标准。不内置 AI。
详见 [ai-loop.md](ai-loop.md)、[mcp.md](mcp.md)。

## 第 6 条 旗舰内容与联邦目录

先做 10 个旗舰（5 多人派对 + 3 高频工具 + 2 原生能力展示），
不追求数量；联邦式目录任何人托管精选源、用户订阅，官方只做
审核推荐安全标记；创作者分成/悬赏/数据反馈等触发条件；
加密水印不压过传播意愿。指标：旗舰转发率 ≥5%、新用户首日
旗舰占比 >50%。详见 [flagship-federation.md](flagship-federation.md)。

## 第 7 条 许可证为成为标准服务（待用户拍板，先不改）

现行 PolyForm Noncommercial 不变。方案对比（维持非商业 /
运行时格式 SDK 开放+品牌服务保留 / 双轨分阶段）与不可逆点、
拍板问题见 [license-strategy.md](license-strategy.md)。
专家推荐双轨分阶段（格式+SDK 宽松许可、App 本体非商业），
**仅为推荐，用户拍板前不动 LICENSE/Topics/文案**。

## 决策门

1 个月看两个数：60 秒玩上转化率 ≥40%、旗舰转发率 ≥5%。
达标再加大联机与联邦投入；任一不达标先修入口与内容。

## English summary

Seven-track strategy: (1) zero-friction share links — play in
browser/PWA first, deep-link import if installed, 60-second
standard (landed); (6) ten flagship apps + federated catalogs;
(2) boringly reliable runtime with a public compatibility
test set; (3) versioned StarDock API with auditable per-app
permissions; (4) LAN multiplayer as social network effect;
(5) AI creation loop via Skill/MCP/CLI making .stardock the
default delivery format; (7) licensing options for becoming a
standard — decision reserved to the author, current PolyForm
Noncommercial unchanged.
