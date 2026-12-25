# 社区测试说明 / Community testing

> 📌 **历史快照（非当前状态）**：本文记录当时（2026-12-25 前后）的基线、调研与结论，其中版本 / 签名 / 加密口径均为当时状态，不代表当前；当前版本与口径以仓库根 `version.json`、README 与 `CHANGELOG.md` 为准。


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

- [ ] Install the APK (release-signed) / 安装 APK（正式签名）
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

- [ ] (1.2 玻璃·透色) 在彩色网页（粉/紫/蓝渐变）上展开悬浮坞：
      背景色透过玻璃且比原色更鲜活（API 31+ 模糊+饱和 185%），
      不是灰蒙蒙一片；API 28–30 为半透明深蓝玻璃降级、无模糊，
      请注明 Android 版本 / On a colourful page, dock glass shows
      saturated colour through it (API 31+ blur + 185% saturation);
      API 28-30 degrades to translucent navy glass — note your
      Android version
- [ ] (1.2 玻璃·镜面边) 坞边缘左上近白、右下泛薄荷/奶油、中段
      几乎无边，不是均匀一圈白框 / Dock rim: near-white top-left,
      mint/cream bottom-right, vanishing mid-curve
- [ ] (1.2 玻璃·光泽) 玻璃面有斜向光泽带，顶部亮、底部沉，
      读得出曲面厚度 / Diagonal sheen, bright top, settled bottom
- [ ] (1.2 玻璃·形变) 展开坞：容器拉伸过冲回弹、按键错峰浮现、
      高光扫过；收起干脆；无跳帧 / Expand overshoot + row stagger
      + highlight sweep; no jank
- [ ] (1.2 玻璃·按下) 按住任意键缩小变亮、松手弹回，点击不误触
      / Press compresses and brightens, release springs back
- [ ] (1.2 深浅色) 切浅色：雾蓝白底、乳白玻璃、文字全可读；
      切回深色无残留；启动图与底色一致 / Light/dark switch clean,
      splash matches background
- [ ] (1.2 极端背景) 纯白网页上开坞文字仍可读（自适应压暗）；
      纯黑网页上坞边缘可辨 / White page: dock labels readable;
      black page: dock edge visible
- [ ] (1.2 减少动态) 系统动画关闭（开发者选项动画缩放 0）时：
      无形变/呼吸，只有淡入淡出，功能正常 / Animations off:
      no deformation/breathing, everything still works
- [ ] (1.2 回归) 覆盖安装 1.1.3 数据保留；导入 HTML/ZIP 可选；
      新建/切换配置自动回来不闪退；返回/主页/最小化数据不丢；
      引导/配置/导入/设置/自检日志逐页打开无崩溃 / Overlay install
      keeps data; import, profiles, back/home all regress clean

- [ ] (1.2.1 镜面边宽度) 高密度屏（xxhdpi 以上）看坞/卡片/
      弹窗边缘：镜面边清晰可见（真 1dp），左上近白、右下薄荷/
      奶油、中段近无边，不是发丝线也不是均匀白框 / On a
      high-density screen the rim is a visible true-1dp mirror
      edge, not a hairline
- [ ] (1.2.1 浅色坞) 系统切浅色：坞与星钮变乳白玻璃、坞文字
      深蓝、星钮深金星；在纯白、纯黑、彩色网页上分别开坞，
      文字全可读（黑底上坞近乳白实底属预期取舍）；切回深色
      坞恢复深蓝+白字 / Light mode: milky dock + navy labels,
      readable over white/black/colourful pages; dark mode
      restores navy + white
- [ ] (1.2.1 弹窗) 打开导入/配置/设置/输入弹窗：边缘为渐变
      镜面描边（左上亮、右下泛奶油），不是单色白框；弹窗文字
      在任意网页上可读 / Dialogs show the gradient mirror rim,
      text readable over any page
- [ ] (1.2.1 回归) 1.2.1 覆盖安装 1.2 数据保留；导入、多开
      切换、返回/主页与 1.2 一致 / Overlay install over 1.2
      keeps data; behaviour matches 1.2

