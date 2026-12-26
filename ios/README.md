# 星坞 StarDock v3.20.0 — 源码

**星坞 StarDock · HTML 运行空壳**（HTML runner shell）

简体中文 | [English](#english)（中英双语界面，跟随系统语言）

iOS HTML 运行空壳：星坞默认是空的，不用预先打包。App 内导入 HTML / ZIP /
文件夹 / 链接 / 剪贴板 / 粘贴代码，整站全解析加载；App 内多开多配置，
每配置单独存储。产出**未签名 IPA**，用全能签等工具 + 你自己的 p12 证书
在手机上签名安装。Bundle ID `com.mystar.htmlshell`，当前版本：iOS 3.20.0 / Android 1.18.0 / 电脑版 1.12.0（Release `v3.20.0`），
覆盖安装即升级、保留原有配置与数据。最低 iOS 15；每配置独立
`WKWebsiteDataStore` 需 iOS 17+（低版本按独立 origin 隔离）。

当前功能口径：App 内「星坞精选」精选库（搜索筛选、一键导入、官方精选包
加密+水印，普通包不设限）；局域网联机为 LAN v2 加密分级（试验性，扫码
已验证 / 手动码未验证 / 旧端明文标注，房主可开「仅加密」）；从其他 App
分享/打开/深链导入**默认新建配置**（预填名称、不覆盖当前配置，确认页可
改选覆盖；App 内导入仍进当前配置）；配置可生成**主屏幕快捷方式**直达
（长按配置「添加到主屏幕」，按引导用「快捷指令」打开直达链接）。
StarDock API v2 残余补齐：后台同步走 BGTaskScheduler 系统排期；
`addShortcut` 注册动态长按菜单 + NSUserActivity 捐赠 + 引导；
CoreNFC 与 WidgetKit 扩展为真实现但受签名 entitlement / Xcode
Swift 构建链限制，无条件时 `capabilities()` 如实 false
（见 `docs/capability-api.md`、`Widget/`、`AppIntents/`）。
签名口径：iOS 为未签名 IPA 需自签；Android 为正式签名 APK；电脑版
未签名/未公证。本项目为源码开放（source-available）非商业许可，
非 OSI 开源（见文末许可证段）。

## 历史更新记录（当时版本，非当前）

以下为各历史版本的更新说明，版本号为当时版本，不代表当前版本；
当前版本以上方版本行与仓库根 `version.json` 为准。

v3.8 更新：**快捷导入 + 多种连接方式**。注册 URL Scheme
`stardock://`（克隆包为 `stardock<N>://`）：`stardock://import?url=
<下载链接>` / `?text=<HTML代码或链接>`（别名 `html=`，可带 `name=`
预选新建配置）一键进导入确认页，`stardock://join?host=&port=&code=`
为联机邀请；深链绝不静默安装/加入，.stardock 包权限确认照常弹出，
深链也不能指定本机文件路径。.stardock/.html/.zip/.htmlshell/文件夹
在其他 App 里「用星坞打开」走同一确认页。局域网联机界面新增
「连接方式」选择：自动发现（mDNS）/ 扫码加入（系统 AVFoundation
扫房主二维码）/ 手动输入 IP+端口+配对码 / 热点直连引导 / USB
传文件兜底说明；记住上次方式，连接失败推荐下一种。房主建房后
显示本机 IP:端口、联机二维码与可复制的加入链接。
v3.7 更新：**电脑推送接收 DevPush（试验性）**（设置 →「电脑推送接收
（试验性）」）。App 前台时 Bonjour 广播 `_stardock-dev._tcp`（TXT
`name/platform=ios/app=StarDock/v=1`）并 TCP 监听，电脑同 Wi-Fi
推送时先弹窗确认（名称/来源/大小/manifest 权限），确认后才接收
文件体，SHA-256 校验后导入 .stardock/ZIP 并立即打开；同一
projectId 覆盖更新、保留配置与网页数据。已授权 sender+project 的
hot 热同步自动接收并刷新（权限扩大时重新确认），设置可关接收
服务/自动同步并撤销授权；面板显示本机 IP:端口手动兜底与本地
网络权限/AP 隔离排查引导。扫码通道：系统相机扫电脑二维码
`stardock://import?url=`，确认来源后下载（一次性链接、200MB
上限、仅局域网）导入打开。仅局域网、LAN v2 加密分级（旧端明文标注），勿在公共 Wi-Fi
使用。实现见 `HSDevPush.h/.m`。

v3.7 更新：**.stardock 星坞包格式**（ZIP + 根目录 `manifest.json`，
`formatVersion=1`，字段 name/version/author/description/icon/entry/
permissions/lan/minAppVersion/themeColor）。导入前弹窗确认（图标/名称/
版本/作者/权限清单/联机标记），未声明权限默认拒绝并在运行时拦截
（定位/相机麦克风/剪贴板桥/LAN 建房加入/下载/网络导航）；无 manifest
的普通 ZIP 照常导入不弹窗。配置/主页列表显示包图标与联机徽标。
许可证改为 PolyForm Noncommercial（个人自用免费，商业使用需联系
作者 xiaoyuzhou21 取得书面授权）。

v3.6.1 更新：设置 →「关于」新增 GitHub 仓库 / 最新 Release / 反馈 Issue /
安装源地址（复制）/ 安装页链接与「检查更新」；启动后延迟静默检查一次
GitHub 最新 Release（优先按 `StarDock-X.Y.Z-unsigned.ipa` 资产名里的
iOS 版本比较，取不到再退回 tag 比较），有新版弹窗提醒，可关闭该版本提醒。

v3.6 更新：**试验性局域网组网联机**（设置 →「局域网联机（试验性）」）。
同一 Wi-Fi 下一台设备建房显示 4 位配对码，其他设备搜索房间输码加入；
发现走 Bonjour `_stardock._tcp`（TXT `v=1/room/host`，实例名
`StarDock-<短id>`），传输为 TCP newline-delimited JSON（UTF-8，
≤256KB/行）协议 v1，主机中继广播并补 `from`，与 Android 版互通。
网页零改动即可在原生面板/状态胶囊看到联机状态；网页可用
`window.StarDockLAN`（`send/broadcast/onMessage/peers/state`）收发
消息，收到消息派发 `CustomEvent('stardock-lan')`。仅局域网、配对码
确认、断开清理；试验性功能，不影响导入/多开/冷启动/挂起/屏幕适配。
实现见 `HSLAN.h/.m`。

v3.3 更新：**精致化升级，液态玻璃攻坚**。设计系统落地（深蓝
`#0A0F24→#16204A` / 雾蓝白 `#F4F7FF→#E8EEFC` 渐变+双光晕、奶油黄
`#FFE9A8`、薄荷 `#7FE7C4`、卡片 24/按键 18/胶囊全圆连续圆角、
28/20/15/13 字体层级）；玻璃重做为多层材质（systemMaterial +
vibrancy 底、135° 渐变填充透色、140° 五色标镜面描边、115° 斜向
光泽、内暗部、柔和投影），悬浮坞展开过冲形变+按键 24ms 错峰、
按下 0.96 受压反馈、星星呼吸（尊重减少动态效果）。iOS 15 公开
API 近似实现，无私有滤镜；功能逻辑（按键接线/导入选择器/多开
单独存储/退出数据保留/中文默认双语）与 3.2.3 完全一致，覆盖
升级保留数据。

v3.2.3 更新：**App 正式定名「星坞 StarDock」**（原名「HTML空壳 /
HTML Shell」）。中文系统桌面显示「星坞」，英文系统显示「StarDock」，
其他语言回退中文「星坞」（`Info.plist` 基础值中文 +
`zh-Hans.lproj`/`en.lproj` 的 `InfoPlist.strings` 双表
`CFBundleDisplayName`/`CFBundleName`；中文仍是默认语言）。引导页
标题、设置/关于页、配置页等 App 内名称同步，副标题「HTML 运行空壳」
（英文 "HTML runner shell"）；悬浮按键坞原称「星星坞」一并统一为
「星坞 / StarDock」。Bundle ID `com.mystar.htmlshell` 与内部可执行名
`HTMLShell` 不变，覆盖安装即升级、配置与数据保留。图标沿用 3.2.2
新图标：奶油黄折纸星停靠在液态玻璃悬浮坞上、薄荷围巾、深蓝底，
正与「星坞」之名呼应——星星有坞可停靠。功能与 3.2.2 完全一致。

v3.2.2 更新：**全新 App 图标**——奶油黄折纸幸运星 + 薄荷围巾，
液态玻璃描边、深海军蓝底（母版 `icon-master.png`，透明星体
`icon-foreground.png`，`make_icons.py` 由母版生成全尺寸图标/
启动图/星坞把手图；分身仍以底色+围巾配色+编号角标区分）。
功能与 3.2.1 完全一致，覆盖升级保留数据。

v3.2.1 修复（详见随包《修复说明.md》）：

- **中文是默认语言**：仍跟随系统语言——系统英文→英文，系统中文→
  中文，系统为中英之外语言（如日文/法文）→**回退简体中文**（不再
  回退英文）。实现：`CFBundleDevelopmentRegion=zh-Hans`（开发区域/
  回退语言）+ 原生主语言判定（主语言 `en*` 才用英文，其余一律
  `zh-Hans`，即使次选语言是英文也不误显英文）+ 引导页 JS 同规则
  （`navigator.language` 非 `en` 开头默认中文）。Bundle ID 不变，
  覆盖升级保留数据；3.2 七键返回/主页、退出落盘、新建配置自查与
  崩溃记录全部保留。

v3.2 修复（详见随包《修复说明.md》）：

- **星坞七键：明确「返回」+「主页」**。返回=网页历史后退；
  主页=退出到 App 引导/配置主页（不杀进程、不清数据）。无历史时
  点返回直接回主页（不死键）；主页上点返回或「打开当前站点」
  回到离开的原页面。按键组重组为导航组（返回/前进/刷新停止/
  主页）+ 分隔线 + 应用组（导入/多开/设置），横屏/小屏自动
  收缩键高适配安全区；自动隐藏/边缘唤出保持，可见即可点。
- **数据不丢失**：退出/切配置/进后台/返回/前进/刷新/导入前先
  落盘——触发页面 `htmlshell:save` 保存钩子、失焦触发表单保存、
  localStorage 同步写标记并读回验证、表单快照（不含密码/隐藏/
  文件字段）存原生配置目录、触碰 cookie 存储；`interactionState`
  改为落盘持久化，重新打开恢复上次配置与上次页面。数据存储始终
  持久化（每配置独立 `WKWebsiteDataStore`，iOS 17+），退出不调用
  任何清数据 API。限制：WebKit 落盘时机由系统管理，无公开 fsync，
  详见《修复说明.md》。
- **新建配置 P0 自查 + 崩溃记录**：新建配置目录先建后入列、失败
  明确报错不产生半成品配置；数据存储创建异常有兜底；配置列表
  行索引越界防护；全局未捕获异常/致命信号同步写入崩溃记录，
  下次打开「设置 → 操作日志」置顶可见（系统强杀/内存终止无法
  捕获，会以「上次会话未正常结束」标记）。

v3.1 修复与升级：

- **中英双语本地化（简体中文 + English）**：全部界面文案走
  `NSLocalizedString`（以简体中文原文为 key）+
  `zh-Hans.lproj` / `en.lproj` 的 `Localizable.strings`（各 391 条）；
  引导页、星坞按键/无障碍标签、配置列表、导入菜单/进度/结果、
  设置页、自检日志页、全部弹窗/错误/Toast、404 页均已覆盖。
  权限文案与桌面显示名走 `InfoPlist.strings` 双语（v3.2.3 起中文
  「星坞」/ 英文 "StarDock"，克隆包自动带序号）。跟随系统：中文→中文，
  英文→英文，其他语言→回退简体中文（中文为默认语言，v3.2.1；
  `CFBundleLocalizations` + `CFBundleDevelopmentRegion=zh-Hans`，
  原生按主语言判定 `en*` 才英文）。引导页由原生注入语言
  （`{{SHELL_LANG}}`），App 外打开时按 `navigator.language` 同规则
  回退（非 `en` 开头默认中文）。
  已有配置名不改名；新建默认名按当前语言（配置N / Profile N）。
  本地化完整性可用 `python3 tools/check_localizations.py` 自检
  （已并入 `tests/run_tests.sh`）。
- QA 修复：多开/设置长按与点按双触发（长按触发后吞掉随后的
  TouchUpInside）；全隐藏态把手禁用交互+隐藏，不再吞网页点击
  （只保留边缘唤出）。

- 文件选择器改宽容选择（文件类入口 `UTTypeData` + `asCopy:YES`，
  文件夹入口 `UTTypeFolder` + `asCopy:NO`），经微信/QQ/网盘落盘、
  UTI 被标为动态类型/`public.data` 的 `.html` 不再灰掉；选错类型
  按扩展名弹窗说明。导入有进度、成功/失败弹窗。
- 星坞六键复活：胶囊点击手势 `cancelsTouchesInView = NO` +
  `shouldReceiveTouch` 排除按键区（此前默认 YES 吞掉按钮触摸）；
  淡出态点把手第一下直接展开；长按隐藏改为 1.2 秒；拖动阈值
  14pt；入场动画不再把按键 alpha 置 0；后退/前进无历史时点按
  给提示而不是死键。
- 新增「粘贴 HTML 代码」兜底导入（导入页 + 引导页），存为目标
  配置 `index.html` 并加载；URL 导入保留。
- 设置新增「自检 · 操作日志」：记录按键、选择器打开/选中/取消、
  导入结果，可一键复制，方便截图反馈定位。
- **Apple Liquid Glass（液态玻璃）设计升级**：星坞把手与七键
  胶囊、Toast/查找栏/错误卡、引导页卡片与按钮、配置列表卡片、
  导入菜单卡片、设置页卡片与预览、日志页、导航栏统一采用半透明
  毛玻璃材质（`UIVisualEffectView` + 语义 `systemMaterial` /
  `systemThinMaterial` + `UIVibrancyEffect` 高光层）、连续圆角
  胶囊形态、高光边缘细描边，透出背景色彩；深浅色自适应
  （语义材质 + dynamic color + `traitCollectionDidChange` 重染
  图标/描边，移除强制深色）。玻璃永远是非交互背景层
  （`userInteractionEnabled = NO`、置于内容之下），按键点击区
  ≥48pt、文字/图标用动态高对比色，不牺牲可点性与可读性。
  **降级策略**：只用 iOS 13+ 就有的语义材质 API（iOS 15 下限
  内），不用 iOS 26 专有 Liquid Glass API，因此无需
  `@available` 守卫、低版本不崩；新系统上语义材质自动呈现
  当代外观。引导页用 CSS `backdrop-filter: blur+saturate`，
  不支持时降级为半透明填充。

## 构建（Linux，无需 Xcode）

需要：clang、ld64.lld（LLVM 的 Mach-O 链接器）、python3 + Pillow、zip，
以及 theos 风格的 iPhoneOS SDK（例如 `iPhoneOS16.5.sdk`，自行获取，
不要提交进仓库，见 `.gitignore`）。

```bash
# 1) 准备 SDK（示例：theos 的 sdks 仓库，体积较大，只取需要的版本）
git clone --depth 1 https://github.com/theos/sdks.git /tmp/theos-sdks
# 2) 构建主包（未签名 arm64 IPA）
SDK=/tmp/theos-sdks/iPhoneOS16.5.sdk ./build.sh StarDock-<版本>-unsigned.ipa
# 可选：克隆包（桌面多图标，不同 Bundle ID / 独立沙盒）
SDK=/tmp/theos-sdks/iPhoneOS16.5.sdk ./build_all.sh outdir
```

`build.sh` 做的事：`clang -target arm64-apple-ios15.0 -isysroot $SDK`
编译 `main.m` / `unzip_min.c` / `zip_min.c`（ARC、`-Wall -Wextra`），
`ld64.lld` 链接 UIKit/WebKit/Foundation/UniformTypeIdentifiers/
QuartzCore 等框架，组装 `Payload/HTMLShell.app`（Info.plist 注入
Bundle ID/显示名、`www/index.html` 引导页、`make_icons.py` 生成
图标），zip 成 IPA。全程不签名；签名由使用者用自己的证书完成，
仓库里不应出现任何 p12 / mobileprovision / 证书文件。

注意：SDK 无 compiler-rt，源码刻意不用 `@available`，改用运行时
版本判断 + 动态派发。

## GitHub Actions 云构建（思路）

仓库内附 `.github/workflows/build-unsigned-ipa.yml` 示例：Ubuntu
runner 上装 clang/lld/python3-pip，浅克隆 theos/sdks 取
iPhoneOS16.5.sdk，跑 `./build.sh`，把未签名 IPA 作为 artifact 上传。
这样每次 push 都能拿到可自签的包，不需要 Mac。注意 SDK 来源与
许可证由使用者自行确认；workflow 里不要放任何签名证书/密钥，
签名始终在本地/手机上用自己的 p12 完成。该 workflow 为示例，
未在交付环境实跑验证，首次启用请看 Actions 日志微调包名/路径。

## 测试

```bash
./tests/run_tests.sh
```

覆盖解压核心（整站/GBK 文件名/stored/路径穿越拒绝）与 ZIP 写入
往返、进度回调、取消、预检，并运行本地化自检与
`tools/check_dock_and_data.py`（七键接线/返回与退出语义/数据落盘
不变量静态审计）
（`tools/check_localizations.py`：代码 key 与双语 strings 对齐、
格式符一致、无中文文案绕过 NSLocalizedString、引导页中英表对齐）。
UI 行为（选择器、星坞、玻璃材质、真机切语言）无法在 Linux 上
验证，需真机按《修复说明.md》清单逐项确认。

## 结构

- `main.m` — 全部 App 逻辑（星坞按键系统、Liquid Glass 材质
  助手、配置/导入/设置/工具、操作日志、粘贴导入、scheme 服务、
  下载、权限、脚本桥）。按 `#pragma mark` 分节。
- `unzip_min.c/h` — ZIP 解压（stored/deflate、GBK 文件名、CRC、
  路径穿越/symlink 拒绝、进度/取消、zip 炸弹防线）。
- `zip_min.c/h` — ZIP 写入（配置备份包导出）。
- `www/index.html` — 内置引导页（空配置时显示，桥 token + 语言注入，
  玻璃 CSS + 深浅色，中英双语）。
- `zh-Hans.lproj/` / `en.lproj/` — `Localizable.strings`（界面文案，
  各 391 条）+ `InfoPlist.strings`（显示名/权限/文档类型）。
  显示名双表为真实名称（星坞 / StarDock），`build.sh` 仅在克隆构建时替换为带序号名。
- `tools/check_localizations.py` — 本地化完整性自检。
- `make_icons.py` — 图标/启动图生成（自生成素材，见下）。
- `Info.plist` / `PrivacyInfo.xcprivacy` — 权限声明与隐私清单。
- `LICENSE` — PolyForm Noncommercial 1.0.0（个人自用免费，商业需作者书面授权）。`THIRD_PARTY_NOTICES.md` — 借鉴出处声明。

## 源码开放（非商业许可）与素材说明

本项目以 PolyForm Noncommercial License 1.0.0 发布（见 `LICENSE`，
Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock）：个人自用免费，
商业使用需联系作者 xiaoyuzhou21 取得书面授权。图标/启动图/星星把手均为
`make_icons.py` 与代码内绘制自生成，可随源码再分发；引导页星星
为手写 SVG。未整仓 fork 任何项目，未复制 GPL/AGPL/无许可证
项目代码；借鉴的思路与许可证兼容零件（WebSpace MIT 容器隔离
经验等）见 `THIRD_PARTY_NOTICES.md`。Liquid Glass 为 Apple 的
设计语言名称，本项目仅以系统公开材质 API 实现相近视觉，
未使用 Apple 专有素材。

---

<a id="english"></a>

# 星坞 StarDock v3.20.0 — Source

**星坞 StarDock · HTML runner shell**（HTML 运行空壳）

[简体中文](#星坞-stardock-v3150--源码) | English

An iOS HTML runner shell: StarDock ships empty, nothing pre-packed. Import HTML /
ZIP / folders / links / clipboard / pasted code inside the app and the
whole site loads fully parsed; multiple in-app profiles, each with
separate storage. Produces an **unsigned IPA** that you sign on-device
with your own p12 certificate (e.g. via a sideloading signer) — no
computer needed. Bundle ID `com.mystar.htmlshell`. Current version: iOS 3.20.0 / Android 1.18.0 / Desktop 1.12.0 (Release `v3.20.0`);
installing over the old version upgrades in place and keeps all
profiles and data. Minimum iOS 15; per-profile `WKWebsiteDataStore`
needs iOS 17+ (older versions isolate by separate origin).

Current feature set: in-app StarDock Curated library (search/filter,
one-tap import; official curated packages are encrypted + watermarked,
ordinary packages unrestricted); LAN multiplayer is LAN v2 tiered
encryption (experimental: QR verified / manual-code unverified /
old-peer labelled plaintext, host can require encryption-only);
share/open/deep-link imports **create a new profile by default**
(name prefilled, current profile untouched; switchable in the
confirmation; in-app import still goes to the current profile);
profiles can get a **home-screen shortcut** straight to their HTML
(long-press a profile → "Add to Home Screen", via a Shortcuts
"Open URL" action). Signing: iOS is an unsigned IPA you self-sign;
Android is a release-signed APK; desktop builds are unsigned /
not notarized. This project is source-available under a
noncommercial license, not OSI open source (see license section).

## Historical release notes (versions at the time, not current)

The notes below describe historical releases; their version numbers
are the versions at the time, not the current version. For the
current version see the version line above and `version.json`.

## Bilingual UI (Simplified Chinese + English)

Chinese is the default language (v3.2.1). The interface follows the
system language: English → English, Chinese → Simplified Chinese, and
anything else (e.g. Japanese/French) → Simplified Chinese fallback,
never English (`CFBundleLocalizations` = [zh-Hans, en],
`CFBundleDevelopmentRegion` = zh-Hans, plus a native primary-language
check: English only when the primary language is en*). All native copy goes through
`NSLocalizedString` (Simplified Chinese source text as the key) with
`zh-Hans.lproj` / `en.lproj` `Localizable.strings` (391 entries each):
guide page, StarDock keys and accessibility labels, profiles list,
import menu/progress/results, Settings, the self-check operation log,
and every alert/error/toast, plus the built-in 404 page. Permission
prompts and the home-screen name are localized via
`InfoPlist.strings` ("星坞" / "StarDock"; clone builds keep
their numbers in both languages). The guide page receives the policy
language from native code (`{{SHELL_LANG}}`) and falls back to
`navigator.language` with the same rule (non-en → Chinese) when opened
outside the app. Existing profile names are never renamed; only new
default names follow the current language (配置N / Profile N).
Verify completeness with `python3 tools/check_localizations.py`
(also run by `tests/run_tests.sh`).

v3.3: **polish release, liquid-glass overhaul**. Design system
(deep-navy / mist blue-white gradients with dual glows, cream
#FFE9A8, mint #7FE7C4, 24/18/full-round continuous corners,
28/20/15/13 type scale); glass rebuilt as a layered material
(systemMaterial + vibrancy, 135-degree gradient fill, 140-degree
five-stop specular rim, 115-degree sheen, inner shade, soft
shadow); dock expand overshoot morph with 24ms key stagger, 0.96
press feedback, breathing star (Reduce Motion respected). iOS 15
public APIs only; functional behaviour identical to 3.2.3.

v3.2.3: **renamed 星坞 StarDock** (formerly "HTML空壳 / HTML Shell"). Chinese systems show 星坞 on the Home screen, English systems show StarDock, other languages fall back to 星坞 (Chinese base values in Info.plist + zh-Hans/en InfoPlist.strings, both CFBundleDisplayName and CFBundleName; Chinese remains the default language). In-app names (guide title, Settings/About, profiles) match, with the subtitle "HTML runner shell" (HTML 运行空壳). Bundle ID `com.mystar.htmlshell` and the internal executable name `HTMLShell` are unchanged, so installing over the old version upgrades in place and keeps all data. The v3.2.2 icon is kept: the cream-yellow origami star docked on a liquid-glass floating dock, mint scarf, deep navy — a star with a dock to moor at, matching the name. No functional change from v3.2.2.

v3.2.2: **brand-new app icon** — cream-yellow origami lucky star
with a mint scarf, liquid-glass rim light on deep navy (master
`icon-master.png`, transparent star `icon-foreground.png`;
`make_icons.py` derives all icon sizes, launch image and dock
handle from them; clones keep palette + number-badge variants).
No functional change from v3.2.1; in-place upgrade keeps all data.

## v3.2.1 fix

- **Chinese is the default language**: system English → English,
  system Chinese → Chinese, any other system language (e.g.
  Japanese/French) → Simplified Chinese fallback instead of English.
  Bundle ID unchanged; in-place upgrade keeps all data; all v3.2
  fixes retained.

## v3.2 fixes

- **Seven StarDock keys with explicit Back + Home.** Back = web
  history back; Home = exit to the guide/profile home page (never
  kills the process, never clears data). Back with no history exits
  to Home instead of being a dead key; on Home, Back or "Open
  Current Site" returns to the exact page left. Keys regrouped as
  navigation (Back/Forward/Reload/Home) + separator + app
  (Import/Profiles/Settings); key height shrinks to fit short
  screens/landscape; auto-hide and edge wake-up unchanged, visible
  always means tappable.
- **No data loss on exit.** Before exit / profile switch /
  backgrounding / back / forward / reload / import, page data is
  flushed: an `htmlshell:save` hook is dispatched, the focused
  field is blurred so form save handlers run, a localStorage marker
  is written and read back, form fields are snapshotted natively
  (never password/hidden/file), and the cookie store is touched.
  `interactionState` is now persisted to disk; relaunch restores the
  last profile and last page. Storage is always persistent
  (per-profile `WKWebsiteDataStore` on iOS 17+); exit never calls
  any data-clearing API. Limit: WebKit owns disk-commit timing and
  exposes no fsync — see the release notes.
- **Create-profile P0 audit + crash record**: the profile directory
  is created before the index entry and failures are reported
  instead of leaving half-created profiles; data-store creation is
  exception-guarded; profile-list row access is bounds-checked;
  uncaught exceptions / fatal signals are written synchronously to a
  crash record shown at the top of Settings > Operation Log on next
  launch (system kills / OOM cannot be caught and are marked as
  "previous session did not end cleanly").

## v3.1 fixes

- Document picker is permissive for file entries (`UTTypeData` +
  `asCopy:YES`; folder entry stays `UTTypeFolder` + `asCopy:NO`), so
  `.html` files saved via chat/cloud apps (dynamic UTI / `public.data`)
  are no longer greyed out. Wrong types get an explanatory alert after
  picking. Imports show progress plus success/failure alerts.
- StarDock keys work again: the capsule tap gesture no longer cancels
  button touches (`cancelsTouchesInView = NO` + `shouldReceiveTouch`
  exclusion). The faded handle expands on the first tap; long-press to
  hide is 1.2 s; back/forward with no history show a toast instead of
  being dead keys. QA fixes: long-pressing Profiles/Settings no longer
  double-fires the tap action on finger-lift (the trailing
  TouchUpInside is swallowed), and the fully-hidden handle is hidden
  and non-interactive so it can't swallow web-page taps (edge wake-up
  remains).
- Paste-HTML-code import fallback (import page + guide page); URL and
  clipboard import retained.
- Self-check operation log (Settings): records key taps, picker
  open/select/cancel, and import outcomes; one-tap copy.
- Liquid Glass look with public semantic materials only
  (`UIVisualEffectView` / `systemMaterial` / vibrancy), light/dark
  adaptive, glass always a non-interactive background layer, tap
  targets ≥ 48 pt. No iOS 26-only APIs, so the iOS 15 floor holds.

## Build (Linux, no Xcode)

Needs clang, ld64.lld, python3 + Pillow, zip, and a theos-style
iPhoneOS SDK (e.g. `iPhoneOS16.5.sdk`; obtain it yourself, never
commit it — see `.gitignore`).

```bash
git clone --depth 1 https://github.com/theos/sdks.git /tmp/theos-sdks
SDK=/tmp/theos-sdks/iPhoneOS16.5.sdk ./build.sh StarDock-<版本>-unsigned.ipa
# Optional clone IPAs (separate bundle IDs / sandboxes):
SDK=/tmp/theos-sdks/iPhoneOS16.5.sdk ./build_all.sh outdir
```

`build.sh` compiles `main.m` / `unzip_min.c` / `zip_min.c` with
`clang -target arm64-apple-ios15.0` (ARC, `-Wall -Wextra`), links with
`ld64.lld`, and assembles `Payload/HTMLShell.app` (Info.plist with
bundle ID/display name injected, `www/index.html` guide page,
`zh-Hans.lproj` + `en.lproj` with display-name placeholders
substituted, icons from `make_icons.py`). Nothing is signed; signing
is done by the user with their own certificate. No p12 /
mobileprovision / certificate files belong in the repo. Note: the SDK
has no compiler-rt, so the source deliberately avoids `@available`
and uses runtime version checks + dynamic dispatch.

A sample GitHub Actions workflow (`.github/workflows/`) builds the
unsigned IPA on Ubuntu; it has not been run in the delivery
environment — check the first Actions log and adjust package names.

## Tests

```bash
./tests/run_tests.sh
```

Covers the unzip core (whole site / GBK names / stored / path-traversal
rejection), ZIP write round-trip, progress, cancel and preflight, plus
the localization self-check. UI behavior (picker, StarDock, glass,
on-device language switching) can't be verified on Linux; confirm on
a real iPhone using the checklist in the bundled release notes.

## Layout

- `main.m` — all app logic (StarDock, glass helpers, profiles /
  import / settings / tools, operation log, paste import, scheme
  serving, downloads, permissions, script bridge).
- `unzip_min.c/h`, `zip_min.c/h` — ZIP read/write cores.
- `www/index.html` — built-in bilingual guide page.
- `zh-Hans.lproj/`, `en.lproj/` — localization resources.
- `tools/check_localizations.py` — localization completeness check.
- `make_icons.py` — icon/launch-image generation (self-generated art).
- `Info.plist` / `PrivacyInfo.xcprivacy` — permissions & privacy.
- `LICENSE` — PolyForm Noncommercial 1.0.0 (free for personal use; commercial use needs written permission). `THIRD_PARTY_NOTICES.md` — credits (with English
  summary).

## Source-available (noncommercial) & assets

PolyForm Noncommercial License 1.0.0 (Copyright © 2026 xiaoyuzhou21 /
星坞 StarDock): free for personal use; commercial use requires written
permission from the author (contact xiaoyuzhou21). Icons, launch image,
StarDock handle and guide-page star are generated in-project and
redistributable with the source under the same terms. No project was forked wholesale; borrowing credits
(WebSpace MIT, flutter_inappwebview fork Apache-2.0, etc.) are in
`THIRD_PARTY_NOTICES.md`. "Liquid Glass" is Apple's design-language
name; this project only uses public material APIs, no Apple assets.
