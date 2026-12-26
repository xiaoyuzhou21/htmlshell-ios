# 星坞 StarDock for Android — HTML 运行空壳（在手机上运行本地 HTML）

> ⚠️ **实验版 — Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。**
> 请在 GitHub 反馈问题（机型 / Android 版本 / 问题描述）：
> https://github.com/xiaoyuzhou21/htmlshell-ios

空壳 App：默认是空的，HTML 全部在 **App 内导入**，不用电脑、不用重新
打包。与 iOS 版功能对齐的 Android 同步版。当前版本：iOS 3.24.3 / Android 1.22.3 / 电脑版 1.16.3（Release `v3.24.3`）。

**语言策略：中文是默认语言。** App 跟随系统语言——系统中文→中文，
系统英文→英文，中英之外的系统语言回退中文（默认 `values/` 为中文，
`values-en/` 为英文）。

## 功能

- **App 内导入** — 文件选择器选 `.html`/`.htm`/`.zip` 整站（SAF `*/*`
  保证文件可选，选后校验扩展名）；ZIP 解压含路径穿越防护、中文文件名
  GBK 回退、自动找 `index.html`、staging+回滚（失败不破坏原站点）。
  另有粘贴代码、链接导入兜底。
- **全解析** — 虚拟 HTTPS 源 `https://app.htmlshell.local/` 托管整站，
  相对路径、fetch、localStorage、ES modules、媒体 Range 拖动可用；
  JS 弹窗、文件上传、下载（到下载目录）、全屏视频、定位/相机/麦克风
  权限齐全。
- **App 内多开，单独存储** — 新建/切换/重命名/删除配置；每配置独立
  文件目录 + 独立 WebView 数据目录（`setDataDirectorySuffix`，API 28+），
  localStorage/cookie/缓存/IndexedDB 互不串。切换配置会短暂重启 App
  （framework 限制），1.1.1 起为凤凰式双进程重启，自动回到新配置。
- **液态玻璃悬窗** — 原生按键、置顶可点、有反馈；返回/主页/前进/
  刷新-停止/导入/多开/设置。自动隐藏、常显、完全隐藏（点边缘唤出）
  三模式；可拖动换边并记住位置。玻璃效果为半透明+高光描边近似。
- **中英双语，跟随系统语言** — 中文默认；系统中文→中文，系统英文→
  英文，其他语言回退中文。
- **自检日志** — 设置里可看最近操作与崩溃记录，方便截图反馈。
- **接收电脑推送（1.6，试验性）** — App 在前台时广播 NSD
  `_stardock-dev._tcp` 并监听 TCP，电脑打包 `.stardock` 后同局域网
  直推：先弹玻璃确认（项目名/来源/大小/manifest 声明权限），确认后
  才接收文件体，sha256 校验通过才导入并立即打开；同 projectId
  覆盖更新并保留该配置数据。勾选「允许自动同步」后，热同步
  （`hot:true`）静默接收并刷新当前页。另支持系统相机扫
  `stardock://import?url=...` 二维码一次性链接导入（确认→下载→
  导入打开）。设置里可开关接收服务/自动同步、清除授权，面板显示
  本机 IP:端口供电脑手动输入兜底，并有 AP 隔离/权限排查引导。
  LAN v2 加密分级联机（试验性，旧端明文标注），仅经模拟器轻度验证。
- **GitHub 链接与更新自检（1.5.1）** — 设置 → 关于里有仓库 / 最新
  Release / 反馈 Issue / 安装页链接行（系统浏览器打开）、安装源
  （apps.json）一键复制，以及检查更新：启动后静默检查一次，关于页
  可手动检查；有新版弹窗提醒，可去下载、稍后或关闭该版本提醒。
- **.stardock 应用包（1.6）** — ZIP + 根目录 `manifest.json`
  （formatVersion/name/version/author/description/icon/entry/
  permissions/lan/minAppVersion/themeColor）。导入时先弹确认窗
  （图标、名称、版本、作者、权限清单、联机标记），确认才导入；
  权限未声明默认拒绝（网络/联机/存储/相机/麦克风/定位/剪贴板/
  下载等运行时拦截），无 manifest 的普通 ZIP 照常导入。配置列表
  显示包图标与联机标记。
- **身份边界（安全审计）** — 原生桥只属于本地站点主框架：每次导航
  生成绑定配置+源+代次的能力令牌，只进注入脚本闭包；远程顶层页
  不注入桥、远程子框架直调 `shellBridge` 一律拒绝。once/session
  时效在原生层执行（直调桥同样弹窗），剪贴板每次读取都确认；
  相机/麦克风/定位/文件选择绑请求源；本地站点文件不再跨源开放
  （无通配 CORS，跨站子资源/嵌入拒绝）。异步回复绑导航代次，
  跳转后不投递到新页面。

- **官方精选加密包（1.8.2）** — 只有官方精选包加密，普通自用/分享包
  不加密、不设限，导入行为与以前完全一致。加密包导入时先弹权限确认，
  再提供授权密钥（`.key` 文件或 `SDKEY1-` 密钥码）；密钥经 Android
  Keystore 绑定本机保存（不进备份），同机再次导入免输，复制到另一台
  设备无密钥会明确提示失效并要求重新提供。兼容两种格式：`.enc`
  单文件格式（nonce 前置 AES-256-GCM）与 tools 分块格式
  （formatVersion 2，HKDF 解包 CEK、逐块 zlib+AES-GCM、可设备绑定）。
  解密流式写入配置目录，不整包驻留内存；错钥/篡改整包拒绝、原站点
  不受影响。
- **性能（1.8.2）** — 导入多小文件减少系统调用（目录 canonical
  缓存、空间检查节流）、玻璃背景捕获像素约减半、玻璃路径段数减少、
  图片/缩略图缓存有界 LRU、本地站点路径解析缓存、启动检查与
  WebView 预热等空闲再跑、长列表错峰动画封顶。
- **快捷导入与多种连接方式（1.6.1）** — 从其他 App 分享/打开
  `.stardock`/`.html`/`.zip` 文件或文本（链接、HTML 代码、
  `stardock://` 配对链接）一键进星坞，先弹确认再导入，.stardock
  包仍弹权限清单、绝不静默安装；`stardock://import?url=…` /
  `join?host=&port=&code=` / `lan?method=…` 深链可用（二维码扫到
  也走这里）；长按桌面图标有「导入文件 / 粘贴导入 / 扫码连接」
  快捷方式。局域网面板一处五选一：NSD 自动发现 / 扫码·配对链接 /
  手动 IP+配对码 / 热点直连引导 / USB·文件兜底，记住上次选择，
  失败推荐下一种。房主可复制配对链接（可用任意工具生成二维码）。
- **星坞精选（App 内精选库）** — App 内逛精选库、搜索筛选、一键导入
  （镜像兜底、SHA256 校验、权限确认）；官方精选包加密+水印溯源，
  普通自用/分享包不加密、不设限。
- **分享导入默认新建配置** — 从其他 App 分享/打开/深链导入时预选
  「新建配置导入」并预填名称，不再默认覆盖当前配置（确认页可改选
  覆盖；App 内导入仍进当前配置）；微信等转发丢扩展名时按内容嗅探
  识别 HTML / ZIP / `.stardock`。
