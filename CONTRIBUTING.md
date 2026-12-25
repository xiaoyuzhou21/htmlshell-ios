# Contributing / 参与贡献

Thanks for helping! Bug reports, Android test reports, docs fixes and pull
requests are all welcome, in English or Chinese.
感谢参与！Bug 报告、Android 测试反馈、文档修正和 PR 都欢迎，中英文均可。

## Reporting bugs / 报告问题

Use the issue templates. Include: platform (iOS/Android), OS version, device
model, app version, steps to reproduce, and a screenshot of
Settings → Self-check log if possible.
请用 Issue 模板，写明平台、系统版本、机型、App 版本、复现步骤，
尽量附「设置 → 自检日志」截图。

## Android testing / Android 测试

The Android build is experimental and not yet verified on a real device.
Please run through `docs/testing-android.md` and file an
"Android test report" issue with your results.
Android 版为实验版、未经真机验证。请按 `docs/testing-android.md` 逐项测试，
用「Android 测试反馈」模板提交结果。

## Pull requests

- Keep changes focused; describe what and why.
- iOS: run `ios/tests/run_tests.sh` before submitting.
- Android: make sure `./build.sh` in `android/` still builds.
- UI strings must be added in both Simplified Chinese and English.
- **Never commit** certificates (`.p12`, `.mobileprovision`), passwords,
  tokens, keystores, SDKs, or built binaries (`.ipa` / `.apk` go to Releases).

## Code of conduct

Be kind. See [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