- [ ] (1.3 挂起预览) 打开站点滚动到中段→主页→挂起：主页出现预览卡
      （缩略图是刚才页面、标题/配置/时间正确）；点卡片恢复原页状态；
      挂起多个（不同页面/不同配置）列表齐全；逐个关闭只删该卡；
      直接退出后该配置预览全清；杀进程重开预览仍在 / Suspend a page:
      preview card shows thumbnail/title/profile/time; tap resumes;
      multiple entries list; close removes one; direct exit clears;
      previews survive process kill
- [ ] (1.3 性能) 冷启动直接落主页且打开流畅；首次点「打开站点」
      正常加载；坞展开/收起无明显掉帧，纯白/彩色网页上坞可读；
      API 28–30 或低端机坞为半透明玻璃无模糊但可用 / Cold start
      lands on home; first site open works; dock expand smooth and
      readable; API 28-30 dock degrades to translucent glass
- [ ] (1.3 导入) 导入大 ZIP 显示文件计数进度且可取消，取消后原站点
      完好；文件夹导入整站；剪贴板里放链接/HTML 代码可导入 /
      Large ZIP shows progress and cancels cleanly; folder import;
      clipboard link/HTML import
- [ ] (1.3 兼容) 页面里导出图片/文件（blob 下载）落到下载目录；
      本地文件 download 链接可保存；navigator.share/clipboard/
      print 可用；GBK 编码页面不乱码；文件上传 accept 过滤与
      capture 拍照上传；定位首次授权后即成功（不用重试） /
      Blob export saves to Downloads; local download link works;
      share/clipboard/print work; GBK page readable; accept/capture
      upload; geolocation succeeds on first grant
- [ ] (1.3 布局) 横屏展开坞全部按键可点（可滚动）；挖孔/手势条下
      主页与坞无遮挡；主页只有一个奶油主按钮；清缓存/清数据先弹
      确认；退出弹窗挂起标「推荐」、直接退出不红 / Landscape dock
      fully reachable; no cutout/gesture-bar overlap; one primary
      button; clear cache/data confirm first; exit sheet neutral
- [ ] (1.3 回归) 1.3 覆盖安装 1.2.2 数据保留、图标正常（含圆形
      遮罩与主题图标）；返回/主页/挂起/直接退出语义不变；多开
      切换自动回来；中文默认双语 / Overlay install keeps data and
      icon; back/home/suspend semantics unchanged; profiles switch;
      Chinese-default bilingual


- [ ] (1.3.1 挂起区收起) 有挂起页面时主页标题行显示数量徽标与
      「收起」胶囊；点标题行任意处收起，只剩标题行+数量、卡片不
      占位、箭头旋转、「开始使用」上移；再点展开弹性恢复卡片；
      收起后杀进程冷启动仍收起，展开后冷启动仍展开；无挂起时整区
      不显示；中英文案与读屏描述正确 / Suspended header shows count
      + Collapse capsule; tapping the row collapses to header+count
      only (cards take no space, chevron rotates); tapping again
      expands with elastic animation; state survives process kill /
      cold start; no suspended pages = no section; bilingual +
      screen-reader labels correct
- [ ] (1.3.1 回归) 1.3.1 覆盖安装 1.3 数据保留（配置/站点/挂起
      预览都在）；挂起/恢复/关闭、返回/主页语义不变 / Overlay
      install over 1.3 keeps data incl. suspended previews;
      suspend/resume/close and back/home semantics unchanged

## Reporting / 反馈格式

```
Device / 机型:
Android version / Android 版本:
星坞 StarDock (HTMLShell) version: 1.7 (experimental, emulator-lightly-verified)
Step / 出问题步骤:
Expected / 预期:
Actual / 实际:
Self-check log screenshot / 自检日志截图:
```

## 1.4 屏幕适配 / Screen fit checklist

- [ ] (1.4) 默认安全区：内容不压挖孔/刘海/手势条，状态栏+导航栏常显 /
  Safe Area default: content clear of cutout and gesture bar
- [ ] (1.4) 三模式切换即时预览；全屏+状态栏浅色页面状态栏可读（暗罩）/
  Three modes switch live; status bar readable over light pages
- [ ] (1.4) 首次沉浸提示出现一次，「不再提示」后不再出现 /
  First-immersive hint once, never again after opting out
