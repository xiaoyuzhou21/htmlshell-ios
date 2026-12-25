# HTMLShell for Android — run local HTML on your phone

> ⚠️ **EXPERIMENTAL BUILD — only lightly verified on an emulator (plus
> limited real-device feedback); potential issues may exist.
> Community real-device testing is warmly invited.** Please report issues (device model / Android version /
> what happened) on GitHub: https://github.com/xiaoyuzhou21/htmlshell-ios
>
> ⚠️ **实验版 — 仅经模拟器轻度验证（及少量真机反馈），可能存在潜在
> 问题。诚邀社区真机测试反馈。**请在 GitHub 反馈问题
> （机型 / Android 版本 / 问题描述）：
> https://github.com/xiaoyuzhou21/htmlshell-ios

An empty-shell app: it starts empty, and you import your HTML **inside the
app** — no computer, no repackaging. Android counterpart of the iOS
HTMLShell, feature-aligned with the iOS core.

空壳 App：默认是空的，HTML 全部在 **App 内导入**，不用电脑、不用重新打包。
与 iOS 版 HTML空壳 功能对齐的 Android 同步版。

## Features / 功能

- **In-app import** — `.html` / `.htm` single file or `.zip` whole-site
  bundle via the system file picker (SAF, `*/*` so files are always
  selectable, extension validated after picking). ZIP extraction includes
  path-traversal protection, GBK fallback for Chinese filenames, automatic
  `index.html` discovery, staging + rollback (previous site kept).
  Paste-HTML and import-from-URL fallbacks included.
  **App 内导入** — 文件选择器选 `.html`/`.htm`/`.zip` 整站；
  解压含路径穿越防护、中文文件名（GBK 回退）、自动找 `index.html`、
  失败不破坏原站点。另有粘贴代码、链接导入兜底。
- **Full parsing** — sites are served under a virtual HTTPS origin
  (`https://app.htmlshell.local/`) so relative css/js/images, `fetch`,
  localStorage, ES modules and media Range seeking work. JS dialogs, file
  upload inputs, downloads (to the Downloads folder), fullscreen video,
  geolocation / camera / microphone permission prompts.
  **全解析** — 虚拟 HTTPS 源托管整站，相对路径、fetch、localStorage、
  媒体拖动都可用；JS 弹窗、文件上传、下载、全屏视频、定位/相机/麦克风权限齐全。
- **Multi-open profiles, separate storage** — create / switch / rename /
  delete profiles inside the app. Each profile has its own file directory
  and its own WebView data directory (`setDataDirectorySuffix`, API 28+),
  so localStorage / cookies / cache / IndexedDB never mix. Switching a
  profile briefly restarts the app process (framework requirement for the
  data-directory suffix).
  **App 内多开，单独存储** — 新建/切换/重命名/删除配置；每配置独立文件
  目录 + 独立 WebView 数据目录，localStorage/cookie/缓存/IndexedDB 互不串。
  切换配置会短暂重启 App（framework 限制）。
- **Floating glass dock** — native buttons, always tappable with feedback:
  back / forward / reload-stop / import / profiles / settings. Auto-hide,
  always-show and hidden (tap edge to reveal) modes; drag to move, snaps to
  either edge, position remembered. Liquid-glass style approximated with
  translucency + highlight stroke (Android framework has no backdrop blur
  for arbitrary views).
  **液态玻璃悬窗** — 原生按键、置顶可点、有反馈；自动隐藏/常显/完全隐藏
  三模式，可拖动换边并记住位置。玻璃效果为半透明+高光描边近似。
- **Bilingual, follows system language** — Simplified Chinese + English;
  other system languages fall back to English.
  **中英双语，跟随系统语言** — 其他语言回退英文。
- **Self-check log** — Settings → Self-check log shows recent actions,
  handy for screenshots in bug reports.
  **自检日志** — 设置里可看最近操作，方便截图反馈。

## Install / 安装

`HTMLShell-android-1.0-debug.apk` is signed with a **debug key** so it can
be installed directly for testing (allow "install unknown apps" for your
file manager / browser). It is not a store release signature.
Requires **Android 9 (API 28) or newer**.

APK 为 **debug 签名**，可直接安装测试（需允许来源 App「安装未知应用」），
不是商店发布签名。需要 **Android 9（API 28）及以上**。

## Build from source / 从源码构建

No Android Studio or Gradle needed — pure framework Java, zero third-party
dependencies, built with `aapt2 + javac + d8 + zipalign + apksigner`.

无需 Android Studio / Gradle：纯 framework Java、零第三方依赖，
用 `aapt2 + javac + d8 + zipalign + apksigner` 命令行构建。

```bash
# 1) Install JDK 17
# 2) Install Android command-line tools, then:
sdkmanager "platforms;android-34" "build-tools;34.0.0"
# 3) Build:
export ANDROID_HOME=$HOME/Android/Sdk   # your SDK path
./build.sh                              # -> build/HTMLShell-android-1.0-debug.apk
```

A GitHub Actions workflow (`.github/workflows/build-android.yml`) builds
the debug APK in the cloud and uploads it as an artifact.
仓库内含 GitHub Actions 工作流，可在云端自动构建 debug APK。

## Known limitations / 已知限制

- Only lightly verified on an emulator (plus limited real-device
  feedback); potential issues may exist — see `TESTING.md` for the
  community test checklist. / 仅经模拟器轻度验证（及少量真机反馈），
  可能存在潜在问题，社区测试清单见 `TESTING.md`。
- Deleting a profile removes its files; its WebView data directory is
  reclaimed when app data is cleared (no framework API to delete another
  profile's data directory). / 删除配置会删其文件；其 WebView 数据目录需
  清除 App 数据时回收（framework 无对应 API）。
- Blob/data-URL downloads are not supported yet; http(s) downloads go to
  the Downloads folder. / blob/data 下载暂不支持；http(s) 下载落到下载目录。
- Password-protected ZIP and rar/7z are not supported; re-pack as a plain
  ZIP. / 密码 ZIP、rar/7z 不支持，请重新打普通 ZIP。

## License / 许可证

MIT — see `LICENSE`. Third-party notices in `THIRD_PARTY_NOTICES.md`.
