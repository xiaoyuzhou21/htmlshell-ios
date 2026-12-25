# 社区测试说明 / Community testing

> ⚠️ **实验版 — Android 版仅经模拟器轻度验证，可能存在潜在问题，邀请社区真机测试反馈。**
> 请在 https://github.com/xiaoyuzhou21/htmlshell-ios 提 Issue，
> 写明**机型、Android 版本**、出问题的步骤，
> 尽量附「设置 → 自检日志」截图。
>
> ⚠️ **EXPERIMENTAL — The Android version has only been lightly verified on an emulator and may contain potential issues. Community testing on real devices is welcome.**
> Please file issues at
> https://github.com/xiaoyuzhou21/htmlshell-ios with your **device model,
> Android version**, the step that failed, and a screenshot of
> Settings → Self-check log if possible.

## Test checklist / 测试清单

Please tick off what you tried / 请逐项试并反馈结果：

- [ ] Install the APK (debug-signed) / 安装 APK（debug 签名）
- [ ] 首次打开显示引导页和实验版横幅，横幅文案为「仅经模拟器轻度
      验证、可能存在潜在问题、邀请社区真机测试反馈」；设置 → 关于页
      同口径（中文系统中文、英文系统英文）/
      First launch shows the guide page + experimental banner saying
      it has only been lightly verified on an emulator, may contain
      potential issues, and welcomes community testing on real
      devices; Settings → About uses the same wording
- [ ] Language: Chinese system -> Chinese, English system -> English,
      any other system language -> Chinese (default) /
      语言：系统中文→中文，系统英文→英文，其他语言→回退中文（默认）
- [ ] Import a single `.html` via the file picker — file is selectable /
      文件选择器导入单个 `.html`，文件可选
- [ ] Import a `.zip` whole site (css/js/images relative paths work) /
      导入 `.zip` 整站，相对路径资源正常
- [ ] ZIP with Chinese filenames / 中文文件名的 ZIP
- [ ] ZIP with `index.html` in a subfolder / `index.html` 在子目录的 ZIP
- [ ] Paste-HTML import / 粘贴代码导入
- [ ] URL import (.zip and .html) / 链接导入（zip 和 html）
- [ ] Share/open an .html or .zip from another app into HTMLShell /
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
- [ ] (1.1) System back: page history back → home page → minimize to
      launcher; reopening resumes same profile + page, data intact /
      系统返回：网页后退 → 主页 → 最小化到桌面；重开恢复配置与页面，数据完好
- [ ] (1.1) Dock Back always tappable (even with no history) and dock
      Home returns to guide; "Open current site" resumes /
      悬窗返回常亮可点（无历史也能点）、主页回引导页、「打开当前站点」恢复
- [ ] (1.1) Write localStorage/cookie in a site, minimize + swipe-kill
      from recents, reopen — value still there /
      站点写 localStorage/cookie 后最小化并从最近任务划掉，重开数据还在
- [ ] (1.1) Install 1.1 over 1.0 — profiles/sites/data kept /
      1.1 覆盖安装 1.0，配置/站点/数据保留
- [ ] (1.1) Android 13/14 predictive back gesture behaves like back key /
      Android 13/14 预测性返回手势与返回键一致

- [ ] (1.1.1 P0) Create a new profile — app briefly shows "Switching
      profile…" and returns by itself into the new empty profile
      (must NOT vanish / need manual reopen) /
      新建配置——短暂显示「正在切换配置…」后自动回到新配置
      （不能消失、不能靠手动重开）
- [ ] (1.1.1 P0) Create several profiles in a row (3+), each time the
      app returns by itself; profile list shows all of them /
      连续新建多个配置（3 个以上），每次都自动回来，列表齐全
- [ ] (1.1.1 P0) Switch back and forth between profiles with different
      sites/localStorage — each returns by itself, data stays separate /
      在不同站点/localStorage 的配置间来回切换，每次自动回来、数据不串
- [ ] (1.1.1 P0) Delete the current profile, then create a new one —
      both complete and the app returns by itself /
      删除当前配置后再新建，两步都完成且自动回来
- [ ] (1.1.1 P0) Rename a profile (including empty name and a long
      name) — no crash, name shown correctly /
      重命名配置（含空名、长名）不闪退、显示正确
- [ ] (1.1.1 P0) Rapidly double-tap create/switch — only one restart,
      no crash, no lost profiles /
      快速连点新建/切换——只重启一次，不闪退、不丢配置
- [ ] (1.1.1) Install 1.1.1 over 1.1 — profiles/sites/data kept, and
      creating a profile works right after upgrade /
      1.1.1 覆盖安装 1.1，配置/站点/数据保留，升级后立刻新建配置正常
- [ ] (1.1.1) If anything crashes, reopen: a toast points to Settings →
      Self-check log, and the log shows a CRASH line (time/op/class) /
      若仍有崩溃，重开应有提示指向自检日志，日志里有 CRASH 记录行

- [ ] (1.1.2) 1.1.2 覆盖安装 1.1.1——配置/站点/数据保留，引导页
      横幅与关于页显示新标注口径 / Install 1.1.2 over 1.1.1 —
      profiles/sites/data kept, guide banner and About page show
      the new labelling
- [ ] (1.1.2) 真机全流程回归：导入、新建/切换配置自动回来、返回
      语义、退出重开数据保留（本版仅标注更新，功能应与 1.1.1 一致）/
      Real-device regression: import, profile create/switch returns
      by itself, back semantics, data kept after exit/reopen
      (labelling-only release; behaviour should match 1.1.1)

- [ ] (1.1.3) 1.1.3 覆盖安装 1.1.2——配置/站点/数据保留，桌面图标
      换成新图标（奶油黄折纸星+薄荷围巾、深蓝底）/
      Install 1.1.3 over 1.1.2 — profiles/sites/data kept, home-screen
      icon becomes the new artwork (cream-yellow origami star, mint
      scarf, deep navy background)
- [ ] (1.1.3) 桌面图标观感与遮罩：圆形/方形/圆角方形等启动器遮罩下
      星体与围巾完整不被裁、不过大不过小；应用抽屉、最近任务、
      设置→应用信息里图标一致；Android 13+ 主题图标（monochrome）
      开启后剪影可辨 / Home-screen icon look and masks: star and
      scarf fully visible and well-sized under circle/squircle/rounded
      launcher masks; icon consistent in app drawer, recents and
      Settings → App info; Android 13+ themed (monochrome) icon
      silhouette recognisable when enabled
- [ ] (1.1.3) 定名显示：中文系统桌面/抽屉显示「星坞」、英文系统
      显示「StarDock」、其他语言回退「星坞」；引导页与关于页副标题
      为「HTML 运行空壳 / HTML runner shell」/ Name display: 星坞 on
      Chinese systems, StarDock on English systems, 星坞 fallback for
      other languages; guide/About subtitle reads "HTML 运行空壳 /
      HTML runner shell"
- [ ] (1.1.3) 真机全流程回归：导入、新建/切换配置自动回来、返回
      语义、退出重开数据保留（本版仅图标更新与定名，功能应与 1.1.2 一致）/
      Real-device regression: import, profile create/switch returns
      by itself, back semantics, data kept after exit/reopen
      (icon-and-name-only release; behaviour should match 1.1.2)

## Reporting / 反馈格式

```
Device / 机型:
Android version / Android 版本:
星坞 StarDock (HTMLShell) version: 1.1.3 (experimental, emulator-lightly-verified)
Step / 出问题步骤:
Expected / 预期:
Actual / 实际:
Self-check log screenshot / 自检日志截图:
```