- **主屏幕快捷方式直达配置** — 配置菜单「添加到主屏幕」一键固定
  快捷方式（包图标+配置名），点开直达该配置；桌面不支持固定时
  降级动态快捷方式引导拖出，删配置自动失效对应图标。
- **小组件与系统级后台同步（API v2）** — `updateWidget` 推送真
  AppWidget（可请求钉到主屏幕）；`backgroundSync` 走平台
  JobScheduler 周期任务（持久化、重启重排、进程被杀可唤醒；
  构建链无 AndroidX，WorkManager 同一系统服务），见
  `docs/capability-api.md`。

## 安装

当前 `StarDock-android-*-release.apk` 为 **正式签名**，可直接安装测试（旧 debug 版需卸载重装一次）
（需允许来源 App「安装未知应用」），不是商店发布签名。需要
**Android 9（API 28）及以上**。

## 从源码构建

无需 Android Studio / Gradle：纯 framework Java、零第三方依赖，
用 `aapt2 + javac + d8 + zipalign + apksigner` 命令行构建。

```bash
# 1) 安装 JDK 17
# 2) 安装 Android command-line tools，然后：
sdkmanager "platforms;android-34" "build-tools;34.0.0"
# 3) 构建：
export ANDROID_HOME=$HOME/Android/Sdk   # 你的 SDK 路径
./build.sh                              # -> build/StarDock-android-<version>-debug.apk (local builds are debug-signed; Releases are release-signed)
```

仓库内含 GitHub Actions 工作流（`.github/workflows/build-android.yml`），
可在云端自动构建 APK（Release 构建注入正式签名，本地自建为 debug 签名）。纯逻辑单测在 `tests/ProfileLogicTest.java`
（运行方式见文件头注释）。

## 历史更新记录（当时版本，非当前）

以下为各历史版本的更新说明，版本号与签名口径为当时状态（如早期
debug 签名），不代表当前版本；当前版本与口径以上方版本行、功能与
安装段为准（当前 APK 为正式签名）。

## 返回、主页与数据安全（1.1）

- **系统返回键/手势与悬窗「返回」同一语义**：退全屏 → 收悬窗 → 网页
  后退 → **主页/引导页** → **最小化到桌面**（`moveTaskToBack`）。返回
  永不结束 App、永不清数据。已适配预测性返回（API 33+ 回调，28–32
  走 `onBackPressed`）。悬窗有独立「主页」键，返回键常亮可用；主页有
  「打开当前站点」与「最小化」。
- **退出不丢数据**：回主页/最小化/进后台/切配置前/销毁时刷 cookie 并
  记录每配置上次页面；localStorage/IndexedDB 由 WebView 持久化并做
  JS 读回验证（记入自检日志）。重开恢复上次配置与页面；只有你在设置
  里主动清才清数据。
- **覆盖升级**：1.1.3（versionCode 5）包名不变、与已交付 1.0/1.1/1.1.1/1.1.2 同一
  debug 证书，可覆盖安装保留数据。从源码 zip 自行构建会生成新 debug
  钥匙（keystore 不在 zip 内），那种包不能覆盖安装，请先备份。

## 新建配置闪退修复（1.1.1）

- **问题**：真机新建/切换配置后 App 消失不回来。根因是旧重启逻辑靠
  150ms 闹钟在进程已死后拉起 Activity，属后台启动，Android 10+ 会
  拦截，OEM 自启限制更严，非精确闹钟还可能被大幅延迟。
- **修复**：凤凰式双进程重启——前台先拉起 `:restart` 进程的
  RestartActivity，再杀主进程，由辅助进程把 App 拉回新配置（新配置
  id 在杀进程前已落盘，即使拉起失败手动重开也进新配置）。新建/切换/
  重命名/删除全流程异常兜底+回滚+提示；profiles.json 原子写+备份；
  全局崩溃记录（脱敏、无私人数据）进「设置→自检日志」，下次打开会
  提示。1.1 返回/主页/数据不丢失行为不变。

## 标注口径更新（1.1.2）

- 统一标注口径（中英双语、中文在前）：「Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。」
  英文对应："The Android version has only been lightly verified on an emulator and may contain potential issues. Community testing on real devices is welcome."
- README、应用内关于页、引导页横幅、TESTING.md 与修复说明全部
  统一为上述口径；旧口径已移除，「实验版」字样保留并与新口径
  同时出现。本版仅为标注口径更新与版本号提升（1.1.2，
  versionCode 4），无功能改动，包名与签名不变，可覆盖安装
  1.1.1 保留数据。

## 新图标与定名（1.1.3）

- App 定名「星坞 StarDock」：中文系统桌面显示「星坞」，英文系统
  显示「StarDock」，其他语言回退中文显示「星坞」；副标题为
  「HTML 运行空壳 / HTML runner shell」（引导页与关于页）。
  包名 `com.mystar.htmlshell` 不变，覆盖安装保留数据。
- 换用定稿图标：奶油黄折纸幸运星（闭眼微笑）+ 薄荷围巾，液态玻璃
  描边与高光，深海军蓝底（与 iOS 版同一定稿母版）——星星停靠在
  悬浮坞中的意象，与「星坞 StarDock」之名呼应。
- Adaptive icon：`drawable-{mdpi..xxxhdpi}/ic_launcher_foreground.png`
  + `ic_launcher_background.png`（108dp 画布，星体在 66dp 安全区内），
  `mipmap-anydpi-v26/ic_launcher.xml` 与 `ic_launcher_round.xml`
  引用 `@drawable/...`；Manifest `android:icon="@mipmap/ic_launcher"`、
  `android:roundIcon="@mipmap/ic_launcher_round"`。
- Android 13+ 主题图标：`mipmap-anydpi-v33/` 含 monochrome 剪影层
  （`ic_launcher_monochrome.png` 各密度）。
- Legacy 图标：`mipmap-{mdpi..xxxhdpi}/ic_launcher.png` +
  `ic_launcher_round.png`（48~192px；minSdk 28 实际走 adaptive，
  legacy 为完整性保留）。旧矢量图标已移除，避免与新位图同名冲突。
- 本版仅图标更新、定名与版本号提升（1.1.3，versionCode 5），无功能改动，
  包名与签名不变，可覆盖安装 1.1.2 保留数据。桌面图标观感与各
  启动器遮罩效果未经真机验证，邀请社区真机测试反馈（见 TESTING.md）。

## 精致化升级与液态玻璃攻坚（1.2）

- **液态玻璃重做**（对照 Apple Liquid Glass 与设计规范 §3）：悬浮坞在
  Android 12（API 31）+ 使用真实背景模糊（RenderEffect，模糊 22 +
  饱和度 185% + 亮度 109%，背景色彩透过玻璃更鲜活）；API 28–30
  降级为半透明深蓝玻璃 + 高光描边（无背景模糊）。全部玻璃面统一
  135° 方向渐变填充（禁平色）、140° 五色标镜面描边（左上近白 →
  右下薄荷/奶油）、115° 斜向光泽、内高光/内阴影体积、连续曲面
  （squircle）圆角；坞展开有过冲拉伸回弹、按键 24ms 错峰浮现与
  高光扫过，按下缩放 0.96 并变亮。坞会采样背景亮度自适应压暗，
  纯白网页上文字仍可读。详见随包 `升级说明.md`（含差距清单 G1–G10
  对照与降级策略）。
