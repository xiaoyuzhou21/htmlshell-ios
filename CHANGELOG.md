# Changelog

## v3.25.3 — CSS+JS 兼容性专项 (iOS 3.25.3 + Android 1.23.3 + 桌面 1.17.3)

- 修复（iOS/桌面）：协议相对外链 `//cdn…/x.css`（国内 CDN 与 iconfont 示例常见写法）此前被解析成本地地址并静默 403，整表样式失效；现在自动改走 https 加载（本机地址走 http），本地文件与配置隔离不变
- 修复（三端）：重新导入/覆盖更新后旧 CSS 粘住——ETag 改为内容哈希（≤2MB 文件），大小与时间戳相同但内容已改的样式表不再被 304/缓存误判为未变
- 修复（三端）：入口在子目录（如 dist/index.html）且页面引用根绝对路径 `/assets/x.css` 时整页无样式——根路径未命中时自动到入口目录下查找，真实根文件优先
- 修复（iOS）：文件名大小写与引用不一致（Style.css vs style.css）自动兜底匹配；目录索引补 index.htm；SPA 深层路由刷新时相对样式路径不再 404；反斜杠路径、含 %XX 字面序列的文件名、目录跳转缓存头修正
- 修复（编码）：CSS 的 `@charset "gbk"` 现在被正确识别（此前 iOS 解析不到、Android 强制 UTF-8），GBK 样式表的中文类名/字体名/content 不再乱码失效；注释或字符串里出现 charset= 不再劫持整表解码；大文件头部截断不再误判编码
- 修复（Android）：系统深色模式下不再算法反转改写页面颜色（与 iOS/桌面一致，页面自己决定深色）；外链样式被网络权限拦截时给出可见提示并点名域名（如 fonts.gstatic.com 漏配）
- 修复（桌面）：条件请求 304 构造必抛错变 500 已修；http 外链样式表不再被混合内容拦截（与移动端口径一致，网络权限仍生效）；目录跳转保留查询参数并编码中文目录名
- 诊断（三端）：样式表/脚本/图片加载失败不再静默——iOS/Android 给出节流提示说明可能原因（外链需联网/包内缺文件），开发日志同步记录
- 兼容补齐：.scss/.less 等样式扩展名、.eot/.svgz 字体、.jsx/.tsx 脚本等 MIME 补全（三端对齐）；CORS 预检三端统一；`?download=10` 不再误伤样式表
- JS 兼容（同专项）：协议相对外链脚本与样式同修且重定向跳带 CORS 头（module/fetch/SRI 不再被重定向跳拦）；.mjs/.jsx/.tsx/.mts/.cts 脚本 MIME 三端补齐（module 严格 MIME 检查不再误杀）；GBK 编码 JS 同 CSS 正确解码、桌面补 UTF-16 识别；桌面 ServiceWorker 注册放行（PWA 预缓存 JS/CSS 不再静默失败），iOS/Android 的 SW 假 registration 补全 serviceWorker.ready 不再永久挂起 PWA 初始化；Android 未声明 storage 不再关 DOM storage 崩站（三端统一基线）；Android/桌面 SPA 深路由相对脚本同 iOS 注入 base 修复；桌面补 navigator.share（复制到剪贴板）；Notification 假对象改构造器形态、window.open('') 不再导航走自己、clipboard 空字符串写入不再必拒；304 补 CORS 头；页面未捕获 JS 错误进开发日志（不弹窗），死脚本不再无迹可查
- 测试：compat-lab 新增 CSS-01~08 与 JS-01~10（module/dynamic import/top-level await/Worker/blob Worker/eval/WASM/importmap/外链脚本失败/API 报告）语料，测试集扩至 141 项；新增 iOS CSS 兼容回归、桌面 ETag/304 回归、Android ETag/MIME 断言
- 数据兼容：不改配置与存储结构，覆盖安装保留全部数据；限制只针对真问题，不回退配置隔离
- 未验证：三端真机 CSS 场景（协议相对 CDN、GBK 样式表、dist 入口）待实测；旧 iOS 的现代 CSS 特性上限由系统 WebKit 决定（见 docs/compatibility.zh-CN.md）

## v3.25.2 — 常规更新 (iOS 3.25.2 + Android 1.23.2 + 桌面 1.17.2)

- 修复（iOS）：打开自己的 HTML 时若页面地址属于另一个配置（复制的 app:// 链接、切换前保存的恢复状态、快捷方式落地时序等），不再整页显示「403 已拒绝：跨配置访问」死页——自动切换到那个配置并打开所请求的页面（各自独立存储不变，数据不串）；指向已删除/不存在配置的链接会说明情况并给出返回主界面/回当前站点首页的入口
- 修复（iOS）：跨配置死页地址不再被存为当前配置的恢复点；旧版本已存下的跨配置恢复状态在打开时自动清除并回到站点首页，不再每次重开都回到死页
- 隔离不变：子资源/子框架跨配置读取仍被拒绝，配置间存储与文件互不可见
- 数据兼容：不改配置与存储结构，覆盖安装保留全部配置、站点与数据；Android/桌面无行为变化（版本号随版递增）
- 未验证：iOS 真机恢复/快捷方式路径待实测（逻辑与静态回归测试已覆盖对齐路径）

## v3.25.1 — 常规更新 (iOS 3.25.1 + Android 1.23.1 + 桌面 1.17.1)

- 精选已导入状态（三端）：对账只认 catalogId/appId/manifestId 等包标识，不再按配置名猜测；已导入显示真实已装版本，确认前保持待确认，桌面定时对账不再误删待确认状态
- 更新检查（三端）：竞速封顶时若仍有线路未落定，只提示「暂未发现更新（部分线路未响应）」，不再假报已是最新版；版本解析改为严格整串校验，未来日期的 stale 缓存与优选线路不再采信
- 目录竞速（三端）：serial 与 updatedAt 统一量纲比较，宽限改为封顶等待落定，旧目录不再胜过新目录；目录页消息增加来源校验，焦点环、高对比与强制色样式补齐（完整浅色主题未做）
- ZIP 与权限安全：三端压缩比上限与空 ZIP 明确拒绝；桌面校验中央目录/本地头一致性，Android 规范化重复路径，iOS 拒绝预置符号链接父级并检查写入关闭结果；权限记录缺失或损坏时回退零权限，不再静默扩权（显式确认过的未声明内容仍保留基线，损坏记录重新导入可恢复声明）
- 深链与导入：确认界面明示 HTTP/HTTPS 与明文风险；重定向跳入本机/局域网或由 HTTPS 降级 HTTP 时拒绝（iOS 为导入前复核最终目标）；桌面首屏主入口可直接选 ZIP/.stardock 并走包导入确认，iOS 权限/导入弹窗改走 modal queue
- 液态玻璃口径：iOS 26+ 为系统 UIGlassEffect 真折射材质；旧 iOS、Android 与桌面在 App 内与 README 中明示为近似实现（桌面含 SVG 位移折射，但非系统材质）
- 其他：iOS 明示不能删除最后一个配置及替代路径；桌面重命名 Escape 真正取消；Android 21 个 JVM 回归套件纳入 CI；文档版本漂移、AltStore 历史版本描述与桌面 lockfile 许可口径修正
- 数据兼容：不改配置与存储结构，旧数据零迁移；仅损坏的权限记录按零权限安全回退
- 出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布；官方目录签名私钥由作者本人保管、尚未激活
- 未验证：三端真机、iOS 26 系统玻璃实机效果、双机局域网联机、国内真网镜像速度仍待实测；测试逐项结果见 Release 说明

## v3.25.0 — 布局与交互重构 (iOS 3.25.0 + Android 1.23.0 + 桌面 1.17.0)

