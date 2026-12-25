# 星坞 StarDock 电脑版（Electron）

HTML 空壳 App 的桌面版：导入 HTML / ZIP 整站 / 文件夹 / 粘贴代码，多开配置各自独立
目录 + 独立 session partition 存储，冷启动进主界面，挂起快照预览卡片展开/收起，
中文默认双语跟随系统，液态玻璃 UI（深蓝 + 奶油黄 + 薄荷，对齐仓库
`docs/design-system.zh-CN.md`）。

电脑特色：模拟手机界面（机型预设含 iPhone 17 Pro Max 灵动岛、刘海、挖孔，
横竖屏、安全区模拟 + `--stardock-safe-*` CSS 变量注入）、多尺寸并排对比、
文件变化自动刷新（watch 导入目录）、控制台日志面板、截图导出 PNG、DevTools。

局域网联机（试验性，对齐 `docs/lan-protocol.md`）：建房显示 4 位配对码、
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
| `zip.js` | 零依赖 ZIP 解压（Node zlib，store/deflate，防路径穿越/符号链接/CRC 校验） |
| `renderer/` | `index.html` / `app.js` / `styles.css`（vanilla JS，无构建步骤） |
| `assets/icon.png` | 图标：复制自仓库 `assets/icon-1024.png`（1024×1024 母版），electron-builder 以此生成 icns/ico |
| `test/selftest.js` | 无 GUI 自测：i18n / 机型 / ZIP（含穿越、符号链接、CRC 拒绝） |

## 运行与打包

```bash
npm install        # electron + electron-builder（devDependencies）
npm start          # 开发运行
npm test           # 纯函数自测
npm run dist:mac   # macOS DMG（未签名：identity=null，首次打开需右键→打开）
npm run dist:win   # Windows NSIS 安装包 + portable 单文件（未签名）
```

- appId：`com.mystar.stardock`，productName：星坞 StarDock。
- 未签名说明：mac 首次打开会被 Gatekeeper 拦，右键 App →「打开」即可；
  Windows SmartScreen 选「仍要运行」。正式签名后再改 `build.mac.identity` /
  Windows 证书配置。
- 数据位置：Electron `userData` 下 `profiles.json` / `settings.json` /
  `profiles/<id>/site/`，会话存储走 `persist:stardock-<id>` partition。
