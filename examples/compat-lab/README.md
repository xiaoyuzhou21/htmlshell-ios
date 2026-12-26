# 星坞兼容实验室 StarDock Compat Lab

公开兼容测试集自测页：**123 项 / 12 类目**（核心 59 · 可选 53 · 手工 11）。
规范、通过标准与三端/PWA 现状矩阵见
[`docs/compat-testset.md`](../../docs/compat-testset.md)。

## 跑法

- **iOS / Android / 桌面**：把本文件夹整包（文件夹 / ZIP / `.stardock`）
  导入一个新配置打开。`manifest.json` 已声明相关权限，导入确认时核对。
  自动项打开即真运行（Worker/WASM/IndexedDB/WebGL 往返回读，非存在性检测）；
  手工项（定位/相机/麦克风/上传/下载/断网/后台/杀进程/隔离/大包/低内存）
  按页面规程逐项做并判定——页面绝不自动弹权限。
- **PWA 轻量版**：只支持单文件，多文件项预期失败（定位使然，见规范 §2/§6）。
- **普通浏览器对照**：本地静态服务器打开本文件夹
  （`python3 -m http.server`），不要用 `file://` 直开。

跑完点「复制 JSON 报告」回传，注明机型、系统、星坞版本与导入方式。
核心/可选分开计分，手工项不计入自动兼容率，⚠️ 不算通过。

## 文件

| 文件 | 用途 |
|---|---|
| `index.html` | 自测页（注册表 + runner + 手工规程 + 报告导出） |
| `module.js` / `chunk-lazy.js` / `module-tla.js` / `module-url.js` | ESM 静态/动态 import、代码分割、顶层 await 与 import.meta.url 夹具 |
| `assets/css-import.css` / `css-base.css` / `pixel.png` / `icon.svg` | CSS @import 链、图片与 SVG asset 夹具 |
| `assets/app-a1b2c3d4.js.map` | source map 可达性夹具 |
| `worker.js` / `worker-module.js` / `worker-fetch.js` | 经典 / Module Worker 与 Worker 内 fetch 夹具 |
| `tiny.wasm` | 41 字节 WASM 夹具（导出 `add`） |
| `assets/app-a1b2c3d4.js/.css` | Vite 风格 hashed asset 夹具 |
| `data.json` / `中文 资源.json` | fetch 相对/绝对路径与中文文件名夹具 |
| `manifest.json` | `.stardock` 权限声明（除 lan 外全声明，供手工项使用） |

维护：改自测项须同步规范矩阵，`python3 tools/check-compat-lab.py`
通过才算一致。无头真运行（CI 门禁）：
`python3 tools/run-compat-lab.py`（需 Chromium/Chrome，见脚本说明）。许可随仓库 `LICENSE`（PolyForm Noncommercial，
自用免费，商用需作者书面授权）。