- 桌面布局按任务分层：首屏双主入口（导入 HTML / 星坞精选），其余导入方式降为次级组；排序/筛选/批量收进「管理」一键展开并记住选择；发送到手机/局域网联机成对沉底；仓库链接移入设置；舞台空状态给出导入/逛精选/粘贴代码三条路
- 精选页（三端）：搜索与分类改为粘性玻璃工具栏滚动常驻，卡片液态玻璃升级（渐变边缘光+指针高光），仓库链接沉底为页脚，触控目标 ≥44px
- PWA：新增底部玻璃导航（导入/已保存/备份/性能），卡片玻璃升级，空状态写明下一步
- 液态玻璃：iOS 26+ 启用系统 UIGlassEffect（真折射/色散/按压高光），旧系统保持近似并如实标注；桌面强玻璃加 SVG 位移折射+指针镜面高光+色散边缘，均衡/节能档自动降档；Android 加色散边缘与镜面光带（无系统折射材质，近似口径见 docs/design-refresh.md）
- 无障碍：减动效关动画与指针高光，降低透明度退近实心保对比，高对比提亮次级文字，焦点环常驻
- 更新检查可靠性（三端）：镜像缓存滞后时旧竞速可能在源站被问到前就下「已最新」结论；现首答后立即补发其余线路取最高版本，「已最新」须全线路确认（封顶），精选目录竞速同理取最新目录（serial/updatedAt）
- 镜像与源整理：移除长期滞后的 GitHack 源；AltStore 源版本列表补齐缺版并按版本排序，生成流程自动回填；发版后刷新镜像缓存写入检查清单
- 数据兼容：不改配置与存储结构，旧数据零迁移；新增仅本机 UI 偏好
- 测试（逐项）：桌面 npm test 全量（含新增 ui-structure 结构断言与更新竞速回归）；tools 与文档一致性结果见 Release 说明
- 出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布；官方目录签名私钥由作者本人保管、尚未激活
- 未验证：三端真机布局手感与 iOS 26 系统玻璃实机效果、双机局域网联机、国内真网镜像速度仍待实测

## v3.24.4 — 常规更新 (iOS 3.24.4 + Android 1.22.4 + 桌面 1.16.4)

- 国内镜像竞速顺序按实测健康度调整：JSDMirror 提前至备2，gcore 节点（复测三文件均断连）与 Statically（复测 10.7–21.8s）降为靠后兜底但仍参与竞速；三端更新检查/精选目录/包下载、`version.json` 镜像清单与 `tools/mirror-fetch.py` 同口径。实测为开发机网络、非国内真网，国内实际速度待回传
- 精选目录搜索增强（三端同口径）：可搜 slug 与「局域网联机/单机/旗舰」关键词，多词空格 AND；排序改为旗舰 rank → featured → 名称的确定性顺序，不再依赖目录原始顺序
- 测试（逐项）：桌面 net-core / updates 单测（含新顺序断言；updates 宽限用例偶发时序抖动，复跑通过）；文档一致性检查。发版前全量结果见 Release 说明
- 出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布；官方目录签名私钥由作者本人保管、尚未激活
- 未验证：国内真网镜像速度、三端真机目录搜索手感、双机局域网联机仍待实测

## v3.24.3 — 常规更新 (iOS 3.24.3 + Android 1.22.3 + 桌面 1.16.3)

> 条目规范（自本条起）：测试结论逐项列明实际跑过的套件与结果，
> 不再用「全量回归通过」一笔带过；未跑/未验证的明确写未验证。

- 桌面更新检查：更新源可达但无电脑版版本字段时报错/回 stale 缓存并标注，不再显示「已是最新版」；更新横幅新增「稍后」关闭键
- 桌面精选导入：第三方订阅源放行完整确认流（公网 https + SHA256 强制比对 + 非官方来源明示 + 权限确认），失败明确报错不再静默；目录页已导入标记与真实配置对账回执
- 桌面删配置：会话存储+缓存+目录逐项清理，失败进待清理日志下次启动重试回收，批量删除计数诚实；错误提示按场景文案并剥 IPC 英文包装
- 桌面落盘原子化：完整备份/截图/分享包/密钥文件改 tmp+fsync+rename；空 HTML/空入口拒绝导入；快照回滚 rename 窗口冷启先恢复 .rollback 唯一副本；backup-restore 暂存残留启动清理
- 完整备份诚实化：IndexedDB 枚举不可用/Cookie 读失败时 completeness 如实为 false 并在导出结果提示缺失；Cookie 过期统一 expires 毫秒；存储恢复先预检+留副本，失败回滚并报告（含跳过 Cookie 数）
- 桌面深链：下载流式封顶 64MB，sha256/size 钉扎解析校验、畸形整链拒绝（与 iOS 对齐）；Esc 关闭精选/Skill 弹窗，Skill 复制失败与打开外链失败有提示
- CI 门禁：新增 tests workflow（push/PR/tag 触发桌面 npm test + tools 全部测试 + iOS API 静态检查）；site-protocol 与审计回归测试纳入桌面 npm test 串联
- 文档：README.en 功能表补精选/电脑版两行；中英绝对化宣称（完全隔离/不丢数据/整站按原样跑等）改诚实口径
- 测试（逐项）：桌面 npm test（30 个测试文件串联，含新增 audit-regressions 13 项与 site-protocol）；tools test-bench-core / test-full-backup / test-stardock-cli / test-stardock-encryption / test-skill-mcp / test-stardock-conformance / test-lan-conformance；ios/tools/check_stardock_api.py。以上本地实跑结果见发版前复核
- 精选目录：已导入标记改为与真实配置对账，确认前只显示待确认，取消/失败/删配置不残留误报；目录本地状态损坏自愈不白屏；下载流式封顶
- 移动端数据安全：快照回滚保护目标快照不被清理误删、孤儿清理子集守卫防误删登录数据、回滚/备份恢复中断冷启可恢复、删除真删并验结果、清除数据等回调再报、备份完整性如实标注、恢复入队失败明确报错
- 导入收紧：空 HTML 四端拒绝；移动端单 HTML 50MB、解压总量 512MB 与桌面口径对齐；路径校验补保留名/ADS/尾随点空格/Unicode 碰撞
- PWA：本地数据损坏留存备份不静默清空、配额满明确报错不假持久化、删除确认、查看器返回先关查看器
- 出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布；官方目录签名私钥由作者本人保管、尚未激活
- 未验证：桌面真机（Mac/Win/Linux）手感、第三方精选源真实导入、完整备份跨端真机互导、双机局域网联机仍待实测

## v3.24.2 — 常规更新 (iOS 3.24.2 + Android 1.22.2 + 桌面 1.16.2)

- 分享与打包小改进：作者可选的加密分发在桌面导出、移动端分享、CLI/MCP 打包中统一可选（默认关，普通分享不变），密钥文件单独交付、每份分发指纹水印保留
- 导入体验：加密包与密钥文件先后导入均可衔接，无密钥时明确提示不中断
- 稳定性：自动同步防版本回退；全量回归通过；全站版本号同步（Android version-code 47）
- 出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布
- 未验证：Linux 版与三端真机联调仍待实测

## v3.24.1 — 地基稳固 (iOS 3.24.1 + Android 1.22.1 + 桌面 1.16.1)

- 桌面打包修复：`net-core.js` 补入 electron-builder files 清单（此前 Mac/Win/Linux 打包版启动即崩），新增 build.files 覆盖守卫测试防再漏，net-core 测试纳入 npm test 链
- Android 数据不丢：注册表 profiles.json 与 .bak 双损坏时保留 .corrupt 证据、拒绝 save 覆盖备份、跳过孤儿目录清理，不再删光真实配置站点；新增 ProfilesCorruptTest / UpdateCheckTest 并挂入 CI
- 镜像竞速贯通：JSDMirror 国内节点补齐 Android 包下载竞速、三端目录页 URL 识别与 RAW 索引修正、桌面导入白名单、`version.json` / sync-versions / mirror-fetch 清单同步七源
- 全量回归：桌面 npm test、文档一致性、标准一致性、Android JVM 地基测试全过；全站版本号同步（Android version-code 46）
- 出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布；官方目录签名私钥由作者本人保管、尚未激活
- 未验证：Linux 版与三端真机联调仍待实测；国内镜像实际速度待国内真网回传

## v3.24.0 — 国内便利化 + Linux 开发版 (iOS 3.24.0 + Android 1.22.0 + 桌面 1.16.0)

