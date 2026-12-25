# Changelog

All notable changes to this project are documented here.
Format follows [Keep a Changelog](https://keepachangelog.com/).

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
