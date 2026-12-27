# 发版检查清单（版本号全站一致）

发版时逐项核查，任何一处滞后都不算发完。中文默认，英文同步。

## 自动（Actions 覆盖）
- [ ] `apps.json` AltStore 源：Release 发布后 `update-source.yml` 自动更新版本/大小/下载链接，并同步 README 中英、子目录 README（ios/android/desktop）、docs/faq/quickstart/roadmap/dev-to-phone 当前版本行与安装页版本（`tools/sync-versions.py`）；同步后跑 `python3 tools/check-doc-consistency.py` 必须通过
- [ ] Latest release 徽章：shields 动态徽章自动跟随最新 Release
- [ ] GitHub Pages 安装页：`docs/` 变更自动部署

## 人工核查
- [ ] 三端版本号递增：iOS `ios/Info.plist`（CFBundleShortVersionString + CFBundleVersion）与 `ios/build.sh`、Android `android/build.sh`（version-code/name）、桌面 `desktop/package.json`
- [ ] iOS 版本检查器同步：`ios/tools/check_*.py`、`ios/tests/test_language_policy.py` 中的版本断言
- [ ] README.md / README.en.md / ios|android|desktop README / docs 当前文案：当前版本行、下载表、功能口径（正式签名/LAN v2 加密/精选库/分享导入默认新建/主屏幕快捷方式/源码开放非商业许可）与新版一致，`tools/check-doc-consistency.py` 通过
- [ ] 仓库 About 描述含最新版本号与安装页链接（`gh repo edit --description ... --homepage https://xiaoyuzhou21.github.io/htmlshell-ios/`）
- [ ] 安装页 `docs/index.html` 版本文案（中英 data-zh/data-en 同步）
- [ ] Release 标题含三端版本号，资产文件名含版本号，说明中文在前、含试验性/模拟器轻度验证/自签/非商业许可标注
- [ ] CHANGELOG.md 新增本版条目（置顶，版本号与 Release 一致）
- [ ] CI 全绿：iOS / Android / 桌面三构建 success 后再宣称完成；桌面产物补传 Release
- [ ] 发版 push 后跑 `python3 tools/mirror-fetch.py purge` 刷新 jsDelivr 缓存，并用 `check` 复测各镜像 version.json/apps.json/catalog.json 已是新版（镜像可滞后数小时；客户端取多源最高版本兜底，但源头要刷新）
- [ ] apps.json 抽查：`version`/`downloadURL`/`size` 与 Release IPA 实测一致
- [ ] 提交者为 xiaoyuzhou21，推送前 fetch 合并其他团队提交，不覆盖

## English summary
Release checklist: keep every version surface in sync — README (zh/en), repo About, install page, apps.json source, Release title/assets, CHANGELOG, and per-platform version files. apps.json + README/install-page version lines auto-sync via `update-source.yml` + `tools/sync-versions.py`; the rest is verified manually before announcing.
