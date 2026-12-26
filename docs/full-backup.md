# 星坞完整备份格式（stardock-full-backup v1）

当前版本：iOS 3.19.0 / Android 1.17.0 / 电脑版 1.11.0（Release `v3.19.0`）

完整备份把一个配置的全部数据打成一个可移植 ZIP 包，可在
iOS / Android / 桌面 / PWA 之间导出、导入恢复。旧版导出只含
站点文件并如实标注 `storageExported=false`；完整备份补齐
Web 存储，包内含登录数据，**请妥善保管，不要随意分享**。

## 包结构

```
<名称>.sdbackup.zip
├── backup.json          清单（见下）
├── www/                 站点文件（入口 profile.entry，默认 index.html）
├── data/storage.json    localStorage + IndexedDB 转储
└── data/cookies.json    Cookie 数组
```

## backup.json 清单

```json
{
  "format": "stardock-full-backup",
  "formatVersion": 1,
  "exportedAt": 1766700000000,
  "sourcePlatform": "ios | android | desktop | pwa",
  "appVersion": "3.19.0",
  "profile": {
    "id": "原配置 id（恢复时新建配置，不复用）",
    "name": "应用名",
    "entry": "index.html",
    "source": "导入来源",
    "createdAt": 0, "updatedAt": 0,
    "permissions": ["storage"],
    "declared": null, "granted": null, "undeclared": false,
    "manifestId": null
  },
  "contents": {
    "siteFiles": 12, "siteBytes": 34567,
    "localStorageEntries": 3,
    "indexedDBDatabases": 1, "indexedDBRecords": 42,
    "cookies": 2,
    "indexedDBEnumeration": "databases() | known-list | unavailable"
  },
  "completeness": {
    "site": true, "localStorage": true, "indexedDB": true,
    "cookies": true, "config": true
  },
  "notes": ["平台边界说明，如实标注不完整项"]
}
```

`completeness` 逐项如实标注：某项为 `false` 时以 `notes`
说明原因，不假装全量。

## data/storage.json

由共享核心 `api/backup-core.js`（四端同一份，同步工具分发）
在页面源内采集：

```json
{
  "origin": "app://p-xxxxxxxx",
  "localStorage": [["key", "value"]],
  "indexedDB": [{
    "name": "game-db", "version": 3,
    "stores": [{
      "name": "saves", "keyPath": "id", "autoIncrement": false,
      "indexes": [{"name": "byScore", "keyPath": "score",
                   "unique": false, "multiEntry": false}],
      "records": [{"key": 1, "value": {"id": 1, "score": 99}}]
    }]
  }],
  "cookies": [],
  "enumeration": "databases()"
}
```

IndexedDB 值是结构化克隆子集的可移植 JSON 编码：普通
JSON 值原样；`Date`/`RegExp`/`ArrayBuffer`/TypedArray/`Blob`/
`Map`/`Set`/`BigInt`/`NaN`/`Infinity`/`undefined` 用
`{"$sd": "类型", ...}` 标记编码（二进制 base64）。自带 `$sd`
键的普通对象转义为 `{"$sd":"object","v":{...}}`，不混淆。
循环引用与函数等不可克隆值编码为标记，恢复时为 `undefined`
（与结构化克隆拒绝循环的语义差异在此明示）。

数据库枚举依赖 `indexedDB.databases()`；不支持的引擎只能
导出已知库名清单，`enumeration` 如实标注。

## data/cookies.json

```json
[{"name": "sid", "value": "...", "domain": "p-xxxxxxxx",
  "path": "/", "secure": true, "httpOnly": true,
  "expires": 1893456000000, "sameSite": "Lax", "source": "native"}]
```

`expires` 为毫秒时间戳，缺失为会话 Cookie。

## 各端采集/恢复与诚实边界

| 端 | 采集 | Cookie | 边界 |
|---|---|---|---|
| 桌面 | 隐藏窗口同 partition 同源空白页跑 backup-core | Electron session 全量（含 HttpOnly） | 无 |
| iOS | 离屏 WKWebView（配置独立 WKWebsiteDataStore）同源采集 | WKHTTPCookieStore 全量（含 HttpOnly） | iOS 16 及以下非当前配置无法单独采集，须切换到该配置（明示失败，不假装） |
| Android | 当前配置 WebView 源内采集（每配置独立数据目录，进程内只能访问当前配置） | CookieManager 按站点源采集 | 非当前配置须先切换并打开站点；第三方域 Cookie 与 HttpOnly 属性无法完整枚举，`completeness.cookies=false` |
| PWA | 外壳源 localStorage/IndexedDB 全量 + 全部已存页面 | 仅 `document.cookie` 可见部分 | HttpOnly 读不到，`completeness.cookies=false`；恢复时 HttpOnly 跳过并计数 |

恢复语义：新建配置（桌面/PWA）或导入目标配置（移动端，
导入前确认），站点文件换入后在页面源内恢复
localStorage（先清空）与 IndexedDB（删库重建含索引），
Cookie 由原生层设置（PWA 只能写非 HttpOnly）。恢复前
均弹确认并展示来源平台与条目计数；只恢复可信备份——
备份包等同登录凭据。

安全：解包拒绝路径穿越、符号链接条目与超限包（站点
≤9000 文件/1GiB，存储转储 ≤256MB）；导入不静默执行，
确认不可绕过。

## 命令行工具

```bash
# 打包（站点目录 + 可选存储/Cookie JSON）
python3 tools/full-backup.py pack <站点目录> -o app.sdbackup.zip \
  --name 应用名 --storage storage.json --cookies cookies.json
# 校验清单与结构
python3 tools/full-backup.py verify app.sdbackup.zip
# 解包到目录（www/ + data/ + backup.json）
python3 tools/full-backup.py unpack app.sdbackup.zip -o out/
```

## 往返测试

- `desktop/test/full-backup-test.js`：值编解码、内存
  IndexedDB/localStorage 转储/恢复、打包/解包往返。
- `android/tests/ProfileSnapshotsTest.java`：完整备份
  打包/窥视/解包往返（含 pending-restore 落盘）。
- `tools/test-full-backup.py`：CLI 打包/校验/解包往返。

真机往返（四端互导、登录态恢复）待实测回传，自动化往返
通过不等于真机已确认。

## English summary

Full backup (`stardock-full-backup` v1) is a portable ZIP with
`backup.json` manifest, `www/` site files, `data/storage.json`
(localStorage + IndexedDB dump via shared `api/backup-core.js`)
and `data/cookies.json`. Export/import works across iOS,
Android, desktop and PWA with per-platform honest completeness
flags (Android cookie enumeration and PWA HttpOnly limits are
labelled, not hidden). Backups contain login data — store them
like credentials.
