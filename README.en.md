# HTMLShell — run local HTML on iPhone & Android

[简体中文](README.md) · [English](README.en.md)

An open-source **empty-shell app** for running your own local HTML on your
phone. It starts empty — you import HTML **inside the app**, no computer and
no repackaging needed. Import a single `.html` file or a whole-site `.zip`
(css/js/images included), and it is parsed and loaded in full.

> ⚠️ **Android build is EXPERIMENTAL — only lightly verified on an
> emulator (plus limited real-device feedback); potential issues may
> exist. Community real-device testing is warmly invited.**
> Please try the checklist in [docs/testing-android.md](docs/testing-android.md)
> and report results via [Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)
> (device model / Android version / what happened).

## Features

- **In-app import** — `.html` / `.htm` / `.zip` whole site / folder (iOS) /
  URL / clipboard / paste code. Automatic `index.html` discovery, Chinese
  (GBK) filenames, path-traversal protection, staging + rollback on failure.
- **Full parsing** — relative paths, `localStorage`, cookies, fetch, media
  playback, JS dialogs, file upload/download, camera/mic/location prompts.
- **Multi-open profiles, separate storage** — create / switch / rename /
  delete profiles inside one app; each profile keeps its own files and web
  data, fully isolated.
- **Liquid-glass floating dock** — native buttons (back / forward / reload /
  import / profiles / settings), auto-hide / always-show / fully-hidden
  modes, drag to either edge, position remembered. Never blocks content.
- **Bilingual UI** — Simplified Chinese + English, follows system language;
  other languages fall back to English.

## Download

Get the latest build from
[Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases):

| Platform | File | Install |
| --- | --- | --- |
| iOS 15+ | `HTMLShell-3.1-unsigned.ipa` | Unsigned — sign it yourself, see the [signing guide](docs/signing-guide.md) |
| Android 9+ (API 28+) | `HTMLShell-android-1.0-debug.apk` | Debug-signed, installs directly. **Experimental, community testing invited** |

### iOS: signing the unsigned IPA

iOS only installs signed apps, and signing is tied to *your own* certificate
or Apple ID, so this project ships an unsigned IPA like most open-source iOS
projects. Recommended open-source signing tools:

- **[Feather](https://github.com/claration/Feather)** (GPL-3.0) — you already
  have a `.p12` + `.mobileprovision` certificate: sign on-device.
- **[SideStore](https://github.com/SideStore/SideStore)** (AGPL-3.0) — only a
  free Apple ID: pair once with a computer, then auto-refresh on-device.
- **[KSign](https://github.com/Nyasami/Ksign)** (GPL-3.0) — Feather-based,
  ESign-style UI.

Step-by-step routes, limits and troubleshooting:
**[docs/signing-guide.md](docs/signing-guide.md)**.
Never send your certificate password to anyone.

## Build from source

- **iOS** (Linux, no Xcode): clang + `ld64.lld` + a theos-style iPhoneOS SDK.
  See [ios/README.md](ios/README.md). CI builds the unsigned IPA on Ubuntu.
- **Android** (no Android Studio/Gradle): JDK 17 + Android SDK 34,
  `aapt2 + javac + d8 + zipalign + apksigner`. See
  [android/README.md](android/README.md). CI builds the debug APK.

## Repository layout

```
ios/       iOS app source (Objective-C, WKWebView)
android/   Android app source (Java, WebView) — experimental
docs/      signing guide (EN/中文), Android community testing checklist
```

## Contributing

Bug reports, Android test reports and pull requests are welcome — see
[CONTRIBUTING.md](CONTRIBUTING.md). Please never commit certificates,
passwords or tokens.

## License

[MIT](LICENSE). Design ideas were informed by open-source projects such as
[WebSpace](https://github.com/theoden8/webspace_app) (MIT); no code was
copied from GPL/AGPL or unlicensed projects. See
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).

This project is not affiliated with Apple or Google.