- **设计系统**：深蓝底渐变 `#0A0F24→#16204A` + 双光晕（深色）/
  雾蓝白 `#F4F7FF→#E8EEFC`（浅色，跟随系统深浅色）；奶油黄
  `#FFE9A8` 主强调、薄荷 `#7FE7C4` 次强调（浅色作文字时用深色版
  保对比度，浅色次文字实色 `#5A6585`）；卡片圆角 24 / 按键 18 /
  胶囊全圆，8dp 网格、页边距 20dp；大标题 28 / 标题 20 / 正文 15 /
  辅助 13。引导页、配置列表、导入菜单、设置、自检日志、关于、
  空状态、启动图逐页精修；转场淡入上移、星星呼吸，均尊重系统
  动画设置。
- **功能不回退**：导入（SAF `*/*` 可选、ZIP 整站）、多开单独存储与
  双进程重启、返回/主页退出不丢数据、崩溃日志逻辑未改动（非 UI
  文件与 1.1.3 逐字一致）。1.2（versionCode 6）包名
  `com.mystar.htmlshell`、minSdk 28 与 debug 签名不变，可覆盖安装
  1.1.3 保留数据。Android 版仅经模拟器轻度验证，可能存在潜在
  问题，邀请社区真机测试反馈（玻璃效果请按 TESTING.md 清单验收）。

## QA 修复（1.2.1）

- **镜面描边真 1dp**：1.2 的玻璃描边实为 1 物理像素（高密度屏
  成发丝线），1.2.1 全部玻璃面改密度换算 `dp(1)`。
- **弹窗镜面描边**：1.2 弹窗为单色描边，1.2.1 全部弹窗换
  140° 五色标渐变镜面描边 + 光泽（填充仍近不透明保可读）。
- **坞浅色适配**：1.2 坞恒深蓝，1.2.1 浅色模式坞为乳白玻璃 +
  深蓝字，星钮同步乳白胶囊 + 深金星；亮度自适应保任意网页
  背景可读（暗背景上乳白层近不透明，透色弱，属明示取舍）。
- 1.2.1（versionCode 7）包名、minSdk 28 与 debug 签名不变，
  可覆盖安装 1.2/1.1.3 保留数据，无功能变更。详见随包
  `升级说明.md` §0。Android 版仅经模拟器轻度验证，可能存在
  潜在问题，邀请社区真机测试反馈。

## 冷启动主页与退出选择（1.2.2）

- **冷启动默认主页**：杀后台/进程被杀后重进（或点桌面图标冷启动），
  默认进引导/配置主页，不自动跳回原 HTML；主页按钮显示「继续上次
  页面」，主动点才恢复。热启动（进程未杀切回）保持原页面不变。
  主动切换/新建/删除配置后的重启直达新配置站点，不落主页。
- **退出可选挂起/直接退出**：点悬窗主页键，或无网页历史时按系统
  返回键，弹出液态玻璃选择：①挂起——保留当前页面状态回主页，
  主页显示「继续挂起的页面」一键恢复（进程被杀后标记与页面地址
  仍保留）；②直接退出——关闭当前页面回主页，localStorage/Cookie/
  配置数据落盘保留，下次从站点首页打开。取消留在原页面。
- 1.2.2（versionCode 8）包名、minSdk 28 与 debug 签名不变，可覆盖
  安装保留数据。Android 版仅经模拟器轻度验证，可能存在潜在问题，
  邀请社区真机测试反馈。

## 性能+兼容性+交互优化与挂起预览（1.3）

- **挂起预览**：挂起页面时异步截取缩略图，主页以液态玻璃卡片列出
  多个挂起页面（标题/配置/挂起时间），点卡片或「继续」恢复，
  「关闭」单独清理。快照仅存本机 App 私有目录、不进备份，关闭/
  直接退出/导入覆盖/清数据/删配置时自动清理；缩略图封顶 480px、
  JPEG 压缩、单张 ≤128KB、列表最多 12 条。
- **性能**：冷启动 WebView 与坞面板懒创建（主页空闲预热）、玻璃
  绘制缓存、坞背景模糊只截面板区域且动画时降模糊（低端机/省电/
  API 28–30 降级半透明玻璃）、导入限额（20000 条/2GB/压缩比熔断/
  空间预检）+进度+可取消、本地站点 ETag/304+缓冲流、日志异步、
  flush 去重、R8 收缩。包体积：删 legacy 五密度图标（minSdk 28
  下不被选中）+ adaptive 图标 256 色量化，APK 581KB → 约 171KB。
- **HTML 兼容**：blob/data/本地文件下载桥（分片、≤50MB、落下载
  目录）、注入脚本对齐 iOS（viewport 兜底/安全区变量/share/
  clipboard/print/theme-color）、本地响应 CORS 头+MIME 补齐
  （webmanifest 等）、文件选择器 accept/capture（相机直达）、
  定位授权时序修复、GBK 页面字符集嗅探（不再强制 UTF-8 乱码）、
  文件夹与剪贴板导入入口。
- **交互与布局**：WindowInsets 全量接入、坞面板 184dp 且横屏可
  滚动不溢出、主界面 1 主行动+2×2、母版星图、轻触感反馈、弹性
  吸附、边缘唤出防误触、清缓存/清数据确认弹窗、退出选择挂起
  标「推荐」且直接退出去红、读屏标签补齐。
- 1.3（versionCode 9）包名 `com.mystar.htmlshell`、minSdk 28 与
  debug 签名不变，可覆盖安装保留数据。Android 版仅经模拟器轻度
  验证，可能存在潜在问题，邀请社区真机测试反馈。

## 挂起预览区展开/收起（1.3.1）

- **主页挂起区可收起**：标题行整行可点（≥48dp），右侧液态玻璃
  胶囊显示「展开/收起」+ 旋转箭头，标题旁有数量徽标；收起后只剩
  标题行+数量，预览卡片列表隐藏不占位，展开时弹性高度动画恢复。
  无挂起页面时整区仍不占位。展开/收起状态持久化，冷启动恢复
  （默认展开）。中英双语与无障碍描述同步。
- 1.3.1（versionCode 10）包名 `com.mystar.htmlshell`、minSdk 28 与
  debug 签名不变，可覆盖安装保留数据。Android 版仅经模拟器轻度
  验证，可能存在潜在问题，邀请社区真机测试反馈。

## 屏幕适配（1.4）

- **三种显示模式**（设置 → 显示适配，默认安全区）：安全区（状态栏+
  导航栏常显，内容避开刘海/挖孔/手势条）/ 全屏 + 状态栏（内容全屏，
  状态栏保留且有顶部暗罩保可读，推荐）/ 全屏沉浸（双栏隐藏，边缘
  滑动临时唤出；首次进入有遮挡与退出提示）。沉浸退出三路可达：边缘
  滑动、系统手势、悬浮坞内「退出沉浸」按钮；沉浸时悬浮坞 3 秒无操作
  淡至 18% 不消失（可关），键盘弹起时状态栏临时恢复。
- **WindowInsets 全面处理**：statusBars / navigationBars /
  displayCutout / systemGestures / IME 分开读取（API 30+；28–29 回退
  system-window + 挖孔安全区），圆角半径（API 31+）参与悬浮坞避让；
  横竖屏、挖孔转侧边均实时重算，不重载页面。
