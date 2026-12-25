# HTML空壳 (HTMLShell) v3.1 — 源码

简体中文 | [English](#english)（中英双语界面，跟随系统语言）

iOS HTML 空壳：空壳默认是空的，不用预先打包。App 内导入 HTML / ZIP /
文件夹 / 链接 / 剪贴板 / 粘贴代码，整站全解析加载；App 内多开多配置，
每配置单独存储。产出**未签名 IPA**，用全能签等工具 + 你自己的 p12 证书
在手机上签名安装。Bundle ID `com.mystar.htmlshell`，版本 3.1，
覆盖安装即升级、保留原有配置与数据。最低 iOS 15；每配置独立
`WKWebsiteDataStore` 需 iOS 17+（低版本按独立 origin 隔离）。

v3.1 修复与升级（详见随包《修复说明.md》）：

- **中英双语本地化（简体中文 + English）**：全部界面文案走
  `NSLocalizedString`（以简体中文原文为 key）+
  `zh-Hans.lproj` / `en.lproj` 的 `Localizable.strings`（各 355 条）；
  引导页、星星坞按键/无障碍标签、配置列表、导入菜单/进度/结果、
  设置页、自检日志页、全部弹窗/错误/Toast、404 页均已覆盖。
  权限文案与桌面显示名走 `InfoPlist.strings` 双语（中文「HTML空壳」/
  英文 "HTML Shell"，克隆包自动带序号）。跟随系统：中文→中文，
  英文→英文，其他语言→回退英文（`CFBundleLocalizations` +
  `CFBundleDevelopmentRegion=en`）。引导页由原生注入语言
  （`{{SHELL_LANG}}`），App 外打开时按 `navigator.language` 同规则回退。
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
- 星星坞六键复活：胶囊点击手势 `cancelsTouchesInView = NO` +
  `shouldReceiveTouch` 排除按键区（此前默认 YES 吞掉按钮触摸）；
  淡出态点把手第一下直接展开；长按隐藏改为 1.2 秒；拖动阈值
  14pt；入场动画不再把按键 alpha 置 0；后退/前进无历史时点按
  给提示而不是死键。
- 新增「粘贴 HTML 代码」兜底导入（导入页 + 引导页），存为目标
  配置 `index.html` 并加载；URL 导入保留。
- 设置新增「自检 · 操作日志」：记录按键、选择器打开/选中/取消、
  导入结果，可一键复制，方便截图反馈定位。
- **Apple Liquid Glass（液态玻璃）设计升级**：星星坞把手与六键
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
SDK=/tmp/theos-sdks/iPhoneOS16.5.sdk ./build.sh HTMLShell-3.1-unsigned.ipa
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
往返、进度回调、取消、预检，并运行本地化自检
（`tools/check_localizations.py`：代码 key 与双语 strings 对齐、
格式符一致、无中文文案绕过 NSLocalizedString、引导页中英表对齐）。
UI 行为（选择器、星星坞、玻璃材质、真机切语言）无法在 Linux 上
验证，需真机按《修复说明.md》清单逐项确认。

## 结构

- `main.m` — 全部 App 逻辑（星星坞按键系统、Liquid Glass 材质
  助手、配置/导入/设置/工具、操作日志、粘贴导入、scheme 服务、
  下载、权限、脚本桥）。按 `#pragma mark` 分节。
- `unzip_min.c/h` — ZIP 解压（stored/deflate、GBK 文件名、CRC、
  路径穿越/symlink 拒绝、进度/取消、zip 炸弹防线）。
- `zip_min.c/h` — ZIP 写入（配置备份包导出）。
- `www/index.html` — 内置引导页（空配置时显示，桥 token + 语言注入，
  玻璃 CSS + 深浅色，中英双语）。
- `zh-Hans.lproj/` / `en.lproj/` — `Localizable.strings`（界面文案，
  各 355 条）+ `InfoPlist.strings`（显示名/权限/文档类型）。
  显示名占位符由 `build.sh` 按克隆序号替换。
- `tools/check_localizations.py` — 本地化完整性自检。
- `make_icons.py` — 图标/启动图生成（自生成素材，见下）。
- `Info.plist` / `PrivacyInfo.xcprivacy` — 权限声明与隐私清单。
- `LICENSE` — MIT。`THIRD_PARTY_NOTICES.md` — 借鉴出处声明。

## 开源与素材说明

本项目以 MIT License 开源（见 `LICENSE`，版权行
"my star contributors"）。图标/启动图/星星把手均为
`make_icons.py` 与代码内绘制自生成，可随源码再分发；引导页星星
为手写 SVG。未整仓 fork 任何项目，未复制 GPL/AGPL/无许可证
项目代码；借鉴的思路与许可证兼容零件（WebSpace MIT 容器隔离
经验等）见 `THIRD_PARTY_NOTICES.md`。Liquid Glass 为 Apple 的
设计语言名称，本项目仅以系统公开材质 API 实现相近视觉，
未使用 Apple 专有素材。

---

<a id="english"></a>

# HTML Shell (HTML空壳) v3.1 — Source

[简体中文](#html空壳-htmlshell-v31--源码) | English

An iOS HTML shell: it ships empty, nothing pre-packed. Import HTML /
ZIP / folders / links / clipboard / pasted code inside the app and the
whole site loads fully parsed; multiple in-app profiles, each with
separate storage. Produces an **unsigned IPA** that you sign on-device
with your own p12 certificate (e.g. via a sideloading signer) — no
computer needed. Bundle ID `com.mystar.htmlshell`, version 3.1;
installing over the old version upgrades in place and keeps all
profiles and data. Minimum iOS 15; per-profile `WKWebsiteDataStore`
needs iOS 17+ (older versions isolate by separate origin).

## Bilingual UI (Simplified Chinese + English)

The interface follows the system language: Chinese → Simplified
Chinese, English → English, anything else → English fallback
(`CFBundleLocalizations` = [zh-Hans, en],
`CFBundleDevelopmentRegion` = en). All native copy goes through
`NSLocalizedString` (Simplified Chinese source text as the key) with
`zh-Hans.lproj` / `en.lproj` `Localizable.strings` (355 entries each):
guide page, Star Dock keys and accessibility labels, profiles list,
import menu/progress/results, Settings, the self-check operation log,
and every alert/error/toast, plus the built-in 404 page. Permission
prompts and the home-screen name are localized via
`InfoPlist.strings` ("HTML空壳" / "HTML Shell"; clone builds keep
their numbers in both languages). The guide page receives the
bundle's preferred localization from native code (`{{SHELL_LANG}}`)
and falls back to `navigator.language` with the same rule when opened
outside the app. Existing profile names are never renamed; only new
default names follow the current language (配置N / Profile N).
Verify completeness with `python3 tools/check_localizations.py`
(also run by `tests/run_tests.sh`).

## v3.1 fixes

- Document picker is permissive for file entries (`UTTypeData` +
  `asCopy:YES`; folder entry stays `UTTypeFolder` + `asCopy:NO`), so
  `.html` files saved via chat/cloud apps (dynamic UTI / `public.data`)
  are no longer greyed out. Wrong types get an explanatory alert after
  picking. Imports show progress plus success/failure alerts.
- Star Dock keys work again: the capsule tap gesture no longer cancels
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
SDK=/tmp/theos-sdks/iPhoneOS16.5.sdk ./build.sh HTMLShell-3.1-unsigned.ipa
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
the localization self-check. UI behavior (picker, Star Dock, glass,
on-device language switching) can't be verified on Linux; confirm on
a real iPhone using the checklist in the bundled release notes.

## Layout

- `main.m` — all app logic (Star Dock, glass helpers, profiles /
  import / settings / tools, operation log, paste import, scheme
  serving, downloads, permissions, script bridge).
- `unzip_min.c/h`, `zip_min.c/h` — ZIP read/write cores.
- `www/index.html` — built-in bilingual guide page.
- `zh-Hans.lproj/`, `en.lproj/` — localization resources.
- `tools/check_localizations.py` — localization completeness check.
- `make_icons.py` — icon/launch-image generation (self-generated art).
- `Info.plist` / `PrivacyInfo.xcprivacy` — permissions & privacy.
- `LICENSE` — MIT. `THIRD_PARTY_NOTICES.md` — credits (with English
  summary).

## Open source & assets

MIT licensed ("my star contributors"). Icons, launch image, Star Dock
handle and guide-page star are generated in-project and redistributable
with the source. No project was forked wholesale; borrowing credits
(WebSpace MIT, flutter_inappwebview fork Apache-2.0, etc.) are in
`THIRD_PARTY_NOTICES.md`. "Liquid Glass" is Apple's design-language
name; this project only uses public material APIs, no Apple assets.