- [ ] (1.4) 沉浸三路退出：边缘滑动 / 系统手势 / 坞内「退出沉浸」/
  Immersive exit via edge swipe, system gesture and dock button
- [ ] (1.4) 沉浸坞 3 秒淡至约 18% 不消失，点坞恢复；键盘弹起状态栏回来 /
  Dock fades to ~18% in immersive, tap restores; keyboard brings status bar back
- [ ] (1.4) 四边滑杆实时预览不重载；上/下 -32..+96、左/右 -24..+64；
  负值无高级开关调不出，开开关有警示色+遮挡文案，关开关负值回 0 /
  Sliders preview live; ranges and negative gating/warning as spec
- [ ] (1.4) 磁吸 0/±8/±16/+32、双击归零、步进器 ±1、恢复默认 5 秒撤销 /
  Magnetic snap, double-tap zero, steppers, reset with undo
- [ ] (1.4) 两配置调不同模式/微调互不串；新配置默认安全区不继承沉浸；
  旋转后横屏微调独立、转回竖屏值还在；删配置参数随删 /
  Per-profile and per-orientation isolation; new profile defaults
- [ ] (1.4) 横屏挖孔转侧边避让正确，坞拖边记忆（按方向）/
  Landscape side-cutout avoidance and dock edge memory
- [ ] (1.4) 页面读 `--shell-safe-*` / `env(safe-area-inset-*)` 与
  `stardock-safe-area` 事件数值正确（设置页读数可对照）/
  Page CSS safe-area vars match the settings readout
- [ ] (1.4) 折叠屏展开：坞/面板/主页控件不跨铰链；平板限宽居中；
  分屏拖拽不崩不重载不丢滚动 / Foldable hinge keep-out, tablet
  centred column, split-screen reflow without reload
- [ ] (1.4 回归) 1.4 覆盖安装 1.3.1 数据保留；导入可选、冷启动主页、
  挂起预览展开收起、退出选择、多开隔离、新建配置不闪退 /
  Overlay install keeps data; import/home/suspend/exit/multi-open regressions

## 1.5 局域网联机（试验性）/ LAN multiplayer checklist

> 需要两台真机（或一台 Android + 一台 iOS）在同一 Wi-Fi 下测；
> 模拟器多播受限，搜不到房间属预期，先测手动加入。

- [ ] (1.5) 主页/设置进入「局域网联机（试验性）」面板：试验性标注
      醒目，中英双语随系统 / Panel opens from home and Settings,
      experimental labelling prominent, bilingual
- [ ] (1.5) A 创建房间显示 4 位配对码+手动地址；B 搜索附近房间能
      看到该房间，输码加入，双方成员名单一致 / Host shows code +
      address; peer finds room via discovery and joins, rosters match
- [ ] (1.5) 配对码输错被拒并有明确提示；连错多次后被限速 /
      Wrong code rejected with a clear message; repeated failures throttled
- [ ] (1.5) 搜不到时手动输入房主 IP:端口+配对码可加入 /
      Manual IP:port + code join works when discovery finds nothing
- [ ] (1.5) 双方打开同一导入页面，`StarDockLAN.broadcast/send`
      互发消息，`onMessage` 与 `stardock-lan` 事件都收到，`from`
      正确；`peers()/state()` 与面板一致 / Page API round-trip both
      ways with correct from/peers/state
- [ ] (1.5) 第三台加入/离开，成员名单与 peers 事件实时更新；
      房主解散后同伴收到断开提示 / Third device join/leave updates
      roster live; host closing notifies peers
- [ ] (1.5) 断开后可重新建房/加入；关面板不掉线；切 Wi-Fi/锁屏
      一段时间后状态正确（不假死）/ Rejoin after disconnect; closing
      panel keeps connection; Wi-Fi switch / lock behaviour sane
- [ ] (1.5) Android 与 iOS 互通：互建房、互加入、互发消息 /
      Android <-> iOS host/join/message interop
- [ ] (1.5 回归) 1.5 覆盖安装 1.4 数据保留；导入/多开/挂起/屏幕
      适配/悬浮坞无回归 / Overlay install keeps data; no regressions