- 国内用户极简指南 `docs/china-guide.md`（三步安装、自签源、镜像与排障）+ README 国内入口；安装页微信/QQ/微博内置浏览器引导（在浏览器打开/复制链接）、三步安装、镜像一键复制、安装页二维码与首屏瘦身，分享/邀请/PWA 页同口径
- 镜像多源竞速：App 内五镜像（jsDelivr 三节点 + Statically + JSDMirror 国内节点）+ raw 源站竞速选优，`version.json` 镜像清单扩至七源（另含 GitHack，JSDMirror 位于 raw 之前；旧键兼容已发布客户端）；新工具 `tools/mirror-fetch.py`（check 竞速检查 / fetch 多源拉取 / download 断点续传+SHA256 核对 / purge 刷新缓存 / manifest 离线清单 / self-test）
- App 内国内体验：精选目录与更新检查镜像优先多源竞速、超时切换、弱网重试与首启优选线路，精选包离线缓存；三端首页/设置/目录页补主仓库 · 精选仓库 · 安装页 · 国内镜像显眼入口
- Linux 实验性开发版（桌面 1.16.0）：AppImage + deb（x86_64）随 Release 发布，定位预览调试 + MCP/CLI 工具链 + 推送到手机联调；**CI 构建、未真机验证**，已知取舍（自启动/托盘/钥匙环/Wayland/arm64）见桌面指南 Linux 一节；桌面更新检查识别 Linux 资产名
- 内核降本：iOS 导出包文本条目 deflate 压缩（本地实测约 -70%）、桌面原生 CRC32 + 单 fd 解压、Android 导出缓冲；安全口径不变（条目/总量/压缩比上限与路径校验照旧）
- 出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布；官方目录签名私钥由作者本人保管、尚未激活，目录未签名过渡期如实标注
- 源码开放（source-available）非商业许可不变：自用免费，商用需授权；全站版本号同步（Android version-code 45）
- 未验证：Linux 版真实桌面（发行版/桌面环境/AppImage 沙箱）未实测；国内镜像竞速与微信内置浏览器引导待国内真机/真网回传；三端真机联调与双机 LAN 互通仍待实测

## v3.23.0 — 标准与互通一致性 (iOS 3.23.0 + Android 1.21.0 + 桌面 1.15.0)

- `.stardock` 格式定版 + StarDock API v2 标准：一致性向量与校验工具 `tools/check-stardock-conformance.py`（格式向量 55 条、API 表面与单一真源对表），严格校验错误码 `SD-FMT-*`；普通自用/分享包仍不加密不设限，官方精选包要求不变
- LAN 协议定版：参数总表/线缆错误码收敛、向量 v2.1.0（107 条）与互通一致性工具 `tools/lan-conformance.js`；Android 补齐 approve 撞在线 id 回 `id_in_use`（含批准后复查，与桌面/iOS 同口径），已知差异登记同步移除
- Skill/MCP 接入标准定版：工具表/交接字段与代码自动对表（`tools/check-skill-mcp.py`），兼容测试集扩至 123 项
- 分享链路深化：目录/包下载镜像对冲竞速、超时中止、失败重试与首玩分阶段度量；分享页沙箱与深链哈希确认口径不变
- 精选库同步至 31 件（新增折星数独：每日题/唯一解/离线）；出于安全原因，公开上传与投稿审核通道仍关闭，精选内容仅通过官方渠道发布；官方目录签名私钥由作者本人保管、尚未激活，目录未签名过渡期如实标注
- CI 新增标准一致性门禁（Skill/MCP、格式/API、LAN、分享自测、Android LAN 单元测试），与文档一致性门禁共同防漂移
- 源码开放（source-available）非商业许可不变：自用免费，商用需授权；全站版本号同步（Android version-code 44）
- 未验证：三端真机联调与双机 LAN 互通待实测回传，静态一致性检查不等于真机互通

## v3.22.0 — 安全审计深化 (iOS 3.22.0 + Android 1.20.0 + 桌面 1.14.0)

- 四组安全修复 + 两轮交叉复审，覆盖 ZIP 解压/路径穿越、LAN 联机与 DevPush 配对、JS 桥接来源校验、精选目录真实性四大攻击面（三端 + PWA/分享页 + 工具链同口径）
- ZIP/路径：条目路径校验、符号链接/特殊文件拒绝、重复与 NFC/大小写碰撞拒绝、末级 `O_EXCL|O_NOFOLLOW` 落盘、staging 随机目录、派生路径同口径校验、打包拒绝硬链接带出根外内容、解压条目/总量/压缩比上限
- LAN/DevPush：配对码错码任何分支计数（approve 不能当猜码 oracle）、approve 每 IP+全局限流、设备 P-256 密钥签名证明、QR 秘密密封、证明前不入名单/不补历史、resume 绑已证明设备+令牌轮换、replay 不回溯入房前历史、拉黑覆盖多路径、enc 帧 AES-256-GCM + counter 防重放；DevPush 双向 HMAC 挑战后才传包体，轮换令牌密封+MAC 传输、done 未验 MAC 不落盘、明文轮换在已验明会话一律拒绝
- JS 桥接：桥绑定 profile + origin + 主框架 + 导航代次，远程顶层页/跨源子框架/弹窗/其它配置源拿不到桥；敏感能力下沉原生 tier 闸（不信任 JS authorize）；iOS 本地源不回跨站 CORS、跨站子资源拦截；桌面 host→guest 推送复检当前源、能力请求代次+nonce 双复验
- 精选目录真实性：官方条目 sha256+size 必填、畸形签名归 invalid 拦截、镜像验签失败自动试源站、缓存只存可信并复验、深链带哈希原生重下载强制比对（堵 TOCTOU）、PWA/分享页同口径验签验哈希后才播放、防回滚 serial/过期。SHA256 只证明包与目录一致，不构成真实性证明；真实性靠 Ed25519 签名，官方私钥由作者本人生成保管、绝不入仓，公钥当前保持空（待作者保管登记），目录未签名过渡期警告放行——此期间真实性只靠 TLS 与仓库账号安全，如实标注不假装已验证
- 新增威胁模型文档 `docs/threat-model.md` / `docs/threat-model.en.md`（攻击面、已堵路径与明示残余），`SECURITY.md` 已链接；未来上传分发防护预埋（上传校验门禁口径写入威胁模型），公开上传与投稿审核通道仍关闭、仅官方渠道，`published` 不可达
- 已明示残余（如实）：LAN hello 仍明文，code/none 模式防被动窃听不防主动中间人，设备证明 transcript 尚未绑定房主身份与信道密钥，首次配对须在可信网络完成，协议 v3 为后续批次；iOS network/allowlist 只覆盖主框架导航，Android WebSocket 无拦截点；父级目录 check-then-write 本地 TOCTOU 窗口（末级 O_EXCL 兜底）；加密包最终在 WebView 明文运行、离线无撤销
- 源码开放（source-available）非商业许可不变：自用免费，商用需授权；全站版本号同步（Android version-code 43）
- 未验证：三端真机联调（LAN 配对/DevPush 轮换/桥接来源拦截）与双机互联待实测回传

## v3.21.0 — 便捷开发一条龙 + 统一交接 (iOS 3.21.0 + Android 1.19.0 + 桌面 1.13.0)

