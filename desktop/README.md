# 星坞 StarDock 电脑版（Electron）

HTML 空壳 App 的桌面版：导入 HTML / ZIP 整站 / 文件夹 / 粘贴代码，多开配置各自独立
目录 + 独立 session partition 存储，冷启动进主界面，挂起快照预览卡片展开/收起，
中文默认双语跟随系统，液态玻璃 UI（深蓝 + 奶油黄 + 薄荷，对齐仓库
`docs/design-system.zh-CN.md`）。当前版本：iOS 3.23.0 / Android 1.21.0 / 电脑版 1.15.0（Release `v3.23.0`）。

电脑特色：模拟手机界面（机型预设含 iPhone 17 Pro Max 灵动岛、刘海、挖孔，
横竖屏、安全区模拟 + `--stardock-safe-*` CSS 变量注入）、多尺寸并排对比、
文件变化自动刷新（watch 导入目录）、控制台日志面板、截图导出 PNG、DevTools。

App 内「星坞精选」精选库：逛精选、搜索筛选、一键导入（镜像兜底、
SHA256 校验、权限确认）；官方精选包加密+水印溯源，普通包不设限。
深链 `stardock://import?url=` 承接导入（来源明示+权限确认，绝不静默
安装）；手机端分享/打开导入默认新建配置、主屏幕快捷方式直达配置
为手机端功能（见 `docs/quick-import.md`），桌面端以深链/拖放导入为主。
StarDock API v2：`updateWidget` 为置顶小窗，`backgroundSync` 为
主进程常驻调度 + 托盘（关主窗口继续跑，可选登录启动，托盘退出
即停），见 `docs/capability-api.md` 与 `background-sync.js`。

局域网联机（试验性，LAN v2 加密分级：扫码已验证 / 手动码未验证 /
旧端明文标注，房主可开「仅加密」；对齐 `docs/lan-protocol.md`）：建房显示 4 位配对码、
发现房间列表、手动 IP:端口加入、成员列表；页面注入 `window.StarDockLAN`
（send/broadcast/onMessage/peers/state + `stardock-lan` 事件）。
传输层由同目录 `lan.js` 提供（接口 `createLan({deviceName, deviceId})` →
`host/join/discover/send/broadcast/leave/peers/state`，事件
`message/peers/state/error`）；`lan.js` 不存在时 UI 明确提示降级，
页面侧 API 仍注入并报告未连接。

## 结构

| 文件 | 说明 |
|---|---|
| `main.js` | 主进程：窗口、IPC 白名单、导入、watch、LAN 桥、截图保存 |
| `preload.js` | 主窗口桥（contextIsolation，通道白名单） |
| `guest-preload.js` | 注入每个 HTML 页面的 `window.StarDockLAN` |
| `shared.js` | 纯函数层：i18n 字典、机型预设/几何、ZIP 路径校验（渲染层与自测共用） |
| `zip.js` | 零依赖 ZIP 解压（Node zlib，store/deflate，防路径穿越/符号链接/CRC 校验；按文件描述符按条目读取，大包不整包驻留内存） |
| `crypto-package.js` | 官方精选加密包（仅精选，普通包不加密不设限）：导入兼容 tools 分块格式（formatVersion=2，HKDF 包装 CEK + 逐块 AES-256-GCM + 水印，规范 `docs/package-encryption.md`）与 `.enc` 单文件格式（nonce12‖密文‖tag16）；打包加密为官方选项默认关，生成 `.key`；密钥经 safeStorage 包裹存本机（换机无密钥失效），解密逐块流式进 staging、验签失败旧站保留 |
| `renderer/` | `index.html` / `app.js` / `styles.css`（vanilla JS，无构建步骤） |
| `assets/icon.png` | 图标：复制自仓库 `assets/icon-1024.png`（1024×1024 母版），electron-builder 以此生成 icns/ico |
| `test/selftest.js` | 无 GUI 自测：i18n / 机型 / ZIP（含穿越、符号链接、CRC 拒绝） |

## 运行与打包

```bash
npm install        # electron + electron-builder（devDependencies）
npm start          # 开发运行
npm test           # 纯函数自测（含加密包与 tools 互通）
node test/perf-bench.js  # 性能实测（启动解析/peek/打包加密/解密吞吐/列表虚拟化）
npm run dist:mac   # macOS DMG（未签名：identity=null，首次打开需右键→打开）
npm run dist:win   # Windows NSIS 安装包 + portable 单文件（未签名）
npm run dist:linux # Linux AppImage + deb（实验性开发版，未真机验证；CI ubuntu 构建）
```

- appId：`com.mystar.stardock`，productName：星坞 StarDock。
- 未签名说明：电脑版未签名/未公证（与 Android 正式签名 APK、iOS
  未签名 IPA 需自签是三套不同口径，勿混）。mac 首次打开会被
  Gatekeeper 拦，右键 App →「打开」即可；Windows SmartScreen 选
  「仍要运行」。正式签名后再改 `build.mac.identity` / Windows 证书配置。
- 数据位置：Electron `userData` 下 `profiles.json` / `settings.json` /
  `profiles/<id>/site/`，会话存储走 `persist:stardock-<id>` partition。

## 性能（1.3.1 起的历史优化记录，非当前版本说明）

- 启动：lan/devpush/skill/provenance/updates 懒加载（首用才解析），
  窗口 ready-to-show 再显示，文件监听延后到首帧后；渲染层四路 IPC
  并行拉取、只渲染一遍。
- 导入：peek/provenance 按条目读文件（只读中央目录+manifest），
  ZIP 按条目解压落盘，不再整包驻留内存；加密包逐块解密。
- 列表：配置 >36 时虚拟化渲染（只渲染视口附近卡片）+ 事件委托；
  卡片/按钮去 backdrop-filter（父级大面保留玻璃），光晕改径向渐变，
  挂起快照图 async 解码 + content-visibility。

## 许可证

源码开放（source-available，非 OSI 开源）非商业许可：PolyForm
Noncommercial License 1.0.0 — 个人自用免费，商业使用需联系作者
xiaoyuzhou21 书面授权。见仓库根 `LICENSE`。
