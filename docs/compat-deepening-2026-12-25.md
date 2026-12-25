# 星坞适配能力全面加深报告（2026-12-25）

> 📌 **历史快照（非当前状态）**：本文记录当时（2026-12-25 前后）的基线、调研与结论，其中版本 / 签名 / 加密口径均为当时状态，不代表当前；当前版本与口径以仓库根 `version.json`、README 与 `CHANGELOG.md` 为准。


三组专家深审（Android/iOS/桌面+导入）+ 机型矩阵，结论：移动端虚拟 origin 底子好，
桌面 file:// 是最大洼地；兼容清单文档多处过期已同步修正口径。

## 本版落地
- 桌面：sdock:// 虚拟安全源服务层（模块/fetch/Worker/WASM/绝对路径/SPA 回退/
  Range/charset 嗅探/大小写+NFC 回退），guest-preload 改 contextBridge
  （此前 contextIsolation 下 StarDockLAN/StarDock 页面不可见），ZIP 中文名
  GB18030 嗅探，guestPreloadUrl pathToFileURL。
- Android：SSL 自签确认框 + BasicAuth 账号框（绝不静默放行），剪贴板桥
  常开（原生 readText 在 WebView 必拒），window.open/_blank 外链走系统
  浏览器不顶掉应用，SW 注册失败回假 registration 不二次抛错，旧内核
  阈值 90→105 + UA 解析兜底（厂商 WebView 版本名差异），入口评分
  （index 任意层 > main/home/default/app > 普通页，xhtml/shtml 认），
  目录 301、SPA 仅导航回退、大小写/NFC 回退查找。
- iOS：canShare、Notification/vibrate/SW 守卫、window.open 外链桥、
  剪贴板桥常开、watchPosition id 高位偏移、MIME 表补 20+ 项、
  本地资源全 no-cache+ETag（重导入不吃旧 JS/CSS）。
- 兼容实验室 examples/compat-lab：33 项自测（存储/媒体/传感器/路由/
  安全上下文/能力 API），真机打开即出兼容率。

## 机型矩阵要点
- iOS 15 下限：无 import maps/:has/容器查询，构建目标 Safari 15；
  17+ 独立 dataStore；灵动岛/刘海/Home 键安全区三形态；旧机型
  blob 导出内存风险。iOS 26 WebGPU 待真机验。
- Android：GMS 机型 WebView 近最新；国行小米/OPPO/vivo/华为随 OTA
  滞后是主风险，已分级提示；HarmonyOS NEXT 无安卓运行时装不了 APK，
  需在下载页明示。
- 桌面：Intel Mac 无包（待 universal）、Win10+ 下限、Chromium 130
  内核冻结需定期升 Electron。

## 残余限制（如实）
- iOS 本地 SW 受自定义 scheme 根本限制；crypto.subtle/isSecureContext
  待真机确认，不伪造。
- 通知真桥（双端）、share files、ClipboardItem 图片、桌面 Intel 包、
  Android 桌面 UA 开关、注入 documentStart 时机：排后续版本。
- 真机矩阵实测未跑：兼容实验室已备，用户双机打开即可回传兼容率。
