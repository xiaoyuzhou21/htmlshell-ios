<img src="../assets/hero.png" alt="星坞 StarDock" width="100%">

# 星坞 StarDock Android 社区测试说明 / Community testing

[简体中文](../README.md) · [English](../README.en.md) · [项目主页 / Project home](https://github.com/xiaoyuzhou21/htmlshell-ios)

<sub>本页为中英双语单文件 / This page is bilingual in a single file.</sub>

> ⚠️ **EXPERIMENTAL — this Android build has only been lightly verified
> on an emulator (plus limited real-device feedback); potential issues
> may exist.** Your real-device test reports are how this gets fixed. Please file issues at
> https://github.com/xiaoyuzhou21/htmlshell-ios with your **device model,
> Android version**, the step that failed, and a screenshot of
> Settings → Self-check log if possible.
>
> ⚠️ **实验版 — 本 Android 版仅经模拟器轻度验证（及少量真机反馈），
> 可能存在潜在问题。** 需要靠大家的真机测试反馈来修复。请在
> https://github.com/xiaoyuzhou21/htmlshell-ios 提 Issue，
> 写明**机型、Android 版本**、出问题的步骤，
> 尽量附「设置 → 自检日志」截图。

## Test checklist / 测试清单

Please tick off what you tried / 请逐项试并反馈结果：

- [ ] Install the APK (debug-signed) / 安装 APK（debug 签名）
- [ ] First launch shows the guide page + experimental banner /
      首次打开显示引导页和实验版横幅
- [ ] Language follows system (zh / en; others fall back to Chinese (default)) /
      语言跟随系统（中文/英文，其他回退中文（默认））
- [ ] Import a single `.html` via the file picker — file is selectable /
      文件选择器导入单个 `.html`，文件可选
- [ ] Import a `.zip` whole site (css/js/images relative paths work) /
      导入 `.zip` 整站，相对路径资源正常
- [ ] ZIP with Chinese filenames / 中文文件名的 ZIP
- [ ] ZIP with `index.html` in a subfolder / `index.html` 在子目录的 ZIP
- [ ] Paste-HTML import / 粘贴代码导入
- [ ] URL import (.zip and .html) / 链接导入（zip 和 html）
- [ ] Share/open an .html or .zip from another app into StarDock /
      从其他 App 分享/打开 html 或 zip 进来
- [ ] localStorage persists after killing and reopening the app /
      杀 App 重开后 localStorage 还在
- [ ] Create a second profile, import a different site, switch back and
      forth — sites and localStorage stay separate /
      新建第二配置导入不同站点，来回切换，站点与 localStorage 互不串
- [ ] Rename / delete a profile / 重命名、删除配置
- [ ] Floating dock: tap ★ to expand; every button works
      (back/forward/reload/import/profiles/settings) /
      悬窗：点 ★ 展开，每个按键都有用
- [ ] Dock auto-hides after ~3s, tap restores; drag to other edge /
      悬窗约 3 秒自动淡出，轻点恢复；可拖到另一边
- [ ] Dock modes: always-show / hidden (tap edge to reveal) /
      悬窗模式：常显 / 完全隐藏（点边缘唤出）
- [ ] Portrait ↔ landscape rotation keeps the page /
      横竖屏旋转页面不丢
- [ ] Video playback + fullscreen + seeking / 视频播放、全屏、拖动进度
- [ ] File upload input in a page / 网页里的文件上传
- [ ] Download link saves to Downloads folder / 下载链接落到下载目录
- [ ] JS alert/confirm/prompt dialogs / JS 弹窗
- [ ] Camera / microphone / geolocation permission prompts /
      相机/麦克风/定位权限弹窗
- [ ] Settings → Self-check log records actions / 自检日志有记录
- [ ] Clear cache / clear web data / 清缓存、清网页数据

## Reporting / 反馈格式

```
Device / 机型:
Android version / Android 版本:
StarDock Android version: 1.2 (experimental)
Step / 出问题步骤:
Expected / 预期:
Actual / 实际:
Self-check log screenshot / 自检日志截图:
```