- **四边微调**：上/下 −32…+96dp、左/右 −24…+64dp，滑杆+步进器+
  数值、磁吸常用值、双击归零、实时预览（只改容器边距不重载）；
  负值（侵入安全区）须先开「侵入安全区（高级）」，负值时滑杆警示色
  +「内容可能被灵动岛/挖孔遮挡」文案，关开关负值钳回 0。悬浮坞边距
  4…64dp 可调。内容矩形下限 240×320dp 防调没。恢复默认带 5 秒撤销。
- **按配置独立**：模式/高级开关按配置存，四边微调与坞边距/坞位按
  配置 × 竖/横方向分开存；新配置走默认（安全区+微调 0），不继承
  其他配置的沉浸；删配置同步删其适配参数。设置页标题明示
  「配置名 · 竖屏/横屏」。
- **页面感知**：注入 `viewport-fit=cover`（已有 meta 只补该项），
  并以 CSS 变量 `--shell-safe-*` / `--stardock-safe-*` 传递扣除
  原生边距后剩余安全区（与 `env(safe-area-inset-*)` 不双重避让），
  附 `data-stardock-display-mode` 属性与 `stardock-safe-area` 事件。
- **折叠屏/平板/分屏**：宽度断点 <600 紧凑、600–839 与 ≥840 单栏
  限宽 720dp 居中（双栏为 P1）；铰链角度传感器识别折叠设备后，
  中央铰链禁区（±12dp）内不放悬浮坞/坞面板/主页关键控件/适配
  设置页（公开 framework SDK 无铰链 bounds API，此为传感器+
  中央带近似，真机待验）；分屏/旋转实时重排不重载不丢页面。
- 1.4（versionCode 11）包名 `com.mystar.htmlshell`、minSdk 28 与
  debug 签名不变，可覆盖安装保留数据。Android 版仅经模拟器轻度
  验证，可能存在潜在问题，邀请社区真机测试反馈。

## 局域网联机（1.5，试验性）

- **同一 Wi-Fi 建房/加入**（主页或设置 →「局域网联机（试验性）」）：
  房主创建房间后显示 4 位配对码与手动加入地址；同伴可搜索附近
  房间（NSD/mDNS `_stardock._tcp`，TXT `v=1/room/host`）点选输码
  加入，搜不到时手动输入房主 `IP:端口` + 配对码兜底（模拟器与
  部分厂商系统/路由器会拦截多播发现）。面板显示状态、成员与
  断开/解散；关闭面板不离开房间，断开须显式操作。
- **协议 v1（与 iOS 互通）**：TCP newline-delimited JSON、UTF-8、
  每行 ≤256KB；客户端首包 `hello`（含配对码/名字/id），主机回
  `welcome`（含成员名单）或 `reject bad_code`；`msg` 由主机中继
  广播并补 `from`，可带 `to` 定向；另有 `peers/ping/pong/bye`。
  仅允许局域网地址、配对码错误限速、成员上限 16、断开清理。
- **网页 API**：导入的本地页面可用 `window.StarDockLAN`
  `{available, send(data[,to]), broadcast(data), onMessage(cb),
  peers(), state()}`；收到消息回调并派发
  `CustomEvent('stardock-lan')`（含 `msg/peers/state` 信封）。
  发送仅限本地站点页面，远程页面不能往房间注入流量。
- 1.5（versionCode 12）包名 `com.mystar.htmlshell`、minSdk 28 与
  debug 签名不变，可覆盖安装保留数据。试验性功能：Android 版仅
  经模拟器轻度验证，局域网联机未经真机双机验证，可能存在潜在
  问题，邀请社区真机测试反馈。

## GitHub 链接与更新自检（1.5.1）

- 设置 → 关于新增链接行：GitHub 仓库、最新 Release、反馈 Issue、
  安装页（均用系统浏览器打开，无浏览器时有提示不崩），以及「复制
  安装源地址」（apps.json 源地址复制到剪贴板并 Toast 提示）。
- 更新自检：启动后延迟静默检查一次，关于页「检查更新」可手动检查。
  后台请求 GitHub 最新 Release 接口（8 秒超时）；Android 版本从
  Release 资产名 `StarDock-android-X.Y.Z`（或发布说明中的 Android
  版号）读取，与当前版本比较——仓库 tag 是 v3.x 级版本，绝不直接
  与 Android 版号比大小误报。取不到 Android 版号时启动静默不弹，
  手动检查提示去 Release 页查看；无网时启动静默、手动提示失败。
- 有新版弹窗：新版本号、去下载（打开 Release 页）、稍后、关闭该
  版本提醒（记住忽略的版本，之后启动不再为该版弹窗；手动检查仍
  如实报告）。手动检查无新版提示已是最新。
- 1.5.1（versionCode 13）包名 `com.mystar.htmlshell`、minSdk 28 与
  debug 签名不变，可覆盖安装保留数据。实验版标注不变：Android 版
  仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。

## 快捷导入与多种连接方式（1.6.1）

- **分享/打开一键导入**：`ACTION_SEND` 接收文本（http(s) 链接、
  HTML 代码、`stardock://` 配对链接、普通文本进粘贴框待确认）与
  文件；`ACTION_VIEW` 按 MIME 与扩展名接收
  `.stardock`/`.html`/`.htm`/`.zip`（.stardock 无注册 MIME，
  发送方常标 `application/octet-stream`，故该类型也接收、导入前
  按 ZIP 魔数嗅探；代价是打开未知文件时星坞会出现在选择列表里）。
  全部复用原导入管线且先弹确认（覆盖哪个配置明示），.stardock
  包再弹权限清单，取消不导入、绝不静默安装。
- **stardock:// 深链**：`import?url=<编码后的 http(s) 链接>`、
  `join?host=&port=&code=&room=`（或 `addr=IP:端口`）、
  `lan?method=nsd|scan|manual|hotspot|usb`、`paste`、`file`、
  `scan`。链接只打开确认弹窗/对应面板，确认后才下载导入或连接。
- **应用快捷方式**：长按桌面图标 → 导入文件 / 粘贴导入 /
  扫码连接（`res/xml/shortcuts.xml`，中英双语、中文默认）。
- **局域网五种连接方式一处选择**：NSD 自动发现 / 扫码·配对链接 /
  手动 IP+配对码 / 热点直连引导（跳系统热点/Wi-Fi 设置）/
  USB·文件兜底（拷文件进来导入）。记住上次选择（标「上次使用」），
  某种方式失败时面板横幅 + Toast 推荐下一种，一键切换。
- **扫码说明（标注）**：星坞零第三方依赖、不内置扫码/二维码库。
  「打开扫码」优先调用已安装的 ZXing 兼容扫码 App；没有时可用
  系统相机扫房主配对二维码（stardock:// 深链直达确认弹窗），或
  粘贴配对链接 / 手动 IP。房主面板显示可复制的配对链接，二维码
  需用外部工具由该链接生成。
- 1.6.1（versionCode 15）包名 `com.mystar.htmlshell`、minSdk 28 与
  debug 签名不变，可覆盖安装 1.6 保留数据。Android 版仅经模拟器
  轻度验证，可能存在潜在问题，邀请社区真机测试反馈（分享/打开
  选择器、快捷方式、扫码与热点请按 TESTING.md 清单验收）。

## 已知限制

- Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。社区测试清单见 `TESTING.md`。
- 删除配置会删其文件；其 WebView 数据目录需清除 App 数据时回收
  （framework 无对应 API）。
- Blob/data/本地文件下载经桥保存到下载目录（≤50MB）；JS 主动跳转到 blob: 地址无法拦截。
- 密码 ZIP、rar/7z 不支持，请重新打普通 ZIP。

## 许可证

源码开放（source-available，非 OSI 开源）非商业许可：PolyForm Noncommercial License 1.0.0 — 个人自用免费，商业使用需联系作者 xiaoyuzhou21 书面授权。见 `LICENSE`。第三方声明见 `THIRD_PARTY_NOTICES.md`。

---

# 星坞 StarDock for Android — HTML runner shell (run local HTML on your phone) (English)

> ⚠️ **EXPERIMENTAL BUILD — The Android version has only been lightly
> verified on an emulator and may contain potential issues. Community
> testing on real devices is welcome.** Please report issues (device
> model / Android version / what happened) on GitHub:
> https://github.com/xiaoyuzhou21/htmlshell-ios

An empty-shell app: it starts empty, and you import your HTML **inside
the app** — no computer, no repackaging. Android counterpart of the iOS
app, feature-aligned with the iOS core. Current version: iOS 3.24.3 / Android 1.22.3 / Desktop 1.16.3 (Release `v3.24.3`).

**Language policy: Chinese is the default language.** The app follows
the system language — Chinese system → Chinese, English system →
English, any other system language falls back to Chinese (default
`values/` is Chinese, `values-en/` is English).

## Features

- **In-app import** — `.html` / `.htm` single file or `.zip` whole-site
  bundle via the system file picker (SAF, `*/*` so files are always
  selectable, extension validated after picking). ZIP extraction
  includes path-traversal protection, GBK fallback for Chinese
  filenames, automatic `index.html` discovery, staging + rollback
  (previous site kept). Paste-HTML and import-from-URL fallbacks.
- **Full parsing** — sites are served under a virtual HTTPS origin
  (`https://app.htmlshell.local/`) so relative paths, `fetch`,
  localStorage, ES modules and media Range seeking work. JS dialogs,
  file upload inputs, downloads (to Downloads), fullscreen video,
  geolocation / camera / microphone permission prompts.
- **Multi-open profiles, separate storage** — create / switch / rename
  / delete profiles inside the app. Each profile has its own file
  directory and WebView data directory (`setDataDirectorySuffix`,
  API 28+), so localStorage / cookies / cache / IndexedDB never mix.
  Switching briefly restarts the app (framework requirement); since
  1.1.1 this is a Phoenix-style two-process restart that returns by
  itself into the new profile.
- **Floating glass dock** — native buttons, always tappable with
  feedback: back / home / forward / reload-stop / import / profiles /
  settings. Auto-hide, always-show and hidden (tap edge) modes; drag
  to move, snaps to either edge, position remembered. Liquid-glass
  style approximated with translucency + highlight stroke.
- **Bilingual, follows system language** — Chinese by default; Chinese
  system → Chinese, English system → English, other languages fall
  back to Chinese.
- **Self-check log** — Settings → Self-check log shows recent actions
  and crash records, handy for screenshots in bug reports.
- **GitHub links & update self-check (1.5.1)** — Settings → About
  links to the repository / latest release / issue tracker / install
  page (system browser), copies the apps.json install-source URL,
  and checks for updates: once silently after launch, or manually
  from About. A newer build prompts with download / later / ignore
  this version.
- **.stardock packages (1.6)** — a ZIP with a root `manifest.json`
  (formatVersion/name/version/author/description/icon/entry/
  permissions/lan/minAppVersion/themeColor). Import shows a
  confirmation dialog (icon, name, version, author, permission
  list, LAN badge) before importing; undeclared permissions are
  denied by default at runtime (network/LAN/storage/camera/
  microphone/location/clipboard/downloads gates), and plain ZIPs
  without a manifest import as before. The profile list shows the
  package icon and LAN badge.
- **Identity boundary (security audit)** — the native bridge
  belongs to the local site's main frame only: each navigation
  mints a capability token bound to profile + origin +
  generation, handed only to the injected script's closure.
  Remote top pages get no bridge injection and remote
  sub-frames calling `shellBridge` directly are refused.
  once/session tiers are enforced natively (direct bridge
  calls prompt too), every clipboard read confirms, and
  camera/microphone/geolocation/file-chooser are bound to the
  requesting origin. Local site files are no longer readable
  cross-origin (no wildcard CORS; cross-site subresource and
  embedding requests are refused), and async replies are bound
  to the navigation generation so they never land in a later
  page.

- **Encrypted official packages (1.8.2)** — only official curated
  packages are encrypted; ordinary self-made/shared packages are
  unencrypted and unrestricted, importing exactly as before. An
  encrypted package asks for permission confirmation, then the
  licence key (.key file or SDKEY1- key code); the key is stored
  bound to this device via Android Keystore (excluded from
  backup), reused on this device, and a copy on another device
  is told the licence is not there and asked to provide it again.
  Both wire formats work: the .enc per-file format (nonce-prefixed
  AES-256-GCM) and the tools chunked format (formatVersion 2,
  HKDF-unwrapped CEK, per-chunk zlib+AES-GCM, optional device
  binding). Decryption streams into the profile directory; a
  wrong key or tampering rejects the whole package and leaves
  the existing site untouched.
- **Quick import & multiple connection methods (1.6.1)** — share or
  open a `.stardock` / `.html` / `.zip` file, or text (a link, HTML
  code, a `stardock://` pairing link) from another app straight into
  StarDock; it always asks before importing, and a .stardock package
  still shows its permission list — nothing installs silently.
  `stardock://import?url=…` / `join?host=&port=&code=` /
  `lan?method=…` deep links work (QR scans land here too), and
  long-pressing the launcher icon offers Import file / Paste import /
  Scan to connect shortcuts. The LAN panel has all five connection
  methods in one place — NSD auto-discover / scan & pairing link /
  manual IP + code / hotspot guide / USB & file fallback — remembers
  the last choice, and recommends the next method after a failure.
  The host can copy a pairing link (make a QR code with any tool).
- **StarDock Curated (in-app library)** — browse/search/filter the
  curated library in-app and import in one tap (mirror fallback,
  SHA256 check, permission confirmation); official curated packages
  are encrypted + watermarked, ordinary packages unrestricted.
- **Share imports create a new profile by default** — files shared /
  opened / deep-linked from other apps pre-select "import as new
  profile" with a prefilled name instead of overwriting the current
  profile (switchable in the confirmation; in-app import still goes
  to the current profile); extension-less forwards (e.g. WeChat) are
  sniffed by content as HTML / ZIP / `.stardock`.
- **Home-screen shortcut to a profile** — profile menu → "Add to Home
  Screen" pins a shortcut (package icon + profile name) straight to
  that profile; falls back to dynamic shortcuts where pinning is
  unsupported, and deleting the profile invalidates its icon.
- **LAN v2 tiered encryption (experimental)** — QR join is
  verified-encrypted, manual 4-digit code is unverified-encrypted,
  old peers fall back to labelled plaintext; host can require
  encryption-only.

## Install