## 1.5.1 GitHub 链接与更新自检 / GitHub links & update self-check checklist

- [ ] (1.5.1) 设置 → 关于：实验版标注仍在；「链接与更新」区六行
  （检查更新 / GitHub 仓库 / 最新 Release / 反馈 Issue / 复制安装源
  地址 / 安装页）中英随系统、中文默认 / About keeps the experimental
  labelling; the six Links & updates rows follow the system language
  (Chinese by default)
- [ ] (1.5.1) 仓库 / Release / Issue / 安装页四行用系统浏览器打开
  正确地址；无浏览器设备有提示不崩 / The four link rows open the
  right URLs in the system browser; no-browser devices get a toast
- [ ] (1.5.1) 「复制安装源地址」后 Toast 已复制，粘贴出来是
  apps.json 源地址 / Copy row toasts and pastes the apps.json URL
- [ ] (1.5.1) 手动检查更新：已是最新有提示；断网有失败提示；有新版
  弹窗显示新版本号，去下载打开 Release 页 / Manual check reports
  up-to-date, failure offline, and prompts with the new version
- [ ] (1.5.1) 启动静默检查：无新版 / 断网时不弹窗、不打扰；有新版
  才弹窗；「稍后」下次启动再提醒，「关闭该版本提醒」后该版不再
  弹窗（手动检查仍如实报告）/ Silent startup check only prompts
  for a genuinely newer, non-ignored version
- [ ] (1.5.1) 仓库 tag 为 v3.x 时不误报更新（只认资产名 / 发布说明
  里的 Android 版号）/ A v3.x repo tag never triggers a phantom
  update prompt
- [ ] (1.5.1 回归) 1.5.1 覆盖安装 1.5 数据保留；导入/多开/挂起/
  屏幕适配/局域网联机/悬浮坞无回归 / Overlay install keeps data;
  no regressions

## 1.6 .stardock 应用包 / .stardock package checklist

- [ ] (1.6) 文件选择器导入 .stardock（ZIP + 根目录 manifest.json）：
  先弹确认窗，图标/名称/版本/作者/描述/权限清单/联机标记齐全，
  中英随系统、中文默认；点取消不导入、原站点完好；确认后按
  manifest entry 打开 / Import a .stardock: confirmation dialog
  shows icon/name/version/author/description/permissions/LAN
  badge; cancel imports nothing; confirm opens the declared entry
- [ ] (1.6) 无 manifest 的普通 ZIP 照常导入（不弹确认窗）；带
  manifest.json 的 .zip 同样弹确认窗；.stardock 缺 manifest /
  manifest 无效 / formatVersion 过新 / minAppVersion 高于当前版 /
  entry 不存在均拒绝并有明确提示 / Plain ZIP imports as before;
  ZIP with manifest prompts; missing/invalid manifest, future
  formatVersion, newer minAppVersion and missing entry are refused
- [ ] (1.6) 权限默认拒绝：包未声明 network 时页面远程资源/跳转被
  拦；未声明 location/camera/microphone 时定位与 getUserMedia
  被拒且有提示；未声明 clipboard 时读写剪贴板被拒；未声明
  downloads 时下载被拒；未声明 lan 时联机面板与 StarDockLAN
  发送被拒；未声明 storage 时 localStorage/cookie 不可用。
  已声明的权限行为与普通站点一致 / Default-deny gates for
  network/location/camera/microphone/clipboard/downloads/lan/
  storage; declared permissions behave as before. Known limits:
  WebSocket and notifications have no interception point in the
  shell; IndexedDB is not separately gated
- [ ] (1.6) 配置列表显示包图标与「◎ 联机」标记、包名/版本副标题；
  杀进程重开后权限与图标仍在；导入普通 ZIP 覆盖包后权限限制解除
  / Profile list shows package icon + LAN badge; survives restart;
  importing a plain ZIP over a package clears the restrictions
- [ ] (1.6) 设置 → 关于：版权行「Copyright © 2026 xiaoyuzhou21 /
  星坞 StarDock」与 PolyForm Noncommercial 说明（个人自用免费，
  商业使用需联系作者授权）常显不可隐藏，中英随系统 / About shows
  the copyright line and PolyForm Noncommercial note, always
  visible, bilingual
