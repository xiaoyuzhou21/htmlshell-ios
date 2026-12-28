<div align="center">

<img src="assets/hero.png" alt="StarDock — a cream-yellow origami star with a mint scarf, docked on a liquid-glass bar over deep navy" width="100%">

# StarDock 星坞

**A dock on your phone for your own HTML.**
A source-available empty-shell app (free for personal use; commercial use requires written permission) for running local HTML on iPhone & Android — no computer, no repackaging, just import inside the app.

[简体中文](README.md) · [English](README.en.md)

[![License: PolyForm Noncommercial](https://img.shields.io/github/license/xiaoyuzhou21/htmlshell-ios?style=flat-square&color=0b2a4a)](LICENSE)
[![Latest release](https://img.shields.io/github/v/release/xiaoyuzhou21/htmlshell-ios?style=flat-square&color=0b2a4a)](https://github.com/xiaoyuzhou21/htmlshell-ios/releases)
[![iOS 15+](https://img.shields.io/badge/iOS-15%2B-0b2a4a?style=flat-square&logo=apple&logoColor=white)](#download--install)
[![Android 9+ · experimental](https://img.shields.io/badge/Android-9%2B_%C2%B7_experimental-0b2a4a?style=flat-square&logo=android&logoColor=7fe3c3)](#download--install)
[![Chinese by default · bilingual](https://img.shields.io/badge/Chinese_by_default-bilingual_UI-0b2a4a?style=flat-square)](#features)

</div>

> ⚠️ **The Android build is EXPERIMENTAL — only lightly verified on an emulator (plus limited real-device feedback); potential issues may exist. Community real-device testing is warmly invited.**
> Please try the checklist in [docs/testing-android.md](docs/testing-android.md) and report results via
> [Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues) (device model / Android version / what happened).

StarDock starts **empty**: no web content is preinstalled, and all of your HTML is
imported **inside the app**. Import a single `.html` file or a whole-site `.zip`
(css / js / images included) and it is parsed and loaded in full —
a dock where your star of a page can berth and shine.

## Features

| | Feature | Details |
| --- | --- | --- |
| 📥 | **In-app import** | `.html` / `.htm` / `.zip` whole site / folder (iOS) / URL / clipboard / paste code; automatic `index.html` discovery, Chinese (GBK) filenames, path-traversal protection, staging + rollback so a failed import leaves the existing site in place |
| 🧩 | **Full parsing** | Relative paths, `localStorage`, cookies, fetch, media playback, JS dialogs, file upload / download, camera / mic / location prompts — whole sites run as-is where the platform WebView supports the APIs involved (some browser-only APIs may be unavailable) |
| 🗂️ | **Multi-open profiles, separate storage** | Create / switch / rename / delete profiles inside one app; each profile keeps its own files and web data in separate storage (isolation strength depends on the platform WebView's storage partitioning) |
| 🫧 | **Liquid-glass floating dock** | Native buttons (back / forward / reload / home / import / profiles / settings); exiting via back or home keeps persisted data (unpersisted state can still be lost on crash/system reclaim — use full backup for anything important); auto-hide / always-show / fully-hidden modes, drag to either edge, position remembered, designed to stay out of the content's way; liquid-glass note: iOS 26+ uses the system UIGlassEffect material with real refraction, while older iOS, Android and desktop use approximations (desktop includes SVG displacement refraction, but is not a system material) |
| 🌐 | **LAN multiplayer (experimental)** | Create/join a room on the same Wi-Fi (4-digit pairing code), sync state across devices, multiplayer mini-game message channel; pages can use the `window.StarDockLAN` API — see [examples/lan-party.html](examples/lan-party.html) and [docs/lan-protocol.en.md](docs/lan-protocol.en.md). ⚠️ LAN v2 encrypted multiplayer (experimental): QR join is verified-encrypted, manual 4-digit code is unverified-encrypted, old peers fall back to labelled plaintext, host can require encryption-only; do not send sensitive data on public Wi-Fi |
| 🛍️ | **StarDock Picks (in-app)** | Browse the curated library in-app on all three platforms, search/filter, one-tap import (mirror fallback, SHA256 verification, permission confirmation); official picks are encrypted with watermark provenance, ordinary packages unrestricted |
| 💻 | **Desktop app** | Mac DMG + Windows EXE + Linux AppImage/deb (experimental dev edition, not verified on real Linux hardware, aimed at dev tooling/MCP/CLI/preview debugging): import/multi-profile/suspend preview aligned with mobile, plus phone-interface simulation (Dynamic Island/notch/punch-hole, multiple sizes side by side, portrait/landscape), file-change auto-reload, console, screenshot export, and same-Wi-Fi LAN networking with phones (experimental). Unsigned — see the [desktop guide](docs/desktop-guide.en.md) for first-open steps |
| 🌏 | **Bilingual UI** | Simplified Chinese (default) + English, follows system language; other system languages fall back to Chinese |
| ✍️ | **Self-signing friendly** | iOS ships as an unsigned IPA you sign with your own certificate or free Apple ID (see below); Android is a release-signed APK that installs directly (old debug-signed builds need one uninstall/reinstall) |

## Screenshots

> The images below are **real runtime renders**, not design mockups: the desktop shot is the Electron app actually running; the PWA and example are real browser renders at phone size (simulated rendering). They are not passed off as phone device screenshots.

<div align="center">

| Desktop home (real app) | PWA lite (browser render) | Example game (simulated render) |
| --- | --- | --- |
| <img src="assets/shot-desktop-home.png" alt="Desktop app actually running: import and profiles" width="420"> | <img src="assets/shot-pwa.png" alt="PWA lite real browser render" width="200"> | <img src="assets/shot-example-mobile.png" alt="Example game simulated phone-size render" width="200"> |

| Install page (browser render) |
| --- |
| <img src="assets/shot-install.png" alt="GitHub Pages install page real browser render" width="640"> |

</div>

## Download & install

Get the latest build from [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases)
(current release: **iOS 3.25.1 / Android 1.23.1 / Desktop 1.17.1**, Release `v3.25.1`):

| Platform | Requires | Package | Install |
| --- | --- | --- | --- |
| iOS | iOS 15+ | Unsigned IPA | Sign it yourself — see below and the [signing guide](docs/signing-guide.md) |
| Android | Android 9+ (API 28+) | Release-signed APK | Installs directly. **Experimental — only lightly verified on an emulator; community real-device testing invited** |
| macOS | macOS 11+ (Apple Silicon) | Unsigned, not notarized DMG | See [desktop guide](docs/desktop-guide.en.md); first open needs System Settings “Open Anyway” |
| Windows | Windows 10+ 64-bit | Unsigned EXE (installer/portable) | SmartScreen: More info → Run anyway; see [desktop guide](docs/desktop-guide.en.md) |
| Linux | x86_64 (glibc distros) | AppImage / deb (**experimental dev edition, not verified on real hardware**) | Developer-focused: preview/debug + MCP/CLI toolchain; version and download per the official Release page, see [desktop guide](docs/desktop-guide.en.md) |

Installing over an existing copy keeps your profiles and data (bundle / package IDs unchanged).

### iOS: signing the unsigned IPA

iOS only installs signed apps, and signing is tied to *your own* certificate
or Apple ID, so this project ships an unsigned IPA like most
source-available iOS projects. Recommended open-source signing tools:

- **[Feather](https://github.com/claration/Feather)** (GPL-3.0) — you already
  have a `.p12` + `.mobileprovision` certificate: sign on-device.
- **[SideStore](https://github.com/SideStore/SideStore)** (AGPL-3.0) — only a
  free Apple ID: pair once with a computer, then auto-refresh on-device.
- **[KSign](https://github.com/Nyasami/Ksign)** (GPL-3.0) — Feather-based,
  ESign-style UI.

Step-by-step routes, limits and troubleshooting:
**[docs/signing-guide.md](docs/signing-guide.md)**.
Never send your certificate password to anyone — this project will never ask
for your certificate, password or tokens.

### Android: experimental build

The Android build is feature-aligned with iOS, but **only lightly verified on
an emulator (plus limited real-device feedback); potential issues may exist**.
Please run through [docs/testing-android.md](docs/testing-android.md) and
report your device model, Android version and the failing step via
[Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues).

## Build from source

- **iOS** (Linux, no Xcode): clang + `ld64.lld` + a theos-style iPhoneOS SDK.
  See [ios/README.md](ios/README.md). CI builds the unsigned IPA on Ubuntu.
- **Android** (no Android Studio / Gradle): JDK 17 + Android SDK 34,
  `aapt2 + javac + d8 + zipalign + apksigner`. See
  [android/README.md](android/README.md). CI builds the release-signed APK (key injected via GitHub Secrets, never in the repo).

## Repository layout

```
desktop/   Desktop app source (Electron, Mac DMG / Windows EXE / Linux AppImage+deb experimental dev edition)
ios/       iOS app source (Objective-C, WKWebView)
android/   Android app source (Java, WebView) — experimental
docs/      signing guide (EN/中文), Android community testing checklist
assets/    README hero, social preview and real runtime renders
```

## AI assistant skills (mobile + desktop)

- **Mobile**: let an AI on your phone quickly write and debug HTML,
  package it as `.stardock`, and get it into StarDock for acceptance
  via share sheet / open-with / in-app import. See
  [skills/stardock-mobile/SKILL.md](skills/stardock-mobile/SKILL.md)
  (Chinese by default, English summary included).
- **Desktop**: install allow-listing, import & run, phone-interface
  simulation, LAN multiplayer development and troubleshooting. See
  [skills/stardock-desktop/SKILL.md](skills/stardock-desktop/SKILL.md).

Download and drop them into your AI assistant's skills directory.

## Quick import & connection methods

Share sheet / open-with, in-app import, URL / clipboard / paste code,
QR and deep links (unshipped parts marked as such), home-screen
shortcuts straight to a profile, USB fallback, plus LAN mDNS auto-discovery, manual IP,
hotspot direct and failure decision trees:
[docs/quick-import.en.md](docs/quick-import.en.md).

## Contributing

Bug reports, Android test reports and pull requests are welcome — see
[CONTRIBUTING.md](CONTRIBUTING.md), in English or Chinese.
Please never commit certificates, passwords or tokens.

## .stardock package format

ZIP + `manifest.json` (name, icon, entry, permission declarations,
LAN marker); import shows icon and permission confirmation,
undeclared permissions are denied. Spec:
[docs/stardock-package.en.md](docs/stardock-package.en.md), sample
[examples/stardock-hello.stardock](examples/stardock-hello.stardock),
tool [tools/pack-stardock](tools/pack-stardock).
HTML and `.stardock` are essentially the same and HTML stays
unrestricted; sharing in-app packages as `.stardock` by default with
traceable provenance (author, source, sharer, time, content hash — shown
at import confirmation, with a warning on hash mismatch), and only
official curated listings require `.stardock`. For security reasons, public upload and submission/review channels are closed; curated content is published through official channels only.

## License & copyright

Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock. **Free for personal
use; commercial use requires written permission** under the
[PolyForm Noncommercial License 1.0.0](LICENSE) — contact
xiaoyuzhou21 to negotiate ([docs/commercial-licensing.md](docs/commercial-licensing.md)).
Earlier MIT-licensed copies keep their MIT rights. Name, icon and
origami-star artwork reserved ([COPYRIGHT.md](COPYRIGHT.md)).
Design ideas were informed by open-source projects such as
[WebSpace](https://github.com/theoden8/webspace_app) (MIT); no code was
copied from GPL/AGPL or unlicensed projects. See
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

This project is not affiliated with Apple or Google.

<div align="center">

<img src="assets/icon-1024.png" alt="StarDock icon: cream-yellow origami star + mint scarf + liquid glass on deep navy" width="96">

<sub>StarDock 星坞 · cream origami star + mint scarf · liquid glass · deep navy</sub>

</div>

**Dev-to-phone pipeline (experimental)**: desktop "Send to phone" packs your project, discovers your phone on the same Wi-Fi and pushes in one tap (or QR import); confirm on the phone to open instantly, with hot-sync on file changes. See [docs/dev-to-phone.en.md](docs/dev-to-phone.en.md).