- CLI 18→22 子命令：`scaffold` 模板起项目（blank/game/tool/lan，零外部资源，`--dev` 建完一键全链）、`dev` 一键 check→pack→share 并输出步数/耗时统计、`watch` 热重打包（轮询+防抖，只打包不推送）、`handoff` 统一交接（`--discover` 输出 CLI↔MCP 能力互发现地图 `stardock.capabilities/1`，交接状态 `stardock.handoff/1` 可 `--handoff-file` 落盘）；本地实测 game 模板 scaffold 约 0.19s、dev 3 步约 92ms，手工命令 3→1
- MCP 17→20 工具：新增 `stardock_scaffold`/`stardock_dev`/`stardock_handoff`，与 CLI 同逻辑同交接格式
- 桌面 1.13.0：命令面板（⌘K/Ctrl+K 搜配置+一键动作，键盘导航，禁用置灰给原因）、最近项目一键重推到手机/重新打开/打包分享、统一交接（复制 agent 指令/导出导入状态交接包/拖放导入，只含名称级状态，无路径/地址/存储/凭据）
- 手机（iOS 3.21.0 / Android 1.19.0）：剪贴板一键导入提示（Android 主页卡识别 HTML/链接、iOS 回主页弹提示且判定不读剪贴板内容；导入前仍走确认流，不静默覆盖）、最近导入一键重开、开发日志一键回传 AI（`stardock-handoff` 交接块+环境+最近导入+日志尾，脱敏截尾）、复制交接指令换工具接续
- Skill 全面同步：手机/桌面 Skill 与万能指令包写入便捷流程与 handoff v1 交接协议（字段/接续规则/安全红线），MCP/AI 闭环/桌面指南文档同步新命令
- 公开上传与投稿审核通道关闭展示的口径不变，精选内容仅通过官方渠道发布；源码开放（source-available）非商业许可不变：自用免费，商用需授权
- 未验证：剪贴板提示/最近重开/日志回传真机手感、桌面命令面板与重推真机联调待实测回传；watch 只重打包不自动推送

## v3.20.0 — 桌面端能力升级 + MCP/Skill 全面提升 (iOS 3.20.0 + Android 1.18.0 + 桌面 1.12.0)

- 桌面工作区：配置库搜索（名称/入口/来源/权限/加密，空格 AND）/排序/状态筛选、多选批量操作（快照/完整备份/清除存储/删除，逐项汇总）、可选启动恢复上次工作区（默认关，冷启动主界面口径不变）
- 桌面开发者面板四页签（控制台/存储/性能/快捷键）：存储诊断只计 Cookie 数量不回显值、性能页显示生效档与进程 CPU/内存；原生应用菜单 + 12 个快捷键（⌘K 搜索、⌘O 导入、⌘J 控制台等，Win 对应 Ctrl）
- MCP 13→17 工具：新增 inspect/diff/verify/preview_stop，Resources（spec 摘要）与 Prompts（create-app/fix-from-check/remix）；schema 驱动参数校验（非法参数 -32602）、协议版本协商、单条消息 1MB 上限
- CLI 14→18 子命令：新增 inspect/diff/verify/doctor（均支持 --json），pack 新增 --json，preview/loop 参数范围校验
- 工具链安全收紧：派生输出落允许根目录内、拒跟随符号链接写入、安全解压（条目/总量/压缩比封顶）、扫描硬上限、feedback 截断脱敏面收窄
- 桌面 Skill 与桌面指南/MCP 文档全面对齐 v3.20：五管线、性能三档温控、完整备份、API v2、MCP 接入三步与排障
- 公开上传与投稿审核通道关闭展示的口径不变，精选内容仅通过官方渠道发布；源码开放（source-available）非商业许可不变
- 未验证：桌面原生菜单/快捷键真机手感、批量导出与诊断扫描真实数据耗时待实测；移动端本版仅版本号同步

## v3.19.0 — 先进内核架构：模块化五管线 (iOS 3.19.0 + Android 1.17.0 + 桌面 1.11.0)

- 内核模块化五管线（渲染 / 存储 / 网络 / 权限 / 工具链，架构说明见 docs/architecture.md，中英双版）：四端（iOS/Android/桌面/PWA）纯逻辑核心下沉为可单测模块——iOS `HSPermissionCore.h` 纯 C 权限核心 + 性能核心扩展，Android `KernelCache`/`IoCoalescer` 与权限/本地站点管线重构，桌面/PWA 同份 `permission-cache.js`/`storage-core.js`（逐字一致断言），本地站点服务缓存化；跨端一致性契约（逐字一致 / 同语义移植 / 字节级规范）写入架构文档并纳入文档一致性检查
- 本地基准实测（开发机模型/微基准，非真机数字）：iOS 权限判定约 880×（模型口径）、写合并 50→1；Android 权限 allows 判定 296→84ns；桌面 serveSite 约 -85%、PWA 预缓存约 -92.5%；工具链 cli-pack/text 约 -93%。基准工具 `tools/bench-core` 随版提供，可复跑
- 修复 Android LAN JS 契约测试 harness 过期（桥改令牌首参后未同步，基线即红）：harness 提供导航令牌并断言每次桥调用携带令牌，37 项全过
- 安全分批暂停：本版不含安全审计新批次，仅内核架构/性能与版本号同步；既有身份边界、LAN 设备证明、DevPush 配对证明口径不变，权限缓存失效覆盖导入换包/权限确认路径、未命中默认拒绝
- 公开上传与投稿审核通道关闭展示的口径不变，精选内容仅通过官方渠道发布；源码开放（source-available）非商业许可不变：自用免费，商用需授权
- 未验证：真机帧率/发热/耗电、内核管线真机手感与三端互连待实测回传；上述指标为本地基准，不宣称真机改善数字

## v3.18.0 — 内核性能三档 + 智能温控 (iOS 3.18.0 + Android 1.16.0 + 桌面 1.10.0)

- 四端（iOS/Android/桌面/PWA）统一性能模式：用户三档「性能 / 均衡（默认）/ 节能」+ 智能温控开关（默认开）。温控只能往下压、永不越过用户选择往上提，用户档位本身不被改写；降档立即生效，恢复带迟滞 stepwise 升回，避免阈值附近反复横跳。性能模式只治理壳自身开销（玻璃、动画、缓存、后台任务、预渲染），不限制导入页面帧率/脚本；按键、返回语义、数据安全、配置隔离三档一致。语义与验收口径见 docs/perf-modes.md
- iOS：纯 C 性能核心 `HSPerformanceCore.h`（宿主单测覆盖）+ 全局/每配置档位；性能档原生动画放开至 120Hz（`CADisableMinimumFrameDurationOnPhone` + frame-rate range）、均衡 60fps、节能 30fps 且无实时模糊/常驻动画；URL 缓存预算、装饰缓存上限随档；WebContent 预热、本地站点字符集缓存减重复 IO。温控：fair 至少均衡、serious/critical 节能（critical 清装饰缓存/跳过快照），低电量至少均衡且变化实时监听，恢复每步驻留 20 秒
- Android：`PerfPolicy` 纯逻辑三档 + 设备能力封顶；热状态监听（API 29+，moderate 至少均衡、severe 及以上节能、critical 及以上跳过快照；API 28 退化为省电信号）、省电模式广播实时监听；节能关玻璃模糊/装饰动画/媒体自动播放、后台暂停页面定时器，离屏预渲染与快照宽度随档
- 桌面/PWA：同份 `perf-core.js` 策略表 + 调速器（单测断言两份逐字一致）；桌面启动期按档注入 Chromium 内核开关（GPU 光栅化/光栅线程/零拷贝/磁盘缓存/JS 堆上限，重启完全生效）、后台窗格节流、节能 5 分钟冻结空闲后台窗格、运行/窗格上限与列表分页随档；智能温控采样系统热状态/CPU/电池状态自动降档恢复
- 安全分批暂停：本版不含安全审计新批次，仅性能/温控与版本号同步；既有身份边界、LAN 设备证明、DevPush 配对证明口径不变
- 未验证：真机帧率/发热/耗电基线、热模拟降档手感、120Hz 实机表现待实测回传；对外只宣称已实现分档与降档策略，不宣称具体改善数字

## v3.17.2 — 安全审计第二批：LAN 设备证明统一 + DevPush 配对证明 (iOS 3.17.2 + Android 1.15.2 + 桌面 1.9.2)