- [ ] (1.6 回归) 1.6 覆盖安装 1.5.1 数据保留；导入/多开/挂起/
  屏幕适配/局域网联机/悬浮坞无回归 / Overlay install keeps data;
  no regressions

## 1.6.1 快捷导入与多种连接方式 / Quick import & connection methods checklist

- [ ] (1.6.1) 从文件管理器/聊天 App 分享或打开 .stardock / .html /
  .zip：星坞出现在分享/打开列表，先弹确认（明示覆盖哪个配置），
  取消不导入；.stardock 再弹权限清单；标成 octet-stream 或无扩展名
  的包也能识别 / Share/open .stardock/.html/.zip from Files or a chat
  app: StarDock is listed, asks first (naming the profile), cancel
  imports nothing, .stardock shows permissions again, octet-stream /
  extension-less packages are sniffed
- [ ] (1.6.1) 分享文本：http(s) 链接弹确认后下载导入；HTML 代码弹
  确认后导入；stardock:// 配对链接弹确认后加入；普通文本进粘贴框
  待检查，不静默导入 / Shared text: link and HTML ask then import,
  pairing link asks then joins, plain text parks in the paste box
- [ ] (1.6.1) 深链：浏览器/相机打开 stardock://import?url=…、
  join?host=&port=&code=、lan?method=scan、paste/file/scan 均先确认
  或打开对应面板；坏链接有提示不崩 / Deep links ask first or open
  the matching panel; malformed links toast, never crash
- [ ] (1.6.1) 长按桌面图标：导入文件 / 粘贴导入 / 扫码连接三个
  快捷方式中英随系统、中文默认，点击直达对应流程 / Long-press
  shortcuts (import file / paste import / scan to connect), bilingual
  with Chinese default, land in the right flow
- [ ] (1.6.1) 局域网面板五种方式一处选择（自动发现/扫码·配对链接/
  手动 IP/热点直连/USB·文件兜底），选中只显示该方式详情；重开面板
  记住上次选择并标「上次使用」/ Five methods in one panel, only the
  selected detail shows, last choice remembered with a badge
- [ ] (1.6.1) 失败推荐：搜不到/发现失败、配对码错误、连接失败时
  面板横幅与 Toast 推荐下一种方式，一键切换 / Failures recommend
  the next method (banner + toast) with one-tap switching
- [ ] (1.6.1) 扫码：有 ZXing 兼容扫码 App 时「打开扫码」能扫配对
  二维码并弹加入确认；没有时有明确标注提示，可改粘贴配对链接/
  手动 IP；系统相机扫 stardock:// 二维码直达确认。房主可复制配对
  链接 / Scanning via an installed ZXing-compatible app, labelled
  fallback otherwise, system-camera QR deep link, host copies the
  pairing link
- [ ] (1.6.1) 热点直连：引导文案清楚，跳系统热点/Wi-Fi 设置成功
  （或有失败提示），连上后手动加入可用；USB 兜底能选文件导入 /
  Hotspot guide + settings jumps, manual join after connecting,
  USB/file fallback imports
- [ ] (1.6.1 回归) 1.6.1 覆盖安装 1.6 数据保留；导入/多开/挂起/
  屏幕适配/局域网联机/悬浮坞无回归；实验版「仅经模拟器轻度验证」
  标注仍在 / Overlay install keeps data; no regressions; the
  emulator-lightly-verified labelling remains
## 1.6 接收电脑推送（试验性）/ DevPush receiver checklist

> 需要一台真机 + 一台电脑在同一 Wi-Fi 下测；模拟器多播受限，
> 电脑搜不到手机属预期，先测面板 IP:端口手动推送与扫码导入。
> Android 版仅经模拟器轻度验证，邀请社区真机测试反馈。

- [ ] (1.6) 主页/设置进入「接收电脑推送（试验性）」面板：试验性
      标注与明文传输警告醒目，状态显示本机 IP:端口与广播状态，
      中英双语随系统 / Panel shows experimental + plaintext
      warnings, local IP:port and broadcast status, bilingual
