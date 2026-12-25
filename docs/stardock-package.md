# .stardock 包格式规范 v1

> Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock。本规范可自由实现，
> 实现时请注明出处「.stardock format by StarDock (xiaoyuzhou21)」。
> English: [stardock-package.en.md](stardock-package.en.md)

`.stardock` 是星坞 StarDock 的应用包格式：一个 ZIP 压缩包，根目录
放 `manifest.json`，其余为 HTML 整站文件。星坞识别后在导入前显示
图标、名称、版本与权限清单，用户确认后才导入。

## 结构

```
my-app.stardock (ZIP)
├── manifest.json      # 必填，根目录
├── index.html         # 入口（manifest.entry 指定）
├── icon.png           # 图标（manifest.icon 指定，建议 512×512 PNG）
└── ...                # css/js/图片等整站文件
```

## manifest.json 字段

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `formatVersion` | 整数 | 是 | 格式版本，当前 `1` |
| `id` | 字符串 | 否 | 反域名唯一标识，如 `com.example.myapp` |
| `name` | 字符串 | 是 | 应用名称（≤ 60 字符） |
| `version` | 字符串 | 否 | 应用版本，如 `1.0.0` |
| `author` | 字符串 | 建议 | 作者名，防冒充与版权归属 |
| `description` | 字符串 | 否 | 一句话介绍 |
| `icon` | 字符串 | 否 | 包内相对路径，如 `icon.png`（PNG，≤ 1 MB） |
| `entry` | 字符串 | 否 | 入口 HTML 相对路径，默认 `index.html` |
| `permissions` | 字符串数组 | 否 | 权限声明，见下；未声明默认拒绝 |
| `lan` | 对象 | 否 | 联机标记，见下 |
| `minAppVersion` | 字符串 | 否 | 最低星坞版本，如 `3.7` |
| `themeColor` | 字符串 | 否 | `#RRGGBB` 主题色 |
| `homepage` | 字符串 | 否 | 主页 URL |
| `license` | 字符串 | 否 | 包内容许可证，如 `MIT` |
| `sha256` | 字符串 | 否 | 内容哈希（防篡改校验，可选） |
| `signature` | 字符串 | 否 | 作者签名（可选，防冒充） |

### permissions 枚举

`network`（联网）· `lan`（局域网联机）· `storage`（本地存储）·
`camera`（相机）· `microphone`（麦克风）· `location`（定位）·
`clipboard`（剪贴板）· `downloads`（下载文件）·
`notifications`（通知）

**未声明 = 默认拒绝**：运行时页面请求未声明权限会被拦截并提示。
未知权限字符串忽略并在导入确认中标注。

### lan 联机标记

```json
"lan": { "supported": true, "required": false, "protocol": 1 }
```

`supported` 支持联机；`required` 必须联机才能用；`protocol`
为星坞 LAN 协议版本（见 [lan-protocol.md](lan-protocol.md)）。
配置列表对 `supported` 的包显示联机徽标。

## 示例

```json
{
  "formatVersion": 1,
  "id": "com.example.hello",
  "name": "你好星坞",
  "version": "1.0.0",
  "author": "example",
  "description": "第一个 .stardock 示例包",
  "icon": "icon.png",
  "entry": "index.html",
  "permissions": ["lan", "storage"],
  "lan": { "supported": true, "required": false, "protocol": 1 },
  "minAppVersion": "3.7",
  "themeColor": "#0B2A4A",
  "license": "MIT"
}
```

可运行示例：[examples/stardock-hello](../examples/stardock-hello)，
打包工具：[tools/pack-stardock](../tools/pack-stardock)。

## 校验与兼容

- `formatVersion` 高于宿主支持版本：拒绝导入，提示升级星坞。
- 缺 `name`、manifest 非法 JSON、entry 不存在：拒绝导入并说明原因。
- 未知字段忽略（向前兼容）。
- **无 manifest 的普通 ZIP 照常导入**，不弹权限确认（旧行为不变）。
- `minAppVersion` 高于当前星坞：警告并允许用户取消。

## 安全

- 路径穿越（`../`、绝对路径、符号链接）一律拒绝。
- 解压总量与文件数上限沿用宿主 ZIP 导入限额；图标 ≤ 1 MB。
- 权限确认不可绕过：确认弹窗显示全部声明权限，拒绝即取消导入
  并清理临时文件。
- 包内容在独立配置（单独存储）中运行，与其他配置隔离。