- LAN 设备身份三端统一为 `device-proof` 一套语义：hello 带 devicePub，房主只回 enc-hello 并扣留 welcome/成员表/resumeToken/replay，密封 enc-ack 内 ECDSA 设备证明（transcript 绑 peerId 与双握手 nonce）验过才入席；QR/code/approve/trusted/resume 全路径同门控，批准并信任延后到证明验过才登记，resume 席位绑已证明设备（token 单独不够），拉黑全路径生效，角色房主指派、观战延迟有界。旧端无此 cap 降级配对码/QR/手动批准，永不自动信任（旧桌面 trust-challenge、旧 iOS hello 签名变体已移除）
- DevPush 热同步改 pair-auth-v2 双向 HMAC 挑战应答：配对令牌永不在线上回传，手机与电脑互相证明后才传包体；令牌 90 天过期、每次授权成功轮换，过期/旧授权热推失败关闭须手动重新配对，伪造手机/伪造 done 不能骗包体或覆盖令牌，直推只许局域网地址。旧电脑热推降级手动确认；新电脑推旧手机热推失败、手动不受影响
- 桌面 discoverLAN 只向已绑定应用披露房间摘要，未绑定/他应用回空摘要
- 公开上传与投稿审核通道关闭展示的口径不变，精选内容仅通过官方渠道发布
- 未验证：三端真机互连（trusted/QR/resume）与真机热同步待实测回传；本批为审计第二批，后续批次继续

## v3.17.1 — 安全审计第一批：身份边界 (iOS 3.17.1 + Android 1.15.1 + 桌面 1.9.1)

- 身份边界（四端+PWA）：内容能力桥只属于本配置自己的源与主框架——iOS 绑 profile+app:// 源+主 WebView+主框架+导航代次，弹窗/精选页为独立身份无桥；Android 每导航铸 256 位令牌只进本地源主框架闭包，远程页/子框架拿不到，异步回执绑 profile+源+代次；桌面桥绑 profile+sdock 源+partition，远程页不暴露 StarDock/StarDockLAN，跨配置 sdock 读取与导航拒绝；PWA 权限记录改以内容 SHA-256 为键（manifest.id/标题自报不再继承授权），postMessage 绑随机 token+iframe 来源，新增敏感权限默认不授予
- tier 下沉原生/主进程：once/session/always 在能力真正执行处裁决（直调 sdCall、剪贴板、定位、下载、LAN、媒体/传感器等），JS authorize() 仅为预问，绕过它不改变结果；剪贴板读取统一确认门，无静默读取路径；session 批准键含 profile+源+权限，不跨配置串用
- CORS/跨站收紧：本地站点文件只对本源回 Access-Control，远程页跨源 fetch、跨站子资源/iframe 嵌入本地站一律拦截
- 公开上传与投稿审核通道关闭展示的口径不变，精选内容仅通过官方渠道发布；普通自用/分享包照常不限制
- 未验证：真机远程 iframe/弹窗/切配置场景手感待实测回传；本批为审计第一批，后续批次继续

## v3.17.0 — 完整备份 + 小组件四端 + 联邦签名 (iOS 3.17.0 + Android 1.15.0 + 桌面 1.9.0)

- 完整备份（`stardock-full-backup` v1，规范 docs/full-backup.md）：站点文件 + localStorage + IndexedDB + Cookie + 配置元数据一包可移植，三端+PWA 导出/导入恢复，共享核心 api/backup-core.js 四端同份；包内含登录数据，导出/恢复前明示确认。诚实边界：Android 须当前配置已打开站点、Cookie 按站点源采集（completeness 如实标注）；PWA 读不到 HttpOnly Cookie；iOS 16 及以下非当前配置须先切换。往返测试：桌面 Node、Android JVM、tools CLI 全过；真机互导待实测
- 小组件：Android 真 AppWidget（推送刷新、点按直达、pin 请求）、桌面置顶小窗、PWA manifest widgets（Edge/Windows）、iOS WidgetKit 扩展源码 + macOS 条件构建（需 App Group，Linux 包如实 false）
- iOS 快捷方式：动态长按菜单 + NSUserActivity 捐赠 + 快捷指令引导；App Intents 源码待 Xcode target。iOS NFC：CoreNFC 真实现，签名带 NFC entitlement 才报告可用
- 后台同步系统级：iOS BGTaskScheduler、Android JobScheduler 周期任务（无 AndroidX 链，WorkManager 同一系统服务）、桌面主进程常驻+托盘+可选登录启动、PWA SW sync/periodic；`register(tag, opts)` 支持周期/约束/https 端点，新增 `unregister/list/onSync`
- 联邦签名：官方签名信任锚与客户端验签强制/警告分级（三端精选页+自测+文档 docs/federation-signing.md）
- 未验证：真机小组件放置手感、BGTask/Job 实际唤醒时机（系统决定）、带 entitlement 签名的 NFC/WidgetKit 实机、完整备份真机互导与登录态恢复

## v3.16.1 — 发布口径调整 (iOS 3.16.1 + Android 1.14.1 + 桌面 1.8.1)

- 出于安全原因，公开上传与投稿审核通道关闭展示：精选页/安装页/README/App 内精选页隐藏投稿与订阅第三方源入口并标注暂停，精选内容仅通过官方渠道发布
- 普通自用/分享包照常不限制；反馈通道（Bug/功能/联机/Android 测试/商业授权）照常

## v3.16.0 — AI 闭环补齐与快照回滚 (iOS 3.16.0 + Android 1.14.0 + 桌面 1.8.0)

- AI 创作闭环补齐：截图推断（主色/themeColor/方向）、不兼容 API 专项检测（并入 check 门禁）、GitHub/Vite/React 导入（dist 打包/绝对路径改相对/未构建拒绝）、Fork/Remix 来源链（provenance forkedFrom*）、日志+截图 feedback 反馈包回传 AI、loop 一条龙；MCP 扩至 13 工具并修复 stdout 协议污染
- 版本快照/回滚/数据导出三端齐：Android 与 iOS 新增多版本快照（保留 5、回滚交换语义、回滚可再回滚）与站点 ZIP 导出，Web 存储（localStorage/IndexedDB）无可移植格式，包内如实标注 storageExported=false
- LAN 附近批准原生 UI 接线：Android/iOS 房主弹窗批准/批准并信任/拒绝，允许开关与信任设备持久化（默认关防骚扰）
- 修复：iOS HSLAN 脱敏污染行致编译失败、Compat lab MED-01 编解码降级门禁、Android LAN 向量测试、crypto 交叉验证编译清单、iOS 本地化缺键与蓝牙用途说明
- 兼容集 97 项、API v2 细粒度权限、LAN 社交化、旗舰+联邦目录随本版一并发布（此前主干已落地）
- 现行 PolyForm Noncommercial 不变；未验证：真机快照回滚/LAN 批准弹窗手感、桌面 DMG/EXE 模拟器外实测待回传

## v3.15.0 — 分享零门槛 (iOS 3.15.0 + Android 1.13.0 + 桌面 1.7.0)

- 分享零门槛：分享链接「立即玩（免安装）」浏览器内下载解包沙箱运行（镜像优先、加密包引导装 App、联机件单人试玩标注、用时显示），装了星坞深链导入保存进度；PWA `?id=/?url=` 打开即玩，60 秒标准实测见 docs/share-card.md
- 兼容公开测试集 81 项/12 类目、StarDock API 版本化规范与权限审计设计、LAN 社交路线与邀请协议、AI 创作闭环 CLI+MCP 雏形、旗舰 10 名单与联邦目录协议
- 现行 PolyForm Noncommercial 不变
- 未验证：真机微信/Safari 分享试玩手感待实测

## v3.14.2 — 权限缺口与文档清漂移 (iOS 3.14.2 + Android 1.12.2 + 桌面 1.6.1)

- 权限缺口修复：普通 ZIP/裸 HTML/文件夹/粘贴/分享/深链等未声明内容导入统一权限确认，明示默认限制与「不是完整沙箱」边界；未声明默认拒绝 lan/camera/microphone/location/clipboard/downloads/notifications，仅 network+隔离 storage 基线（确认时明示），无 manifest 不再比声明包权限更高
- 文档版本漂移清零：子目录 README/docs 同步当前版本，历史报告标注历史快照；一致性检查扩展覆盖子目录与 docs，过期口径 CI 拦截
- 仓库 Topics 去掉 open-source，改 source-available + noncommercial；全站口径：源码开放（source-available，非 OSI 开源），个人自用免费，商业使用需作者书面授权