- [ ] (1.6) 电脑端能发现手机并推送 `.stardock`：手机先弹确认
      （项目名/来源/大小/声明权限），点拒绝电脑收到 reject 且
      手机无任何导入；点「接收并打开」导入后立即打开，
      manifest entry 生效 / Push prompts first; reject imports
      nothing; accept imports, opens, honours manifest entry
- [ ] (1.6) 同一项目再次推送覆盖更新，原 localStorage/数据保留；
      不同项目落到不同配置互不串 / Same projectId overwrites
      keeping data; different projects stay isolated
- [ ] (1.6) 确认时勾选自动同步后，电脑热同步（hot）不再弹确认，
      静默接收并刷新当前页；设置关自动同步/清除授权后恢复确认；
      关接收服务后电脑搜不到也连不上 / Hot-sync grant, toggles
      and grant clearing behave as labelled
- [ ] (1.6) 系统相机扫电脑二维码（stardock://import）：弹确认
      显示来源 IP，确认后下载导入打开；过期/已用链接有明确
      失败提示可重扫；声明权限的包导入前再确认一次权限清单 /
      QR import confirms source, downloads once, re-confirms
      declared permissions, expired links fail clearly
- [ ] (1.6) 传输中断/校验失败：断 Wi-Fi 或发坏包时手机明确报错
      （sha256 不一致/接收中断）且不导入，重新推送可成功；
      超过 200MB 的包被拒绝 / Corrupt/interrupted transfers
      error clearly, import nothing, retry works; >200MB refused
- [ ] (1.6) 电脑搜不到时：按面板引导排查（同 Wi-Fi、AP 隔离、
      权限/省电），或在电脑端手动输入面板 IP:端口可推送；
      App 切后台再回前台后电脑能重新发现 / Manual IP:port
      fallback works; rediscovery after background/foreground
- [ ] (1.6 回归) 1.6 覆盖安装 1.5.1 数据保留；导入/多开/挂起/
      屏幕适配/局域网联机/悬浮坞无回归 / Overlay install keeps
      data; no regressions

## 1.8.2 官方精选加密包与性能 / Encrypted official packages & performance

- [ ] (1.8.2 加密·.enc) 导入 .enc 格式官方包：先弹权限确认（含
  「官方精选加密包」行），确认后弹密钥窗；粘贴 SDKEY1- 密钥码或
  选择 .key 文件均可导入并打开；输错密钥明确报错且可重试（不用
  重新选包），原站点完好 / .enc package: permission confirm with
  encrypted row, then key prompt; SDKEY1 code and .key file both
  import; wrong key errors and retries without re-picking
- [ ] (1.8.2 加密·分块) 用 tools/pack-stardock --encrypt 打的包
  （formatVersion 2）导入：.key 文件可解、内容完整、水印保留；
  --plain 图标在确认窗可见 / Chunked tools package imports with
  its .key, contents intact, plain icon previewed
- [ ] (1.8.2 密钥绑定) 同机再次导入同一加密包免输密钥；把包复制
  到另一台设备导入会提示本机无授权并要求提供密钥；清数据/卸载
  后密钥失效需重输 / Same device re-import needs no key; another
  device is told the licence is not there; clear-data/uninstall
  invalidates the stored key
- [ ] (1.8.2 设备绑定) --bind-device 按本机指纹（密钥窗内显示）
  签发的包本机可解；绑定其他设备的包明确提示「发给另一台设备」
  / Device-bound package opens only on its device, with a clear
  mismatch message elsewhere
- [ ] (1.8.2 普通包) 普通 ZIP/.stardock/HTML 导入与以前完全一致，
  不弹密钥窗、不设限 / Plain packages import exactly as before,
  no key prompt, no restrictions
- [ ] (1.8.2 性能) 冷启动落主页流畅；坞展开玻璃观感不降级且无
  明显掉帧；导入多文件 ZIP 进度正常；配置列表/挂起预览滚动
  流畅 / Cold start, dock glass, many-file import and list
  scrolling stay smooth
- [ ] (1.8.2 回归) 1.8.2 覆盖安装 1.8.1 数据保留；导入/多开/
  挂起/屏幕适配/局域网联机/悬浮坞无回归 / Overlay install keeps
  data; no regressions