The current `StarDock-android-*-release.apk` is **release-signed**
(formal signing key) and installs directly (allow "install unknown
apps" for your file manager / browser); old debug-signed builds need
one uninstall/reinstall, after which overlay upgrades keep data. It
is not a store release signature. Requires **Android 9 (API 28) or
newer**.

## Build from source

No Android Studio or Gradle needed — pure framework Java, zero
third-party dependencies, built with
`aapt2 + javac + d8 + zipalign + apksigner`.

```bash
# 1) Install JDK 17
# 2) Install Android command-line tools, then:
sdkmanager "platforms;android-34" "build-tools;34.0.0"
# 3) Build:
export ANDROID_HOME=$HOME/Android/Sdk   # your SDK path
./build.sh                              # -> build/StarDock-android-<version>-debug.apk (local builds are debug-signed; Releases are release-signed)
```

A GitHub Actions workflow (`.github/workflows/build-android.yml`)
builds the APK in the cloud (Release builds inject the formal
signing key; local builds are debug-signed). Pure-logic unit tests live in
`tests/ProfileLogicTest.java` (see its header for how to run them).

## Historical release notes (versions at the time, not current)

The notes below describe historical releases; their version numbers
and signing state (e.g. early debug signing) are as of that time, not
current. For the current version and signing state see the version
line, Features and Install sections above (current APKs are
release-signed).

## Back, home & data safety (1.1)

- **System back key / gesture and dock "Back" share one semantics:**
  exit fullscreen → collapse dock → web history back → **home/guide
  page** → **minimize to launcher** (`moveTaskToBack`). Back never
  finishes the app and never clears data. Predictive back is opted in
  (API 33+ callback; `onBackPressed` fallback on API 28–32). The dock
  has an explicit **Home** button; Back is always enabled. The home
  page has "Open current site" and "Minimize".
- **No data loss on exit:** cookies are flushed and the last URL per
  profile is recorded on home/minimize, `onPause`, `onStop`, before
  profile switch and on destroy; localStorage/IndexedDB stay
  WebView-persisted with a JS read-back logged to the self-check log.
  Reopening restores the last profile and page. Data is cleared only
  from Settings, by you.
- **Upgrade:** 1.1.3 (versionCode 5) keeps package
  `com.mystar.htmlshell` and the same debug signing certificate as the
  delivered 1.0/1.1/1.1.1/1.1.2 APKs, so it installs over them keeping all data.
  Rebuilding from the source zip generates a *new* debug key (the
  keystore is not in the zip), and that build cannot overlay-install —
  back up first.

## Profile-switch flash-exit fix (1.1.1)

- **Bug:** creating/switching a profile made the app vanish and never
  come back on a real phone. Root cause: the old restart scheduled an
  AlarmManager PendingIntent 150 ms ahead, then killed the process;
  relaunching from an alarm with the process dead is a background
  activity launch, which Android 10+ blocks (OEM auto-start rules gate
  it further, and inexact alarms can be deferred far beyond 150 ms).
- **Fix:** Phoenix-style restart — `RestartActivity` in a `:restart`
  process is started while the app is still in the foreground, the old
  process is then killed, and the helper relaunches the app into the
  new profile (id committed before the kill, so even a failed relaunch
  lands in the new profile on manual reopen). Create/switch/rename/
  delete are fully guarded with rollback and user-visible errors;
  `profiles.json` is written atomically with a backup; a global crash
  handler records crashes (scrubbed, no private data) into Settings →
  Self-check log and the next launch tells you. 1.1 back/home/data
  behaviour is unchanged.

## Labelling update (1.1.2)

- Unified labelling (bilingual, Chinese first): "The Android version has only been lightly verified on an emulator and may contain potential issues. Community testing on real devices is welcome."
  Chinese: 「Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。」
- README, the in-app About page, the guide-page banner, TESTING.md
  and the fix notes all use this wording now; the old wording is
  gone, and "EXPERIMENTAL" is kept together with the new wording.
  This release is only the labelling update plus a version bump
  (1.1.2, versionCode 4): no functional changes, same package and
  signing certificate, installs over 1.1.1 keeping data.

## New icon and name (1.1.3)

- The app is now named 星坞 StarDock: Chinese systems show 星坞 on
  the home screen, English systems show StarDock, other languages
  fall back to Chinese （星坞）; the subtitle is "HTML 运行空壳 /
  HTML runner shell" (guide page and About page). Package name
  `com.mystar.htmlshell` is unchanged, so overlay installs keep data.
- Final icon artwork: cream-yellow origami lucky star (eyes closed,
  smiling) with a mint scarf, liquid-glass outline and highlights on a
  deep navy background (same master artwork as the iOS version) —
  a star docked in a floating dock, matching the 星坞 StarDock name.
- Adaptive icon: `drawable-{mdpi..xxxhdpi}/ic_launcher_foreground.png`
  + `ic_launcher_background.png` (108dp canvas, star inside the 66dp
  safe zone), referenced as `@drawable/...` from
  `mipmap-anydpi-v26/ic_launcher.xml` and `ic_launcher_round.xml`;
  the manifest uses `android:icon="@mipmap/ic_launcher"` and
  `android:roundIcon="@mipmap/ic_launcher_round"`.
- Android 13+ themed icon: `mipmap-anydpi-v33/` with a monochrome
  silhouette layer (`ic_launcher_monochrome.png` per density).
- Legacy icons: `mipmap-{mdpi..xxxhdpi}/ic_launcher.png` +
  `ic_launcher_round.png` (48-192px; with minSdk 28 the adaptive icon
  is what actually shows, legacy files are kept for completeness).
  The old vector icon was removed to avoid same-name conflicts.
- This release is only the icon update, the new name and a version bump
  (1.1.3, versionCode 5): no functional changes, same package and
  signing certificate, installs over 1.1.2 keeping data. How the icon
  looks on real home screens and under each launcher's mask has not
  been verified on a real device; community testing is welcome
  (see TESTING.md).

## Polish upgrade & liquid-glass rework (1.2)

- **Liquid glass rebuilt** (against Apple Liquid Glass and design
  spec section 3): on Android 12 (API 31)+ the floating dock uses real
  backdrop blur (RenderEffect, blur 22 + saturation 185% + brightness
  109%, so background colours bloom through the glass); on API 28-30
  it degrades to translucent navy glass with a highlight rim (no
  backdrop blur). Every glass surface shares a 135-degree directional
  fill gradient (no flat fills), a 140-degree five-stop mirror rim
  (near-white top-left to mint/cream bottom-right), a 115-degree
  sheen, inner highlight/shadow volume and continuous (squircle)
  corners; the dock expands with an overshoot stretch, 24 ms row
  stagger and a highlight sweep, and presses compress to 0.96 and
  brighten. The dock samples backdrop luminance and darkens itself
  over bright pages so labels stay readable. See the bundled
  upgrade notes (gap list G1-G10 and degradation strategy).
- **Design system**: deep-navy gradient `#0A0F24 -> #16204A` with dual
  glows (dark) / mist blue-white `#F4F7FF -> #E8EEFC` (light, follows
  system dark mode); cream `#FFE9A8` primary accent, mint `#7FE7C4`
  secondary (darkened variants as light-mode text for contrast, light
  secondary text solid `#5A6585`); card radius 24 / button 18 / pill
  fully round, 8 dp grid, 20 dp page margins; type 28/20/15/13.
  Guide, profiles, import menu, settings, self-check log, about,
  empty state and splash all refined; fade-rise transitions and star
  breathing respect system animation settings.
- **No functional regression**: import (SAF `*/*`, ZIP whole-site),
  multi-open separate storage with two-process restart, back/home
  data safety and crash logging are untouched (non-UI files are
  byte-identical to 1.1.3). 1.2 (versionCode 6) keeps package
  `com.mystar.htmlshell`, minSdk 28 and the same debug signature, so
  it installs over 1.1.3 keeping data. The Android version has only
  been lightly verified on an emulator and may contain potential
  issues. Community testing on real devices is welcome (see the
  glass checklist in TESTING.md).

## QA fixes (1.2.1)

- **True 1dp mirror rim**: in 1.2 the glass rim was 1 physical
  pixel (a hairline on high-density screens); 1.2.1 density-
  converts `dp(1)` on every glass surface.
- **Dialog mirror rim**: 1.2 dialogs had a single-colour stroke;
  1.2.1 gives every dialog the 140-degree five-stop gradient
  mirror rim + sheen (fill stays near-opaque for readability).
- **Light-mode dock**: the 1.2 dock stayed navy in both modes;
  1.2.1 light mode uses milky glass + navy labels (handle: milky
  capsule + deep-amber star), luminance-adapted so labels stay
  readable over any page (over dark pages the milky layer goes
  near-opaque and colour bleed weakens — a stated trade-off).
- 1.2.1 (versionCode 7) keeps package, minSdk 28 and the same
  debug signature, installs over 1.2/1.1.3 keeping data, and has
  no functional changes. See section 0 of the bundled upgrade
  notes. The Android version has only been lightly verified on
  an emulator and may contain potential issues. Community
  testing on real devices is welcome.

## Cold-start home & exit choice (1.2.2)

- **Cold start lands on home**: after the process is killed (swiped
  away / reclaimed) or on a launcher cold start, the app opens the
  guide/profile home page instead of jumping straight back into the
  HTML; the home button reads "Continue last page" and only a tap
  restores it. A hot start (process alive) keeps the current page.
  A user-initiated profile switch/create/delete restart goes straight
  to the new profile's site, not home.
- **Exit: suspend or exit directly**: the dock home button, or system
  back with no web history, opens a liquid-glass choice: (1) Suspend
  — keep the page exactly as-is, go home, resume in one tap via
  "Resume suspended page" (marker + URL survive a process kill);
  (2) Exit page — close the page and go home with localStorage /
  cookies / profile data kept on disk; next open starts at the site
  home. Cancel stays on the page.
- 1.2.2 (versionCode 8) keeps the package name, minSdk 28 and the
  same debug signature; install over the previous version to keep
  data. The Android version has only been lightly verified on an
  emulator and may contain potential issues; community testing on
  real devices is welcome.

## Performance, compatibility, interaction & suspended previews (1.3)

- **Suspended previews**: suspending a page captures a thumbnail
  asynchronously; home lists suspended pages as liquid-glass cards
  (title / profile / time) — tap to resume, close individually.
  Snapshots stay in app-private storage, are excluded from backup,
  and are cleaned up on close / direct exit / re-import / data clear
  / profile delete. Thumbnails are capped at 480px, JPEG, <=128KB
  each, list capped at 12.
- **Performance**: lazy WebView + dock panel on cold start (idle
  pre-warm on home), glass draw caching, dock backdrop blur captures
  only the panel rect and cheapens mid-animation (constrained
  devices / power-save / API 28-30 degrade to translucent glass),
  import caps (20,000 entries / 2GB / zip-bomb ratio fuse / space
  check) with progress and cancel, local-site ETag/304 + buffered
  streams, async logging, flush de-duplication, R8 shrinking.
  Package: legacy density icons removed (never selected on
  minSdk 28) + adaptive icons palette-quantized; APK 581KB -> ~171KB.
- **HTML compatibility**: blob/data/local-file download bridge
  (chunked, <=50MB, into Downloads), injected script aligned with
  iOS (viewport fallback, safe-area vars, share/clipboard/print,
  theme-color), CORS headers + wider MIME table (webmanifest etc.),
  file-chooser accept/capture (camera), geolocation permission
  timing fix, GBK charset sniffing (no more forced-UTF-8 mojibake),
  folder and clipboard import entries.
- **Interaction & layout**: full WindowInsets, 184dp dock panel that
  scrolls instead of overflowing in landscape, home converged to
  one primary action + 2x2 grid, master star artwork, light haptics,
  elastic dock snap, edge-reveal mis-tap guard, confirm dialogs for
  clear-cache/clear-data, suspend marked Recommended with neutral
  direct-exit, fuller screen-reader labels.
- 1.3 (versionCode 9) keeps package `com.mystar.htmlshell`, minSdk 28
  and the same debug signature; install over the previous version to
  keep data. The Android version has only been lightly verified on
  an emulator and may contain potential issues; community testing on
  real devices is welcome.

## Suspended-section expand/collapse (1.3.1)

- **The home suspended section collapses**: the whole header row is
  tappable (>=48dp) with a liquid-glass capsule on the right
  (Expand/Collapse label + rotating chevron) and a count badge next
  to the title. Collapsed, only the header row + count remain and
  the preview card list is hidden taking no space; expanding
  restores it with an elastic height animation. With no suspended
  pages the section still takes no space. The expanded/collapsed
  state is persisted and restored on cold start (expanded by
  default). Bilingual strings and accessibility descriptions are
  in sync.
- 1.3.1 (versionCode 10) keeps package `com.mystar.htmlshell`,
  minSdk 28 and the same debug signature; install over the previous
  version to keep data. The Android version has only been lightly
  verified on an emulator and may contain potential issues;
  community testing on real devices is welcome.

## Screen fit / Display Fit (1.4)

- **Three display modes** (Settings -> Display Fit, Safe Area by
  default): Safe Area (both bars visible, content avoids
  notch/cutout/gesture bar) / Full Screen + Status Bar (full-bleed
  content, status bar kept readable with a top scrim, recommended)
  / Immersive (both bars hidden, edge swipe reveals them briefly;
  first entry shows an occlusion/exit hint). Immersive exit is
  reachable three ways: edge swipe, system gesture, and the dock's
  Exit Immersive button; the dock fades to 18% after 3s idle in
  immersive (never disappears, can be turned off), and the status
  bar returns while the keyboard is up.
- **Full WindowInsets handling**: statusBars / navigationBars /
  displayCutout / systemGestures / IME read separately (API 30+;
  28-29 fall back to system-window + cutout safe insets), rounded
  corner radius (API 31+) feeds dock avoidance; rotation and
  side cutouts recompute live without reloading the page.
- **Four-side tuning**: top/bottom -32..+96dp, left/right
  -24..+64dp, sliders + steppers + values, magnetic snap,
  double-tap to zero, live preview (container margins only, no
  reload). Negative values (extending into the safe area) require
  the advanced switch, show a warning colour plus "Content may be
  hidden behind the Dynamic Island / camera cutout", and clamp
  back to 0 when the switch is turned off. Dock offset 4..64dp.
  Content floor 240x320dp. Reset to defaults has a 5s undo.
- **Per profile**: mode and advanced switches are per profile;
  tuning, dock offset and dock position are per profile x
  portrait/landscape. New profiles start from defaults (Safe Area,
  zero tuning) and never inherit another profile's immersive mode;
  deleting a profile deletes its fit parameters. The settings
  title names profile and orientation.
- **Page awareness**: `viewport-fit=cover` is ensured (existing
  meta only gains that token) and the remaining safe area after
  native padding is passed as CSS variables `--shell-safe-*` /
  `--stardock-safe-*` (no double padding with
  `env(safe-area-inset-*)`), plus a `data-stardock-display-mode`
  attribute and a `stardock-safe-area` event.
- **Foldables / tablets / split-screen**: width breakpoints
  <600 compact, 600-839 and >=840 single column capped at 720dp
  centred (dual pane is P1); when a hinge-angle sensor proves a
  folding device, a centred hinge keep-out band (+/-12dp) holds
  no dock, dock panel, home key controls or Display Fit sheet
  (the public framework SDK exposes no hinge bounds, so this is a
  sensor + centre-band approximation awaiting real-device
  checks); split-screen and rotation reflow live with no reload.
- 1.4 (versionCode 11) keeps package `com.mystar.htmlshell`,
  minSdk 28 and the same debug signature; install over the
  previous version to keep data. The Android version has only
  been lightly verified on an emulator and may contain potential
  issues; community testing on real devices is welcome.

## LAN multiplayer (1.5, experimental)

- **Host or join on the same Wi-Fi** (home page or Settings ->
  "LAN Multiplayer (Experimental)"): the host creates a room and
  shows a 4-digit pairing code plus a manual-join address; others
  search nearby rooms (NSD/mDNS `_stardock._tcp`, TXT
  `v=1/room/host`) and join with the code, or fall back to manual
  `IP:port` + code entry when multicast discovery is blocked
  (emulators, some OEM ROMs/routers). The panel shows status,
  members and disconnect/close; closing the panel does not leave
  the room.
- **Protocol v1 (shared with iOS)**: TCP newline-delimited JSON,
  UTF-8, at most 256KB per line; client `hello` first (code,
  name, id), host replies `welcome` (with the roster) or
  `reject bad_code`; `msg` is relayed by the host with `from`
  stamped, optional `to` for directed delivery; plus
  `peers/ping/pong/bye`. LAN addresses only, pairing-code
  failure throttling, 16-client cap, cleanup on disconnect.
- **Page API**: imported local pages get `window.StarDockLAN`
  `{available, send(data[,to]), broadcast(data), onMessage(cb),
  peers(), state()}`; incoming envelopes (`msg`/`peers`/`state`)
  reach callbacks and a `CustomEvent('stardock-lan')`. Sending is
  restricted to local-site pages.
- 1.5 (versionCode 12) keeps package `com.mystar.htmlshell`,
  minSdk 28 and the same debug signature; install over the
  previous version to keep data. Experimental: the Android
  version has only been lightly verified on an emulator and LAN
  multiplayer is not yet verified on two real devices; community
  testing on real devices is welcome.

## GitHub links & update self-check (1.5.1)

- Settings → About gains link rows: GitHub repository, latest
  release, report an issue and the install page (all open in the
  system browser; a toast, not a crash, when no browser exists),
  plus "Copy install-source URL" (apps.json source to the
  clipboard with a confirmation toast).
- Update self-check: one silent check shortly after launch, plus a
  manual "Check for updates" in About. It queries the GitHub
  latest-release API in the background (8s timeouts) and reads the
  Android version from the release asset name
  `StarDock-android-X.Y.Z` (or the Android version stated in the
  release notes) — the repo tag is a v3.x-level version and is
  never compared against the Android version. If no Android
  version can be determined, the silent check stays quiet and a
  manual check points at the release page; offline is silent at
  startup and reported on manual check.
- A newer build prompts with the new version number, Download
  (opens the release page), Later, and Ignore this version
  (remembered, so that version stops prompting at startup; a
  manual check still reports it). Manual check with no newer
  build says you are already on the latest version.
- 1.5.1 (versionCode 13) keeps package `com.mystar.htmlshell`,
  minSdk 28 and the same debug signature; install over the
  previous version to keep data. Experimental labelling is
  unchanged: the Android version has only been lightly verified
  on an emulator and may contain potential issues; community
  testing on real devices is welcome.

## Quick import & multiple connection methods (1.6.1)

- **Share/open to import**: `ACTION_SEND` accepts text (an http(s)
  link, HTML code, a `stardock://` pairing link; plain text lands in
  the paste box for review) and files; `ACTION_VIEW` accepts
  `.stardock` / `.html` / `.htm` / `.zip` by MIME type and by file
  extension (.stardock has no registered MIME type and senders often
  label it `application/octet-stream`, so that type is accepted too
  and sniffed by ZIP magic before import — the trade-off is StarDock
  appearing in the opener list for unknown files). Everything reuses
  the existing import pipeline and asks first (naming the profile it
  would replace); a .stardock package still shows its permission
  list, cancelling imports nothing, and nothing installs silently.
- **stardock:// deep links**: `import?url=<encoded http(s) link>`,
  `join?host=&port=&code=&room=` (or `addr=IP:port`),
  `lan?method=nsd|scan|manual|hotspot|usb`, `paste`, `file`, `scan`.
  A link only opens a confirmation dialog / the matching panel;
  downloading or connecting happens after you confirm.
- **App shortcuts**: long-press the launcher icon for Import file /
  Paste import / Scan to connect (`res/xml/shortcuts.xml`, bilingual,
  Chinese by default).
- **Five LAN connection methods in one place**: NSD auto-discover /
  scan & pairing link / manual IP + code / hotspot guide (jumps to
  system hotspot/Wi-Fi settings) / USB & file fallback (copy the file
  in and import it). The last choice is remembered ("Last used"
  badge); when a method fails, a panel banner + toast recommends the
  next one with one-tap switching.
- **Scanning note (labelled)**: StarDock has zero third-party
  dependencies and bundles no QR scanner/generator library. "Open
  scanner" calls an installed ZXing-compatible scanner app when one
  exists; otherwise scan the host's pairing QR code with the system
  camera (the stardock:// deep link opens the confirmation dialog),
  paste the pairing link, or use manual IP. The host panel shows a
  copyable pairing link; turning it into a QR code needs an external
  tool.
- 1.6.1 (versionCode 15) keeps package `com.mystar.htmlshell`,
  minSdk 28 and the same debug signature; install over 1.6 to keep
  data. The Android version has only been lightly verified on an
  emulator and may contain potential issues; community testing on
  real devices is welcome (share/open pickers, shortcuts, scanning
  and hotspot — see the TESTING.md checklist).

## Known limitations

- The Android version has only been lightly verified on an emulator
  and may contain potential issues. Community testing on real devices
  is welcome — see `TESTING.md`.
- Deleting a profile removes its files; its WebView data directory is
  reclaimed when app data is cleared (no framework API for it).
- Blob/data/local-file downloads save to Downloads via the bridge
  (<=50MB); JS-driven navigation to a blob: URL cannot be intercepted.
- Password-protected ZIP and rar/7z are not supported; re-pack as a
  plain ZIP.

## License

Source-available (not OSI open source) noncommercial license: PolyForm Noncommercial License 1.0.0 — free for personal use; commercial use requires the author’s written permission (contact xiaoyuzhou21). See `LICENSE`. Third-party notices in `THIRD_PARTY_NOTICES.md`.