## v3.14.1 — 微信与分享导入修复 (iOS 3.14.1 + Android 1.12.1 + 桌面 1.6.0)

- 微信导入：微信里点开文件 →「用其他应用打开」→ 选星坞即可导入；微信转发常丢扩展名或带临时后缀（`file.html.1`、`mmexport` 时间戳、无扩展名、`.zip.1`/`.html.tmp`），双端按内容嗅探识别 HTML / ZIP / `.stardock`（ZIP 魔数与 HTML 特征优先于扩展名），识别不了明确报错且不改动原站点
- 分享/打开方式/深链导入默认新建配置：外部来源进来的文件预选「新建配置导入」并预填名称，不再默认覆盖当前配置（仍可改选覆盖；`.stardock` 权限确认照旧，失败/取消回滚新建配置）；App 内导入保持进入当前配置
- 含此前未单独发布的 v3.13.0 主屏幕快捷方式直达配置与 v3.14.0 适配能力全面加深（桌面 1.6.0 虚拟安全源、Android 自签证书/剪贴板桥等、iOS canShare/外链桥等，详见下方两条）
- 未验证：微信真机转发各形态（iOS/Android 各厂商）待实测回传

## v3.14.0 — 适配能力全面加深 (iOS 3.14.0 + Android 1.12.0 + 桌面 1.6.0)

- 桌面 sdock:// 虚拟安全源服务层：现代构建产物（ES module/fetch/Worker/WASM/绝对路径/SPA 路由）不再白屏；guest 桥改 contextBridge，StarDockLAN/StarDock 页面可见；ZIP 中文名 GB18030 嗅探
- Android：自签证书确认框 + BasicAuth、剪贴板桥常开、window.open 外链不顶掉应用、SW 假 registration、旧 WebView 内核分级提示（<105）+厂商版本名 UA 兜底、入口评分与 xhtml 识别、目录 301/SPA 导航回退/大小写回退
- iOS：canShare、Notification/vibrate/SW 守卫、window.open 外链桥、剪贴板桥常开、MIME 补齐、本地资源 no-cache 防重导入吃旧版
- 兼容实验室 examples/compat-lab 33 项自测；机型矩阵与残余限制见 docs/compat-deepening-2026-12-25.md
- 未验证：真机矩阵（各厂商 WebView/iOS 多版本）待兼容实验室回传

## v3.13.0 — 主屏幕快捷方式直达配置 (iOS 3.13.0 + Android 1.11.0 + 桌面 1.5.0)

- 新增直达深链 `stardock://open?profile=<配置ID>`：点开直接进该配置的 HTML（冷启动直达、数据隔离保持），配置已删除时明确提示快捷方式失效
- Android：配置菜单「添加到主屏幕」一键固定快捷方式（包图标+配置名），桌面不支持固定时降级动态快捷方式引导拖出；删配置自动失效对应图标
- iOS：系统不允许 App 直接放主屏幕图标，配置长按菜单「添加到主屏幕」提供复制直达链接 + 「快捷指令」打开 URL 引导步骤；无 Swift/App Intents 构建链，官方动作后续再评估
- 未验证：真机主屏幕图标点击手感与各家安卓桌面固定弹窗需实测

## v3.12.0 — 分享卡与内容能力 API (iOS 3.12.0 + Android 1.10.0 + 桌面 1.5.0)

- 分享卡 + HTTPS 落地页：精选/配置一键生成海报卡（图标/名称/作者/二维码）与分享链接，接收方在聊天软件里先看懂再决定；有星坞深链一键导入（仍弹权限确认），没星坞看预览装 App/PWA；本地内容链接只含预览、文件需另发 .stardock 包，如实标注不假装直达
- 内容能力 API `window.StarDock` 三端同形：capabilities/haptics/vibrate/keepAwake/device/share/openExternal，不支持如实返回 false，限频防滥用，规范见 docs/capability-api.md
- Android .stardock 打开方式/MIME 注册补齐，分享菜单能选到星坞；桌面补齐 stardock://import?url= 深链承接（来源明示+权限确认）
- 未验证：真机分享卡手感与扫码落地需实测

## v3.11.2 — 三端加密互验 (iOS 3.11.2 + Android 1.9.2 + 桌面 1.4.2)

- 三端 AES-GCM 标准测试向量互验与 LAN nonce 对齐（详见该版提交）

## v3.11.1 — 版权水印与官方源溯源 (iOS 3.11.1 + Android 1.9.1 + 桌面 1.4.1)

- 全部历史 Release 说明补版权水印与官方源地址（包本体不重打，哈希不变）；精选旧包补 provenance 官方源说明。
- App 精选页校验官方目录声明，非官方源明确标注；目录与加密密钥只走官方渠道。
- DMCA 投诉模板与证据包流程文档。


## v3.11.0 — 精选库进 App 内（iOS 3.11.0 / Android 1.9.0 / 桌面 1.4.0）

- 三端 App 内「星坞精选」页：液态玻璃卡片（图标/名称/作者/版本/权限/联机标记）、搜索筛选、详情、一键导入
- catalog 镜像优先（jsDelivr → raw → 离线缓存），国内访问兜底；下载镜像优先 + SHA256 校验 + 导入权限确认
- 已导入标记与更新提示；AI 功能后续再加，本版不内置 AI

## v3.10.2 — 官方精选包加密与性能治理（iOS 3.10.1 / Android 1.8.2 / 桌面 1.3.1）

- 官方精选包加密（仅上架精选启用，普通自用/分享包不加密不设限）：AES-256-GCM 分块、每份独立密钥与水印、设备绑定可选、复制到另一端无授权失效；诚实边界：HTML 运行时明文可见，加密提高盗用成本与泄露溯源，非绝对不可破
- 三端性能治理：启动懒加载、导入流式、玻璃降开销、列表虚拟化/有界缓存

## v3.10.1 — Android 正式签名迁移（iOS 3.10.0 / Android 1.8.1 / 桌面 1.3.0）

- Android 自 1.8.1 起改用正式 release 签名（RSA 4096，有效期至 2056 年，SHA256 指纹 6C:B3:…:C1:A9），CI 经 GitHub Secrets 注入，私钥不进仓库
- ⚠️ 旧 debug 签名版需卸载后装正式版（数据不保留，正式签名迁移时）；此后覆盖升级保数据
- iOS / 桌面无功能变更，沿用 3.10.0 / 1.3.0

## v3.10.0 — LAN v2 加密与续传（iOS 3.10.0 / Android 1.8.0 / 桌面 1.3.0）

- LAN v2 能力增补（wire v=1 不变，caps 协商 `enc/replay-log/chunk`，规范见 `docs/lan-protocol.md` §12）：ECDH P-256 + HKDF-SHA256 + AES-256-GCM 加密帧（counter 防重放），与旧端明文互通
- 信任分级如实标注：扫码加入（二维码 128-bit 秘密）= 加密已验证；手动 4 位码 = 加密未验证（防被动窃听、防不了主动中间人）；旧端 = 明文。房主可开启「仅加密」拒绝明文加入（`enc_required`）
- 断线补发：房主 seq 环形日志（500 条/2MB），重连带 `lastSeq` 补缺口，缺口外 `need_snapshot` 触发全量同步；超大帧传输层 chunk 分片（≤8MB），大 snapshot 不再受 256KB 单行限
- DevPush 断点续传：分片位图/offset 只补缺片、扫码 HTTP Range 续下，旧接收端自动降级整包；全包 sha256 校验不变
- 协议文档双语升 v2 章节，固定测试向量入 `docs/lan-test-vectors.json` v2 组；三端自动化测试覆盖加密往返/重放拒绝/补发去重/chunk 重组/续传
- 未验证：真机跨端互通（iOS↔Android↔桌面实机）尚未实测，自动化向量与本机回环测试通过不等于真机互通已确认

## v3.9.5 — 国内访问兜底（iOS 3.9.5 / Android 1.7.5 / 桌面 1.2.5）

- 三端更新自检兜底链：GitHub API → jsDelivr 镜像 version.json → raw version.json，全部失败才报失败，无网静默不误报
- version.json 随发版自动同步；精选库/内容包下载镜像优先、失败回源

