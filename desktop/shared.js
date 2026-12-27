// Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
// PolyForm Noncommercial License 1.0.0 — personal use free, commercial use requires the author's written permission.
'use strict';
/*
 * shared.js — 纯函数层（无 Electron / 无 DOM 依赖）
 * 同时被渲染层（<script> 全局 StarDockShared）与 Node 自测（require）使用。
 * 内容：i18n 字典、机型预设、安全区计算、ZIP 条目路径校验、杂项格式化。
 */
(function (global) {
  /* ---------------- i18n：中文默认，英文跟随 ---------------- */
  var STRINGS = {
    zh: {
      appName: '星坞', appNameEn: 'STARDOCK',
      myDock: '我的星坞', profiles: '多开配置', myApps: '我的应用', moreImport: '其他导入方式', manage: '管理', connect: '连接', browsePicks: '逛逛精选', pasteInstead: '粘贴代码导入', importHtml: '导入 HTML', importZip: '导入 ZIP 整站',
      importFolder: '导入文件夹', importBackup: '恢复完整备份', pasteCode: '粘贴代码', dropHint: '把 HTML / ZIP 文件拖到窗口里也能导入',
      emptyTitle: '星坞还空着', emptyBody: '导入一个 HTML 文件或 ZIP 整站，它就会停靠在这里，随时打开。',
      emptyShort: '导入后会停靠在这里。', openRecent: '打开最近的配置',
      stageIdleTitle: '选一个配置打开',
      stageIdleBody: '配置已经停靠在左侧，点「打开」或下面的按钮就能继续；挂起的页面会收进下方挂起预览，随时恢复。',
      open: '打开', suspend: '挂起', resume: '恢复', close: '关闭', rename: '重命名', delete: '删除',
      clearData: '清除存储', openFolder: '打开目录', updateSite: '更新站点文件', snapshot: '打快照', rollback: '回滚版本', exportProfile: '完整备份', snapshotDone: '已打版本快照（保留最近 5 个）', rollbackPick: '输入要回滚的快照序号：', rollbackNone: '还没有版本快照，先点「打快照」或更新一次站点', rollbackDone: '已回滚（回滚前的版本也已自动存为快照）', exportDone: '已导出到',
      running: '运行中', suspended: '已挂起', docked: '已停靠',
      suspendedDock: '挂起预览', expand: '展开', collapse: '收起',
      device: '机型', rotate: '横竖屏', compare: '多尺寸对比', addPane: '加一屏', removePane: '移除此屏',
      screenshot: '截图 PNG', console: '控制台', devtools: '开发者工具', reload: '刷新',
      back: '后退', forward: '前进', safeArea: '安全区', cutout: '挖孔/灵动岛', statusBar: '状态栏',
      fit: '适应窗口', actualSize: '实际尺寸',
      settings: '设置', language: '语言', langAuto: '跟随系统', langZh: '中文', langEn: 'English',
      theme: '外观', themeDark: '深色', themeLight: '浅色', themeAuto: '跟随系统',
      autoReload: '文件变化自动刷新', autoReloadHint: '监听导入目录，文件保存后自动刷新页面',
      deviceName: '本机名称（局域网显示）', defaultDevice: '默认机型',
      lan: '局域网联机', lanExperimental: '试验性 · 新版设备间加密传输；明文成员会在成员列表标注，请勿发送敏感信息',
      lanEncQr: '加密 · 已验证（扫码）', lanEncQrPending: '加密 · 验证中', lanEncCode: '加密 · 未验证（配对码）',
      lanEncNone: '加密 · 未验证', lanEncPlain: '明文（旧版设备）', lanEncOnly: '仅加密（拒绝明文旧版加入）',
      lanQrHint: '用手机星坞扫码加入（已验证加密）；或手动输入配对码（加密未验证）',
      lanEncRequired: '房主仅允许加密加入，请升级星坞后重试', lanEncFailed: '扫码验证失败，请重新扫码',
      lanConnectHint: '连接方式：①自动发现 ②手机扫码/配对链接 ③手动 IP+配对码 ④热点直连（先开热点再发现）⑤USB 传文件兜底。一种失败就换下一种；快捷导入：拖放、双击 .stardock、Ctrl/Cmd+Shift+I 导入剪贴板。',
      lanHost: '建房', lanRoomName: '房间名', lanCode: '配对码', lanCodeHint: '让加入者在自己的设备上输入这 4 位数字',
      lanDiscover: '发现房间', lanRescan: '重新搜索', lanNoRooms: '暂未发现房间。确认同一 Wi-Fi，避开访客网络 / AP 隔离。',
      lanManual: '手动加入', lanManualHint: 'IP:端口（发现失败时的兜底）', lanJoin: '加入',
      lanLeave: '离开房间', lanCloseRoom: '关闭房间', lanMembers: '成员', lanHostTag: '主机', lanSelfTag: '我',
      lanUnavailable: '局域网模块（lan.js）尚未就绪，联机功能暂不可用。页面里的 window.StarDockLAN 已注入，状态为未连接。',
      lanNotConnected: '未连接', lanConnectedHost: '已建房，等待加入', lanConnectedPeer: '已加入房间',
      lanEnterCode: '输入主机屏幕上的 4 位配对码', lanBadCode: '配对码不对，再看一眼主机屏幕',
      lanReconnecting: '连接中断，正在自动重连…', lanGenericError: '局域网连接出错，请重试', lanAwayTag: '暂时离开', lanNeedsUpgrade: '需升级',
      lanNotLan: '只能加入同一局域网的房间，请检查 Wi-Fi', lanRateLimited: '尝试太多次，稍等半分钟再试',
      lanRoomFull: '房间已满（16 人）', lanBadVersion: '对方版本不兼容，请升级星坞', lanHostLeft: '房主已关闭房间',
      consoleEmpty: '页面 console 输出会显示在这里', consoleClear: '清空',
      confirmDelete: '删除这个配置？它的站点文件和独立存储都会被删掉。',
      confirmClear: '清除这个配置的全部存储（localStorage / Cookie / 缓存）？',
      imported: '已导入', importFailed: '导入失败', savedShot: '截图已保存',
      filesChanged: '文件已变化，已自动刷新', cancel: '取消', ok: '确定', save: '保存',
      pasteTitle: '粘贴 HTML 代码', pasteName: '配置名称', pastePlaceholder: '把完整的 HTML 代码粘贴到这里…',
      newProfileName: '新配置', entryFile: '入口', updatedAt: '更新于',
      zoom: '缩放', orientationPortrait: '竖屏', orientationLandscape: '横屏',
      safeTop: '上', safeBottom: '下', safeLeft: '左', safeRight: '右',
      version: '版本', githubRepo: '主仓库 GitHub', gamesRepo: '精选仓库', installPage: '安装页', mirrorLink: '国内镜像', githubReleases: '发布页 Releases', githubIssues: '反馈 Issues', githubSource: '源码下载（安装源）', checkUpdate: '检查更新', checkingUpdate: '正在检查更新…', upToDate: '已是最新版', upToDatePartial: '暂未发现更新（部分线路未响应）', glassNote: '液态玻璃说明：桌面端为近似实现（SVG 位移折射 + 指针高光 + 色散边缘），非系统级真折射材质；均衡/节能档自动降档。', updateAvailable: '有新版可用', goDownload: '去下载', updateLater: '稍后', dismissUpdate: '忽略此版', autoUpdateCheck: '启动时自动检查更新', autoUpdateCheckHint: '经国内镜像线路查公开版本信息，不上传任何数据；可随时关闭', updateCheckFailed: '暂时连不上更新服务器（已自动尝试多条镜像线路），请检查网络后稍后再试', updateStale: '网络暂时不通，显示上次检查结果', updateViaMirror: '经国内镜像线路', catalog: '星坞精选', sendToPhone: '发送到手机', devPushHint: '电脑开发 → 手机直接导入：选项目点一下，手机确认即打开。同一 Wi-Fi，试验性明文传输。', devPushPick: '选择项目（HTML/ZIP/文件夹/.stardock）', devPushDiscover: '搜索手机', devPushNoPhone: '没搜到手机：确认同一 Wi-Fi、手机星坞在前台、避开访客网络/AP 隔离、允许本地网络与防火墙；或手动输入手机上显示的 IP:端口，或扫码导入。', devPushManual: '手动 IP:端口', devPushSend: '发送', devPushQr: '生成扫码导入二维码', devPushHot: '热同步（文件变化自动推送刷新）', devPushSending: '发送中…等待手机确认', devPushDone: '已送达手机', devPushFailed: '发送失败', about: '星坞 StarDock 电脑版 · HTML 空壳 · 多开 · 手机界面模拟 · 局域网联机（试验性）', skillCenter: 'Skill 中心', skillCenterHint: '给 AI 助手用的 Skill：一键复制安装指令粘贴给助手，或分享、打开仓库 Skill 页。不会静默安装。', skillCopyInstall: '复制安装指令', skillShare: '复制分享文案', skillOpenRepo: '打开仓库 Skill 页', skillCopied: '已复制，粘贴给你的 AI 助手即可', skillShareCopied: '分享文案已复制', skillImportFile: '导入 .stardock-skill 文件', skillImportedTitle: '导入的 Skill', skillConfirmTitle: '确认这个 Skill？', skillConfirmBody: '只展示 SKILL.md 内容供复制/分享，不执行包内代码，也不自动安装。', skillView: '查看内容', skillCopyMd: '复制 SKILL.md', skillUnknown: '深链里的 Skill 不认识，已打开 Skill 中心列表', skillDeepConfirm: '要复制它的安装指令，还是分享？', devPushExport: '导出 .stardock 包', devPushEncrypt: '加密分发（可选，生成 .key 密钥文件）', devPushEncryptHint: '默认关闭，普通分享不变。勾选后导入需 .key；.key 请单独保存、与包分开发送，丢失无法恢复。', devPushExported: '已导出', devPushKeySeparate: '密钥文件请单独保存、与包分开发送', encryptedBadge: '🔒 加密包', deviceFingerprint: '本机设备指纹（设备绑定授权签发用）', shareLink: '复制分享链接', shareLinkCopied: '分享链接已复制，发给朋友打开即可预览', shareLocalNote: '本地内容链接只含名称预览，文件本身需另行发送 .stardock 包', perfMode: '性能模式', perfPerformance: '性能（全速，后台不节流）', perfBalanced: '均衡（推荐）', perfEnergy: '节能（后台冻结、降特效）', perfHint: '性能档后台窗格不节流、预加载精选；节能档后台窗格闲置 5 分钟自动挂起、外壳动画与模糊关闭、同时运行上限降低。GPU 光栅化等内核开关按档位在启动时生效，改档后重启完全生效，其余立即生效。', perfAutoThermal: '智能温控降频', perfAutoThermalHint: '持续高负载或系统温度过高时自动往下压一到两档，冷却后逐步恢复；永不高于你选的档位', perfEffective: '当前生效', perfDegraded: '温度/负载过高，已自动降频保凉', perfRecovered: '已冷却，恢复性能', perfFrozen: '节能冻结：闲置后台窗格已自动挂起', perfRestartHint: '内核开关将在下次启动按新档位生效',
      searchProfiles: '搜索配置（名称/入口/权限）', sortRecent: '最近更新', sortName: '名称', sortCreated: '最近导入', sortOldest: '最早导入',
      filterAll: '全部状态', noMatch: '没有符合条件的配置，换个关键词或筛选试试。',
      selectAllVisible: '全选可见', clearSelection: '清空选择', selectedCount: '已选', batchSnapshot: '批量快照', batchExport: '批量完整备份',
      batchClear: '批量清除存储', batchDelete: '批量删除', batchDone: '批量操作完成', batchFailed: '失败',
      confirmBatchDelete: '删除选中的配置？它们的站点文件和独立存储都会被删掉。', confirmBatchClear: '清除选中配置的全部存储（localStorage / Cookie / 缓存）？',
      restoreWorkspace: '启动时恢复上次工作区', restoreWorkspaceHint: '重新打开上次运行的配置与窗格布局（机型/横竖屏）；默认关，冷启动只进主界面',
      diagnostics: '诊断', storageTab: '存储', perfTab: '性能', shortcuts: '快捷键', refreshDiag: '刷新诊断',
      diagProcesses: '进程', diagCpu: 'CPU', diagMemory: '内存', diagUptime: '运行时长', diagSite: '站点', diagSnapshots: '快照', diagCookies: 'Cookie 数',
      diagFiles: '文件', diagTotal: '合计', diagLargest: '最大文件', diagTruncated: '文件过多，仅统计前一部分', diagLoading: '正在统计…', diagEmpty: '暂无数据，点刷新诊断统计。',
      scSearch: '搜索配置', scSwitch: '切换到第 N 个可见配置', menuFile: '文件', menuEdit: '编辑', menuView: '视图', menuWindow: '窗口', menuHelp: '帮助'
    },
    en: {
      appName: 'StarDock', appNameEn: 'STARDOCK',
      myDock: 'My StarDock', profiles: 'Profiles', myApps: 'My apps', moreImport: 'More ways to import', manage: 'Manage', connect: 'Connect', browsePicks: 'Browse Picks', pasteInstead: 'Paste code instead', importHtml: 'Import HTML', importZip: 'Import ZIP site',
      importFolder: 'Import folder', importBackup: 'Restore full backup', pasteCode: 'Paste code', dropHint: 'You can also drag HTML / ZIP files into the window',
      emptyTitle: 'Your dock is empty', emptyBody: 'Import an HTML file or a ZIP site and it will dock here, ready to open anytime.',
      emptyShort: 'Imported sites dock here.', openRecent: 'Open most recent profile',
      stageIdleTitle: 'Pick a profile to open',
      stageIdleBody: 'Your profiles are docked on the left — tap Open or the button below to continue. Suspended pages collect in the preview dock below, ready to resume.',
      open: 'Open', suspend: 'Suspend', resume: 'Resume', close: 'Close', rename: 'Rename', delete: 'Delete',
      clearData: 'Clear storage', openFolder: 'Open folder', updateSite: 'Update site files', snapshot: 'Snapshot', rollback: 'Roll back', exportProfile: 'Full backup', snapshotDone: 'Version snapshot saved (latest 5 kept)', rollbackPick: 'Enter snapshot number to restore:', rollbackNone: 'No snapshots yet — take one or update the site once', rollbackDone: 'Rolled back (the pre-rollback version was auto-saved)', exportDone: 'Exported to',
      running: 'Running', suspended: 'Suspended', docked: 'Docked',
      suspendedDock: 'Suspended previews', expand: 'Expand', collapse: 'Collapse',
      device: 'Device', rotate: 'Rotate', compare: 'Compare sizes', addPane: 'Add screen', removePane: 'Remove screen',
      screenshot: 'Screenshot PNG', console: 'Console', devtools: 'DevTools', reload: 'Reload',
      back: 'Back', forward: 'Forward', safeArea: 'Safe area', cutout: 'Cutout / Dynamic Island', statusBar: 'Status bar',
      fit: 'Fit window', actualSize: 'Actual size',
      settings: 'Settings', language: 'Language', langAuto: 'Follow system', langZh: '中文', langEn: 'English',
      theme: 'Appearance', themeDark: 'Dark', themeLight: 'Light', themeAuto: 'Follow system',
      autoReload: 'Auto-reload on file change', autoReloadHint: 'Watches the imported folder and reloads the page after you save',
      deviceName: 'This device name (shown on LAN)', defaultDevice: 'Default device',
      lan: 'LAN multiplayer', lanExperimental: 'Experimental · encrypted between new versions; plaintext members are labelled in the member list — do not send sensitive data',
      lanEncQr: 'Encrypted · verified (QR)', lanEncQrPending: 'Encrypted · verifying', lanEncCode: 'Encrypted · unverified (code)',
      lanEncNone: 'Encrypted · unverified', lanEncPlain: 'Plaintext (old version)', lanEncOnly: 'Encryption only (reject plaintext joiners)',
      lanQrHint: 'Scan with StarDock on your phone to join (verified encryption), or enter the code manually (encrypted, unverified)',
      lanEncRequired: 'The host only allows encrypted joins — please upgrade StarDock', lanEncFailed: 'QR verification failed — please scan again',
      lanConnectHint: 'Ways to connect: 1) auto-discovery 2) scan / pairing link on the phone 3) manual IP + pairing code 4) hotspot direct (start the hotspot, then discover) 5) USB file transfer as fallback. If one fails, try the next. Quick import: drag & drop, double-click a .stardock file, or Ctrl/Cmd+Shift+I to import from the clipboard.',
      lanHost: 'Create room', lanRoomName: 'Room name', lanCode: 'Pairing code', lanCodeHint: 'Ask joiners to enter these 4 digits on their device',
      lanDiscover: 'Discover rooms', lanRescan: 'Rescan', lanNoRooms: 'No rooms found. Check you are on the same Wi-Fi; avoid guest networks / AP isolation.',
      lanManual: 'Join manually', lanManualHint: 'IP:port (fallback when discovery fails)', lanJoin: 'Join',
      lanLeave: 'Leave room', lanCloseRoom: 'Close room', lanMembers: 'Members', lanHostTag: 'Host', lanSelfTag: 'Me',
      lanUnavailable: 'The LAN module (lan.js) is not ready yet, so multiplayer is unavailable. window.StarDockLAN is still injected into pages, reporting not-connected.',
      lanNotConnected: 'Not connected', lanConnectedHost: 'Room created, waiting for joiners', lanConnectedPeer: 'Joined room',
      lanEnterCode: 'Enter the 4-digit code shown on the host screen', lanBadCode: 'Wrong code — check the host screen again',
      lanReconnecting: 'Connection lost, reconnecting…', lanGenericError: 'LAN connection error — please retry', lanAwayTag: 'away', lanNeedsUpgrade: 'Upgrade needed',
      lanNotLan: 'Only rooms on the same LAN can be joined — check Wi-Fi', lanRateLimited: 'Too many attempts, wait 30 seconds',
      lanRoomFull: 'Room is full (16 people)', lanBadVersion: 'Incompatible version — please upgrade StarDock', lanHostLeft: 'The host closed the room',
      consoleEmpty: 'Page console output will appear here', consoleClear: 'Clear',
      confirmDelete: 'Delete this profile? Its site files and isolated storage will be removed.',
      confirmClear: 'Clear all storage for this profile (localStorage / cookies / cache)?',
      imported: 'Imported', importFailed: 'Import failed', savedShot: 'Screenshot saved',
      filesChanged: 'Files changed — page auto-reloaded', cancel: 'Cancel', ok: 'OK', save: 'Save',
      pasteTitle: 'Paste HTML code', pasteName: 'Profile name', pastePlaceholder: 'Paste the complete HTML code here…',
      newProfileName: 'New profile', entryFile: 'Entry', updatedAt: 'Updated',
      zoom: 'Zoom', orientationPortrait: 'Portrait', orientationLandscape: 'Landscape',
      safeTop: 'T', safeBottom: 'B', safeLeft: 'L', safeRight: 'R',
      version: 'Version', githubRepo: 'Main repo (GitHub)', gamesRepo: 'Picks repo', installPage: 'Install page', mirrorLink: 'Mirror', githubReleases: 'Releases', githubIssues: 'Issues', githubSource: 'Source download', checkUpdate: 'Check for updates', checkingUpdate: 'Checking for updates…', upToDate: 'You are up to date', upToDatePartial: 'No update found yet (some routes did not respond)', glassNote: 'Liquid glass note: on desktop this is an approximation (SVG displacement refraction + pointer sheen + chromatic rim), not a system refraction material; Balanced/Energy modes step it down.', updateAvailable: 'A new version is available', goDownload: 'Download', updateLater: 'Later', dismissUpdate: 'Skip this version', autoUpdateCheck: 'Check for updates on launch', autoUpdateCheckHint: 'Checks public version info via mirror routes; nothing is uploaded. Can be turned off anytime', updateCheckFailed: 'Could not reach the update server (mirror routes were tried automatically) — check your network and try again later', updateStale: 'Offline — showing the last check result', updateViaMirror: 'via mirror route', catalog: 'StarDock Picks', sendToPhone: 'Send to phone', devPushHint: 'Develop on computer, import on phone in one tap. Same Wi-Fi, experimental plaintext.', devPushPick: 'Pick project (HTML/ZIP/folder/.stardock)', devPushDiscover: 'Find phones', devPushNoPhone: 'No phone found: same Wi-Fi, StarDock in foreground, avoid guest/AP isolation, allow local network/firewall; or enter IP:port manually, or scan QR.', devPushManual: 'Manual IP:port', devPushSend: 'Send', devPushQr: 'QR import code', devPushHot: 'Hot sync (auto push on change)', devPushSending: 'Sending, waiting for phone', devPushDone: 'Delivered to phone', devPushFailed: 'Send failed', about: 'StarDock Desktop · HTML shell · multi-profile · phone simulation · LAN multiplayer (experimental)', skillCenter: 'Skill Center', skillCenterHint: 'Skills for your AI assistant: copy the install instruction and paste it to your assistant, share it, or open the repo Skill page. Nothing installs silently.', skillCopyInstall: 'Copy install instruction', skillShare: 'Copy share text', skillOpenRepo: 'Open repo Skill page', skillCopied: 'Copied — paste it to your AI assistant', skillShareCopied: 'Share text copied', skillImportFile: 'Import .stardock-skill file', skillImportedTitle: 'Imported Skill', skillConfirmTitle: 'Confirm this Skill?', skillConfirmBody: 'Only shows SKILL.md for copy/share. No code in the package is executed and nothing installs automatically.', skillView: 'View content', skillCopyMd: 'Copy SKILL.md', skillUnknown: 'Unknown skill in the deep link — showing the Skill Center list', skillDeepConfirm: 'Copy its install instruction, or share it?', devPushExport: 'Export .stardock package', devPushEncrypt: 'Encrypted distribution (optional, generates a .key file)', devPushEncryptHint: 'Off by default; normal sharing is unchanged. When on, importing needs the .key — keep it separate from the package and send it separately; it cannot be recovered if lost.', devPushExported: 'Exported', devPushKeySeparate: 'Keep the key file separate from the package and send it separately', encryptedBadge: '🔒 Encrypted', deviceFingerprint: 'Device fingerprint (for device-bound licences)', shareLink: 'Copy share link', shareLinkCopied: 'Share link copied — send it to a friend to preview', shareLocalNote: 'A local-content link only carries a name preview; send the .stardock package itself separately', perfMode: 'Performance mode', perfPerformance: 'Performance (full speed, no background throttling)', perfBalanced: 'Balanced (recommended)', perfEnergy: 'Energy saver (freeze background, fewer effects)', perfHint: 'Performance keeps background panes unthrottled and preloads Picks; Energy saver auto-suspends idle background panes after 5 minutes, turns off shell animation/blur and lowers running limits. Kernel switches such as GPU rasterization apply per mode at launch — restart to apply them fully; everything else applies immediately.', perfAutoThermal: 'Smart thermal throttling', perfAutoThermalHint: 'Steps down one or two modes under sustained load or high system temperature, then recovers gradually; never goes above your chosen mode', perfEffective: 'Currently active', perfDegraded: 'Too hot / overloaded — throttled down to stay cool', perfRecovered: 'Cooled down — performance restored', perfFrozen: 'Energy freeze: idle background panes auto-suspended', perfRestartHint: 'Kernel switches will apply on next launch',
      searchProfiles: 'Search profiles (name / entry / permissions)', sortRecent: 'Recently updated', sortName: 'Name', sortCreated: 'Recently imported', sortOldest: 'Oldest imported',
      filterAll: 'All states', noMatch: 'No profiles match — try another keyword or filter.',
      selectAllVisible: 'Select visible', clearSelection: 'Clear selection', selectedCount: 'Selected', batchSnapshot: 'Batch snapshot', batchExport: 'Batch full backup',
      batchClear: 'Batch clear storage', batchDelete: 'Batch delete', batchDone: 'Batch finished', batchFailed: 'failed',
      confirmBatchDelete: 'Delete the selected profiles? Their site files and isolated storage will be removed.', confirmBatchClear: 'Clear all storage for the selected profiles (localStorage / cookies / cache)?',
      restoreWorkspace: 'Restore last workspace on launch', restoreWorkspaceHint: 'Reopens the profiles and pane layout (device / orientation) from last run. Off by default — cold start goes to the main screen only',
      diagnostics: 'Diagnostics', storageTab: 'Storage', perfTab: 'Performance', shortcuts: 'Keyboard shortcuts', refreshDiag: 'Refresh diagnostics',
      diagProcesses: 'Processes', diagCpu: 'CPU', diagMemory: 'Memory', diagUptime: 'Uptime', diagSite: 'Site', diagSnapshots: 'Snapshots', diagCookies: 'Cookies',
      diagFiles: 'files', diagTotal: 'Total', diagLargest: 'Largest files', diagTruncated: 'Too many files — only the first part was counted', diagLoading: 'Counting…', diagEmpty: 'No data yet — refresh diagnostics to count.',
      scSearch: 'Search profiles', scSwitch: 'Switch to Nth visible profile', menuFile: 'File', menuEdit: 'Edit', menuView: 'View', menuWindow: 'Window', menuHelp: 'Help'
    }
  };

  /** 解析语言：显式 zh/en 优先；auto 跟随系统，中文系统→zh，其余→en（中文默认产品口径下未知→zh 由调用方决定）。 */
  function resolveLang(setting, systemLocale) {
    if (setting === 'zh' || setting === 'en') return setting;
    var loc = String(systemLocale || '').toLowerCase();
    if (loc.indexOf('zh') === 0) return 'zh';
    if (loc) return 'en';
    return 'zh'; // 无系统信息时中文默认
  }

  function t(lang, key) {
    var dict = STRINGS[lang] || STRINGS.zh;
    if (Object.prototype.hasOwnProperty.call(dict, key)) return dict[key];
    if (Object.prototype.hasOwnProperty.call(STRINGS.zh, key)) return STRINGS.zh[key];
    return key;
  }

  /* ---------------- 机型预设 ----------------
   * width/height 为 CSS 逻辑像素（竖屏）；cutout: island|notch|punch|none；
   * safe 为竖屏安全区内边距（逻辑像素，近似真机 env(safe-area-inset-*)）。
   */
  var DEVICES = [
    { id: 'iphone-17-pro-max', name: 'iPhone 17 Pro Max', width: 440, height: 956, dpr: 3, cutout: 'island', radius: 55, safe: { top: 59, bottom: 34, left: 0, right: 0 } },
    { id: 'iphone-16-pro', name: 'iPhone 16 Pro', width: 402, height: 874, dpr: 3, cutout: 'island', radius: 55, safe: { top: 59, bottom: 34, left: 0, right: 0 } },
    { id: 'iphone-14', name: 'iPhone 14 / 13', width: 390, height: 844, dpr: 3, cutout: 'notch', radius: 47, safe: { top: 47, bottom: 34, left: 0, right: 0 } },
    { id: 'iphone-se', name: 'iPhone SE', width: 375, height: 667, dpr: 2, cutout: 'none', radius: 0, safe: { top: 20, bottom: 0, left: 0, right: 0 } },
    { id: 'pixel-9', name: 'Pixel 9', width: 412, height: 915, dpr: 2.625, cutout: 'punch', radius: 36, safe: { top: 36, bottom: 24, left: 0, right: 0 } },
    { id: 'galaxy-s24', name: 'Galaxy S24', width: 360, height: 780, dpr: 3, cutout: 'punch', radius: 28, safe: { top: 32, bottom: 20, left: 0, right: 0 } },
    { id: 'ipad-11', name: 'iPad 11″', width: 820, height: 1180, dpr: 2, cutout: 'none', radius: 24, safe: { top: 24, bottom: 20, left: 0, right: 0 } },
    { id: 'desktop', name: 'Desktop / 桌面', width: 1280, height: 800, dpr: 1, cutout: 'none', radius: 0, safe: { top: 0, bottom: 0, left: 0, right: 0 } }
  ];

  function deviceById(id) {
    for (var i = 0; i < DEVICES.length; i++) if (DEVICES[i].id === id) return DEVICES[i];
    return DEVICES[0];
  }

  /** 给定机型与方向，算出舞台尺寸、安全区、挖孔几何（纯函数，可自测）。 */
  function frameGeometry(device, landscape) {
    var w = landscape ? device.height : device.width;
    var h = landscape ? device.width : device.height;
    var safe;
    if (!landscape) {
      safe = { top: device.safe.top, bottom: device.safe.bottom, left: device.safe.left, right: device.safe.right };
    } else if (device.cutout === 'island' || device.cutout === 'notch') {
      // 横屏：挖孔转到左侧，左右各留安全区，底部 home indicator 仍在
      var side = Math.max(device.safe.top, 44);
      safe = { top: 0, bottom: Math.min(device.safe.bottom, 21), left: side, right: side };
    } else if (device.cutout === 'punch') {
      safe = { top: 0, bottom: Math.min(device.safe.bottom, 20), left: device.safe.top, right: 0 };
    } else {
      safe = { top: 0, bottom: Math.min(device.safe.bottom, 20), left: 0, right: 0 };
    }
    var cutout = null;
    if (device.cutout === 'island') {
      cutout = landscape
        ? { kind: 'island', x: 11, y: Math.round(h / 2 - 63), w: 37, h: 126, r: 19 }
        : { kind: 'island', x: Math.round(w / 2 - 63), y: 11, w: 126, h: 37, r: 19 };
    } else if (device.cutout === 'notch') {
      cutout = landscape
        ? { kind: 'notch', x: 0, y: Math.round(h / 2 - 75), w: 30, h: 150, r: 18 }
        : { kind: 'notch', x: Math.round(w / 2 - 75), y: 0, w: 150, h: 30, r: 18 };
    } else if (device.cutout === 'punch') {
      cutout = landscape
        ? { kind: 'punch', x: 12, y: Math.round(h / 2 - 11), w: 22, h: 22, r: 11 }
        : { kind: 'punch', x: Math.round(w / 2 - 11), y: 12, w: 22, h: 22, r: 11 };
    }
    return { width: w, height: h, safe: safe, cutout: cutout, radius: device.radius };
  }

  /* ---------------- ZIP 条目路径校验（防路径穿越） ---------------- */
  /**
   * 校验并规范化 ZIP 内条目名。合法返回相对 POSIX 路径，非法返回 null。
   * 拒绝：绝对路径、盘符、.. 段、空名、NUL、反斜杠穿越。
   */
  function sanitizeEntryPath(name) {
    if (typeof name !== 'string' || !name) return null;
    if (name.indexOf('\0') !== -1) return null;
    var p = name.replace(/\\/g, '/');
    if (p.charAt(0) === '/') return null;
    if (/^[a-zA-Z]:/.test(p)) return null;
    var parts = p.split('/');
    var out = [];
    for (var i = 0; i < parts.length; i++) {
      var seg = parts[i];
      if (seg === '' || seg === '.') continue;
      if (seg === '..') return null;
      /* Windows 会剥掉分段尾部的点/空格（'.. ' 落盘即父目录穿越），
       * 冒号是盘符/NTFS ADS 分隔符，控制符与保留设备名同样不可
       * 跨端落盘：一律拒绝，不靠落盘端文件系统兜底。 */
      if (/[\x00-\x1f\x7f:]/.test(seg) || /[. ]$/.test(seg)) return null;
      if (/^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\.|$)/i.test(seg)) return null;
      out.push(seg);
    }
    if (!out.length) return null;
    return out.join('/');
  }

  /** 在文件清单里挑入口 HTML：根 index.html > 最浅 index.html > 最浅任意 .html。 */
  function pickEntryFile(files) {
    var htmls = files.filter(function (f) { return /\.html?$/i.test(f); });
    if (!htmls.length) return null;
    function depth(f) { return f.split('/').length; }
    var indexes = htmls.filter(function (f) { return /(^|\/)index\.html?$/i.test(f); });
    var pool = indexes.length ? indexes : htmls;
    pool.sort(function (a, b) { return depth(a) - depth(b) || a.length - b.length; });
    return pool[0];
  }

  /** 手动 IP:端口解析（LAN 兜底）。合法返回 {host, port}，否则 null。 */
  function parseHostPort(text) {
    var m = String(text || '').trim().match(/^([a-zA-Z0-9.\-]+|\[[0-9a-fA-F:]+\])(?::(\d{1,5}))?$/);
    if (!m) return null;
    var port = m[2] ? parseInt(m[2], 10) : null;
    if (port !== null && (port < 1 || port > 65535)) return null;
    return { host: m[1].replace(/^\[|\]$/g, ''), port: port };
  }

  /**
   * 解析 stardock://join?host=&port=&code=&room=&s= 加入链接（二维码内容粘贴兜底）。
   * s 为 128-bit 秘密 base64url（扫码已验证加密）；合法返回
   * {host, port, code, secret}，否则 null。addr=IP:端口 形态亦可。
   */
  function parseJoinLink(text) {
    var m = String(text || '').trim().match(/^stardock:\/\/?join\?(.+)$/i);
    if (!m) return null;
    var params = {};
    m[1].split('&').forEach(function (pair) {
      var i = pair.indexOf('=');
      if (i > 0) {
        try { params[pair.slice(0, i)] = decodeURIComponent(pair.slice(i + 1)); } catch (e) {}
      }
    });
    var host = params.host || '';
    var port = params.port ? parseInt(params.port, 10) : null;
    if (!host && params.addr) {
      var parsed = parseHostPort(params.addr);
      if (parsed) { host = parsed.host; port = parsed.port; }
    }
    if (!host || !port || port < 1 || port > 65535) return null;
    return {
      host: host, port: port,
      code: params.code || '',
      secret: params.s || '',
    };
  }

  function formatTime(ts, lang) {
    try {
      return new Date(ts).toLocaleString(lang === 'en' ? 'en-US' : 'zh-CN', { hour12: false });
    } catch (e) { return new Date(ts).toISOString(); }
  }


  /**
   * 虚拟列表窗口计算：offsets[i] 为第 i 项顶部偏移（长度 count+1，
   * 末项为总高）。给定 scrollTop/视口高/预渲染边距，二分返回
   * [start, end) 应渲染区间。纯函数，渲染层与自测共用。
   */
  function virtualRange(offsets, scrollTop, viewportHeight, overscan) {
    var count = Math.max(0, offsets.length - 1);
    if (!count) return { start: 0, end: 0, totalHeight: 0 };
    var total = offsets[count];
    var top = Math.max(0, scrollTop - (overscan || 0));
    var bottom = scrollTop + Math.max(0, viewportHeight) + (overscan || 0);
    var lo = 0, hi = count;
    while (lo < hi) { // 第一个底边 > top 的项
      var mid = (lo + hi) >> 1;
      if (offsets[mid + 1] <= top) lo = mid + 1; else hi = mid;
    }
    var start = lo;
    lo = start; hi = count;
    while (lo < hi) { // 第一个顶边 >= bottom 的项（不含）
      var mid2 = (lo + hi) >> 1;
      if (offsets[mid2] < bottom) lo = mid2 + 1; else hi = mid2;
    }
    return { start: start, end: Math.max(start, lo), totalHeight: total };
  }

  /* ---------------- 分享落地页链接（docs/share/） ----------------
   * 精选内容带 id，落地页按 id 拉目录一键导入；本地内容只带
   * name/author/desc 预览（不含文件本身，落地页如实标注需发包）。
   * 参数限长防超长 URL；一律 encodeURIComponent。 */
  var SHARE_BASE = 'https://xiaoyuzhou21.github.io/htmlshell-ios/share/';
  function buildShareUrl(opts) {
    opts = opts || {};
    var q = [];
    function add(key, val, max) {
      var v = String(val == null ? '' : val).trim().slice(0, max);
      if (v) q.push(key + '=' + encodeURIComponent(v));
    }
    if (opts.id) add('id', opts.id, 80);
    else {
      add('name', opts.name, 80);
      add('author', opts.author, 40);
      add('desc', opts.desc, 200);
    }
    return SHARE_BASE + (q.length ? '?' + q.join('&') : '');
  }

  var api = {
    STRINGS: STRINGS, resolveLang: resolveLang, t: t,
    DEVICES: DEVICES, deviceById: deviceById, frameGeometry: frameGeometry,
    sanitizeEntryPath: sanitizeEntryPath, pickEntryFile: pickEntryFile,
    parseHostPort: parseHostPort, parseJoinLink: parseJoinLink, formatTime: formatTime,
    virtualRange: virtualRange,
    SHARE_BASE: SHARE_BASE, buildShareUrl: buildShareUrl
  };
  if (typeof module !== 'undefined' && module.exports) module.exports = api;
  global.StarDockShared = api;
})(typeof window !== 'undefined' ? window : globalThis);
