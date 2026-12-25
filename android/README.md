# 星坞 StarDock for Android — HTML 运行空壳（在手机上运行本地 HTML）

> ⚠️ **实验版 — Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。**
> 请在 GitHub 反馈问题（机型 / Android 版本 / 问题描述）：
> https://github.com/xiaoyuzhou21/htmlshell-ios

空壳 App：默认是空的，HTML 全部在 **App 内导入**，不用电脑、不用重新
打包。与 iOS 版 HTML空壳 功能对齐的 Android 同步版。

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

## 安装

`HTMLShell-android-1.1.3-debug.apk` 为 **debug 签名**，可直接安装测试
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
./build.sh                              # -> build/HTMLShell-android-1.1.3-debug.apk
```

仓库内含 GitHub Actions 工作流（`.github/workflows/build-android.yml`），
可在云端自动构建 debug APK。纯逻辑单测在 `tests/ProfileLogicTest.java`
（运行方式见文件头注释）。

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

## 已知限制

- Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。社区测试清单见 `TESTING.md`。
- 删除配置会删其文件；其 WebView 数据目录需清除 App 数据时回收
  （framework 无对应 API）。
- Blob/data URL 下载暂不支持；http(s) 下载落到下载目录。
- 密码 ZIP、rar/7z 不支持，请重新打普通 ZIP。

## 许可证

MIT — 见 `LICENSE`。第三方声明见 `THIRD_PARTY_NOTICES.md`。

---

# 星坞 StarDock for Android — HTML runner shell (run local HTML on your phone) (English)

> ⚠️ **EXPERIMENTAL BUILD — The Android version has only been lightly
> verified on an emulator and may contain potential issues. Community
> testing on real devices is welcome.** Please report issues (device
> model / Android version / what happened) on GitHub:
> https://github.com/xiaoyuzhou21/htmlshell-ios

An empty-shell app: it starts empty, and you import your HTML **inside
the app** — no computer, no repackaging. Android counterpart of the iOS
HTMLShell, feature-aligned with the iOS core.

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

## Install

`HTMLShell-android-1.1.3-debug.apk` is signed with a **debug key** so
it can be installed directly for testing (allow "install unknown
apps" for your file manager / browser). It is not a store release
signature. Requires **Android 9 (API 28) or newer**.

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
./build.sh                              # -> build/HTMLShell-android-1.1.3-debug.apk
```

A GitHub Actions workflow (`.github/workflows/build-android.yml`)
builds the debug APK in the cloud. Pure-logic unit tests live in
`tests/ProfileLogicTest.java` (see its header for how to run them).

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

## Known limitations

- The Android version has only been lightly verified on an emulator
  and may contain potential issues. Community testing on real devices
  is welcome — see `TESTING.md`.
- Deleting a profile removes its files; its WebView data directory is
  reclaimed when app data is cleared (no framework API for it).
- Blob/data-URL downloads are not supported yet; http(s) downloads go
  to the Downloads folder.
- Password-protected ZIP and rar/7z are not supported; re-pack as a
  plain ZIP.

## License

MIT — see `LICENSE`. Third-party notices in `THIRD_PARTY_NOTICES.md`.