## v3.9.4 — 三轮轮审修复（iOS 3.9.4 / Android 1.7.4 / 桌面 1.2.4）

- 崩溃/安全/交互/桌面遮罩三轮轮审全部 P0/P1 修复，最终无 P0/P1 残留；汇总见 `docs/crash-audit-2026-12-25.md`
- iOS：ZIP 越界/死循环/尺寸撒谎、类型混淆（脚本桥/LAN/DevPush）、限读+净化、导入原子提交+启动恢复、队列有界、熔断、accept 背压
- Android：渲染进程崩溃重建、深嵌套 JSON 防护、swap 原子化+www_prev 恢复、accept 限流、确认与内容同源校验（堵确认绕过）、CRC32 校验
- 桌面：更新站点失败保旧站、注册表净化+.bak 回退、全局异常兜底、renderer/guest 崩溃恢复、manifest 门控+权限确认、舞台遮罩/窗格偏移修复
- DevPush 配对令牌三端闭环：自动同步免确认需令牌，冒名降级手动确认；pack-stardock 符号链接/限额收紧
- 三端新增崩溃回归测试（含 ASan+UBSan）；未修 P2/P3 与待真机项见审计汇总
## v3.9.3 — 官方默认 .stardock + 分享可溯源（iOS 3.9.3 / Android 1.7.3 / 桌面 1.2.3）

- 格式口径：官方默认 .stardock；HTML 照常不限制；官方精选上架须 .stardock；App 内分享默认打包 .stardock；Skill 默认交付 .stardock
- manifest 新增 provenance 溯源（author/source/sharedBy/sharedAt/packageSha256/parentSha256），规范全内容哈希，导入确认显示来源，哈希不一致警告，旧包来源未知照常导入
- 桌面分享/发送注入 provenance 并校验；移动双端导入弹窗显示溯源；tools/pack-stardock --provenance

## v3.9.2 — Skill 一句话安装（iOS 3.9.2 / Android 1.7.2 / 桌面 1.2.2）

- 三端 App 内「Skill 中心」（设置/关于）：内置手机/电脑 Skill 列表，一键复制安装指令、分享、打开仓库 Skill 页；中文默认双语
- 深链 `stardock://skill/stardock-mobile|stardock-desktop` 直达对应项并弹确认，不静默安装
- `.stardock-skill` 文件导入：解析 manifest 显示名称/版本/平台确认，确认后展示 SKILL.md 并提供复制/分享，不执行代码（规范见 `docs/skill-center.md`）
- 一句话安装指令、扫码直达、.stardock-skill 单文件包（docs/skill-import.md）

## v3.9.1 — LAN 方言收敛（iOS 3.9.1 / Android 1.7.1 / 桌面 1.2.1）

- 修复桌面建房 + Android 加入必失败（welcome 缺 v）、lan-party.html 移动端发不出消息（state 形状不一致）
- iOS 房主配对码限流、异步写 + 背压、心跳统一；三端自动重连 + resumeToken、错误码统一
- 联机示例库 6 件与路线图/FAQ 文档入仓；Android 边缘内滑 P1 修复
- 协议标准文档与测试向量（53 条）入仓，桌面向量认证 55 passed

## v3.9.0 — 电脑开发→手机直接导入一条龙（iOS 3.9 / Android 1.7 / 桌面 1.2）

- 桌面「发送到手机」：HTML/ZIP/文件夹/.stardock 自动打包（manifest 自动生成），mDNS 发现手机一键推送、手动 IP 与扫码一次性链接三兜底，记住上次设备/项目，文件变化热同步
- 手机接收：前台广播 `_stardock-dev._tcp`，确认（名称/来源/大小/权限）后才接收，SHA-256 校验，导入立即打开，同项目覆盖保数据；扫码 `stardock://import?url=` 同流程；已授权热同步自动刷新
- 组网可靠性：发现失败 AP 隔离/防火墙引导、超时重试、校验失败可重试、本地网络权限引导
- 试验性、仅局域网明文传输；真机同网推送待实测


All notable changes to this project are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/).

## Desktop LAN convergence detail (shipped in v3.9.1, desktop 1.2.1)

- **Desktop LAN protocol convergence (v1 + v1.1 backward-compatible)**:
  `welcome` now carries `v/id/host/caps/resumeToken` (fixes desktop-host +
  Android-joiner), `peers[]` carries `host/away`, relayed `msg` carries
  `fromName`, directed-to-self loops back locally, `hello.id` validated,
  heartbeat unified 10s/30s with `ping ts`/`pong` echo, pairing-code
  cooldown replies `rate_limited`, app-message limit unified at 300/s
  (token bucket, burst 600), manual join validates private LAN addresses
  (`not_lan`), incompatible discovery rooms are marked upgrade-needed.
- **Auto-reconnect + resume**: resumeToken code-free seat recovery (90s
  `away:true` seats), joiner backoff 1/2/4/8/15s over a 120s window,
  `state:'reconnecting'`, bounded send queue (≤100), sync hook events,
  `bye` reasons, full error-code table.
- **Spec + vectors**: `docs/lan-protocol.md` / `.en.md` upgraded to the
  single normative spec (MUST parameter table, schemas, JS API contract,
  state-sync patterns, compatibility matrix, changelog); `docs/lan/`
  drafts marked non-normative; `docs/lan-test-vectors.json` in repo with
  desktop vector certification (`desktop/test/lan-vectors-test.js`).
- **Example**: `examples/lan-party.html` uses the canonical state shape
  (with a legacy-shape shim), shows reconnecting/away, batches drawing.

## [v3.7.0] - 2026-12-25

Desktop release (fifth version). Desktop app version 1.0,
iOS 3.6 / Android 1.5 unchanged.

- **Desktop (Mac DMG + Windows EXE)**: Electron app in `desktop/` —
  import HTML/ZIP/folder, multi-profile isolated storage, cold start
  to home, suspended-page snapshot preview with expand/collapse,
  Chinese-default bilingual UI, liquid-glass styling.
- Developer phone simulation: device presets with Dynamic Island /
  notch / punch-hole, portrait/landscape, safe-area simulation,
  side-by-side sizes, file-watch auto reload, console panel,
  screenshot export.
- **Experimental LAN**: desktop implements protocol v1
  (mDNS `_stardock._tcp` + TCP newline-JSON + 4-digit pairing code,
  manual IP fallback), interoperable with phone builds by protocol;
  plaintext on LAN, do not send sensitive data on public Wi-Fi.
- Packages are unsigned / not notarized; see
  docs/desktop-guide.zh-CN.md for first-open steps.

## [v3.6.0] - 2026-12-25

Experimental LAN multiplayer release. iOS app version 3.6,
Android app version 1.5.

- **Experimental / 试验性** LAN rooms: create or join a room on the
  same Wi-Fi with a 4-digit pairing code; mDNS/Bonjour (iOS) + NSD
  (Android) discovery, TCP newline-JSON host relay, iOS <-> Android
  interoperable protocol v1 (docs/lan-protocol.md), reserved for the
  future desktop DMG/EXE builds.
- Pages get a `window.StarDockLAN` JS API (send/broadcast/onMessage/
  peers/state) for synced state and multiplayer mini-games; bundled
  example examples/lan-party.html (chat + synced drawing + click race).
- Plaintext on the local network by design in v1 — do not send
  sensitive data on public Wi-Fi. Host leaving ends the room.
- Research and expert design/security reports in docs/lan/.
  第四版试验性局域网组网联机：建房/加入、配对码、多设备同步、
  联机示例；明文传输，公共 Wi-Fi 勿传敏感数据。
- Android build remains only lightly verified on an emulator;
  potential issues may exist — community real-device testing
  invited / Android 版仅经模拟器轻度验证，可能存在潜在问题，
  邀请社区真机测试反馈。

## [v3.5.0] - 2026-12-25

Screen adaptation release. iOS app version 3.5, Android app version 1.4.

- Dynamic Island / notch / punch-hole safe-area handling on both
  platforms; dock avoids cutouts, corners and home indicator;
  rotation relayouts live without reloading the page.
- Three display modes, user-selectable and remembered per profile:
  safe-area (default) / fullscreen immersive (three exit paths,
  dock fades to 18%) / fullscreen + status bar (auto contrast).
- Fine tuning: four-edge margins with sliders, steppers, live
  preview, snap, double-tap reset, 5s undo; negative (into safe
  area) values behind an advanced toggle with warnings; settings
  stored per profile x orientation; new profiles never inherit
  immersive mode.
- Pages receive viewport-fit=cover plus --stardock-* CSS variables
  and screen events describing mode and insets.
- Foldable / tablet / split-screen breakpoints with max content
  width; hinge-zone avoidance on Android (sensor-based, to verify
  on real hardware).
- Expert panel spec and report in docs/screen-fit/.
  第三版屏幕适配：灵动岛/刘海/挖孔避让、三显示模式自由选择、
  四边微调实时预览、按配置独立保存、折叠屏/平板初步适配。
- Android build remains only lightly verified on an emulator;
  potential issues may exist — community real-device testing
  invited / Android 版仅经模拟器轻度验证，可能存在潜在问题，
  邀请社区真机测试反馈。

## [v3.4.1] - 2026-12-25

Suspended-section expand/collapse. iOS app version 3.4.1, Android 1.3.1.

- Home suspended-preview section can be expanded/collapsed from its
  title row (liquid-glass pill + chevron, spring animation); collapsed
  shows only the title row with count, no placeholder space.
- Expand/collapse state is remembered across cold starts (default
  expanded); no suspended pages = section fully hidden as before.
- Bilingual labels (Chinese default), accessibility labels synced.
  主界面挂起预览区可展开/收起，收起只显示标题行+数量，状态记住。

## [v3.4.0] - 2026-12-25

Performance + compatibility release. iOS app version 3.4, Android app version 1.3.

- Package size: iOS IPA 1.97 MB -> 0.55 MB (-72.3%, icon/launch image
  quantization, strip, -Os); Android APK 581 KB -> 175 KB (-69.9%,
  dead legacy icons removed, adaptive icon quantization, R8).
- Cold start: iOS sync IO moved off main thread / deferred; Android
  WebView + dock lazily created (Home first).
- Liquid glass cost tiers with automatic downgrade on older devices;
  fewer layers, shadowPath, draw caching.
- Suspended-page preview: snapshot thumbnail cards on Home
  (title/profile/time), multi-suspend list, resume or close;
  snapshots compressed, local-only, cleaned on close/exit.
- Interaction polish: dock elastic animation, haptics, transitions,
  edge-reveal sensitivity, mis-touch guards.
- Compatibility: Android blob/data download bridge, injection script
  aligned with iOS, CORS/MIME, accept/capture file picker,
  geolocation timing fix, GBK sniffing; iOS watchPosition/clipboard
  receipt fixes. See docs/compatibility.zh-CN.md.
- Layout expert panel P0 fixes: touch targets, contrast, screen-reader
  labels, Dynamic Type, WindowInsets, clear-data confirmation.
  See docs/layout-spec.zh-CN.md.
- Android build remains only lightly verified on an emulator;
  potential issues may exist — community real-device testing invited /
  Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。

## [v3.3.1] - 2026-12-25

iOS app version 3.3.1, Android app version 1.2.3.

- Cold start lands on Home (guide/profiles) instead of auto-jumping
  back into the last HTML page; hot resume keeps the page. Data is
  kept; Home offers "Continue Last Page" / 「继续上次页面」.
- Leaving a page now offers Suspend vs Exit (bilingual, Chinese
  default): Suspend keeps the exact page state for one-tap resume
  from Home (survives process kill, Home shows the suspended entry);
  Exit closes the page after flushing data (localStorage/cookie/
  profiles kept), reopening from the site home next time. Cancel
  stays on the page.
- Android build remains only lightly verified on an emulator;
  potential issues may exist — community real-device testing invited /
  Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。

## [v3.3.0] - 2026-12-25

Polished-packaging release. iOS app version 3.3, Android app version 1.2.1.
Bundle/package IDs unchanged — installing over an existing copy keeps
profiles and data. / 精致化包装版：iOS 3.3、Android 1.2.1，覆盖安装保留
配置与数据。

### Changed

- Repository front page redesigned: brand hero, badges, feature cards and
  UI design mockups (labeled as mockups, not device screenshots) in both
  README.md (Chinese, default) and README.en.md; download table updated
  to iOS 3.3 / Android 1.2. / 仓库门面焕新：中英 README 同步加入品牌头图、
  徽章、功能卡片与界面设计稿（已标注「设计稿，非真机截图」），下载表更新
  至 iOS 3.3 / Android 1.2.1。
- Docs visual unification: signing guides and Android testing checklist
  retitled to 星坞 StarDock with consistent language-switch links;
  language-fallback wording corrected to Chinese (default). /
  docs 视觉统一：自签指南与 Android 测试清单标题统一为星坞 StarDock，
  语言切换链接格式一致；语言回退口径修正为回退中文（默认语言）。
- Liquid Glass overhaul (both platforms): 135° gradient fill (no flat
  fills), 140° five-stop specular edge, 115° sheen layer, inner
  highlight/shadow volume, elastic dock morph with staggered buttons,
  press feedback, deep-navy gradient + dual glow, light/dark sets.
  Android API 31+ gets real backdrop blur + 185% saturation via
  RenderEffect; API 28–30 degrade to translucent glass. /
  液态玻璃攻坚：渐变透色填充、镜面渐变描边、斜向光泽、内阴影体积、
  悬浮坞弹性形变与按键错峰、深浅两套参数逐页落地。

### Fixed

- Android glass edge now truly 1dp (was 1px hairline on dense screens);
  dialogs get specular gradient edges; light-mode dock adapts.
- No functional regressions: button wiring, import picker, data-safe
  exit/flush, multi-profile isolation and localization verified against
  the previous release by independent QA + regression diff.

### Notes

- Android build remains only lightly verified on an emulator; potential
  issues may exist — community real-device testing invited /
  Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。
- iOS still ships as an unsigned IPA; sign with your own certificate or
  free Apple ID (Feather / SideStore / KSign, see `docs/signing-guide.md`).

## [v3.2.3] - 2026-12-25

Renamed to 星坞 StarDock (bundle/package IDs unchanged, upgrade keeps data).
iOS app version 3.2.3, Android app version 1.1.3.

- Back / Home exit buttons on both platforms; exiting never clears data,
  state is flushed before exit/profile switch/background and restored on reopen.
- Fixed Android crash when adding a profile (restart mechanism replaced,
  atomic profile storage, crash log in self-check page).
- Chinese is the default language; UI follows system language and falls
  back to Chinese for other languages.
- New app icon (cream origami star, mint scarf, liquid glass).
- Android build remains only lightly verified on an emulator; potential
  issues may exist — community real-device testing invited /
  Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。

## [v3.1.0] - 2026-12-25

First public open-source release. iOS app version 3.1, Android app version 1.0.

### iOS 3.1

- In-app import of HTML / ZIP whole site / folder / URL / clipboard / pasted
  code; permissive file picker so `.html` files are always selectable.
- Multi-open profiles with fully separate storage.
- Liquid-glass floating dock: native buttons, auto-hide / always-show /
  fully-hidden modes, drag to either edge.
- Simplified Chinese + English UI, follows system language.
- Self-check operation log for bug reports.
- Ships as an unsigned IPA; sign with your own certificate
  (see `docs/signing-guide.md`).

### Android 1.0 (experimental)

- Feature-aligned Android counterpart: in-app import, full parsing,
  multi-open profiles with separate storage, glass dock, bilingual UI.
- **Only lightly verified on an emulator (plus limited real-device
  feedback); potential issues may exist — community real-device testing
  invited / 仅经模拟器轻度验证（及少量真机反馈），可能存在潜在问题，
  邀请社区真机测试反馈**
  (see `docs/testing-android.md`).
- Debug-signed APK for direct install testing.
