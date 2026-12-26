# 星坞 StarDock 快速上手（5 分钟）

> 简体中文（默认）· [项目主页](https://github.com/xiaoyuzhou21/htmlshell-ios) · [常见问题](faq.md) · [自签指南](signing-guide.zh-CN.md) · [电脑版说明](desktop-guide.zh-CN.md)
>
> *English summary: Install StarDock, import an `.html` or a whole-site `.zip` inside the app, and it just runs — offline, no repackaging. iOS needs self-signing, Android is experimental, desktop builds are unsigned. Then try multi-profiles, suspend/resume, and experimental LAN rooms.*

星坞默认是空的：装好之后，把你的 HTML 导入进来就能跑。下面按平台走，装好后三平台操作基本一致。当前版本：iOS 3.23.0 / Android 1.21.0 / 电脑版 1.15.0（Release `v3.23.0`）。

**先准备一个练手文件**（没有现成 HTML 也能试）：新建文本文件 `hello.html`，粘贴下面内容保存，传到手机/电脑上：

```html
<!doctype html>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>你好，星坞</title>
<style>body{font-family:system-ui;display:grid;place-items:center;height:100vh;margin:0;background:#0b2a4a;color:#fff}</style>
<h1>⭐ 你好，星坞</h1>
<button onclick="localStorage.n=(+localStorage.n||0)+1;this.textContent='点过 '+localStorage.n+' 次（退出重进还在）'">点我</button>
```

---

## 一、iOS（iPhone / iPad，iOS 15+）

> iOS 版是未签名 IPA，需要自签。已有证书约 2 分钟；只有免费 Apple ID 首次配置稍久，之后自动续签。

1. **打开[安装页](https://xiaoyuzhou21.github.io/htmlshell-ios/)**，按你的情况选：
   - 已有 `.p12` 证书 → 用 Feather / KSign（或你已在用的签名工具）导入证书，添加自签源或直接导入 IPA 签名安装。
   - 只有免费 Apple ID → 先装 SideStore（首次需电脑配对），再在 SideStore 里添加星坞自签源安装。
   - 自签源地址：`https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json`
2. **首次打开前**：「设置 → 通用 → VPN 与设备管理」信任开发者；iOS 16+ 开「设置 → 隐私与安全性 → 开发者模式」并重启。
3. **打开星坞 → 导入**：选刚才的 `hello.html`（或任意 `.html` / 整站 `.zip` / 文件夹 / 链接 / 粘贴代码），页面直接打开。点几下按钮，退出再进，计数还在——数据已存在本地。
4. **认悬窗**：液态玻璃悬窗是原生按键（返回 / 前进 / 刷新 / 主页 / 导入 / 多开 / 设置），可拖动换边；嫌挡内容就切自动隐藏或完全隐藏。

卡住了看[自签指南](signing-guide.zh-CN.md)与 [FAQ 自签一节](faq.md#三自签常见问题ios)。不想自签可先用 [PWA 轻量版](https://xiaoyuzhou21.github.io/htmlshell-ios/pwa/) 体验导入（ZIP 整站与联机需原生版）。

## 二、Android（Android 9+，实验版）

> ⚠️ 实验版：仅经模拟器轻度验证（及少量真机反馈），可能存在潜在问题。欢迎真机测试反馈。

1. **下载 APK**：[安装页](https://xiaoyuzhou21.github.io/htmlshell-ios/) 或 [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases) 下载最新 APK（正式签名），直接安装（系统询问时允许「安装未知应用」；旧 debug 签名版需卸载重装一次）。
2. **首次打开**：看到引导页与实验版横幅即正常；界面语言跟随系统（中文默认，其他语言回退中文）。
3. **导入**：点导入，选 `hello.html` 或整站 `.zip`（中文文件名、index.html 在子目录均可），或粘贴代码 / 链接导入；也可以从其他 App 把 `.html` / `.zip` 分享进星坞（分享/打开导入默认新建配置，不覆盖当前配置）。装好后还可在 App 内「星坞精选」精选库一键导入现成内容，配置可加主屏幕快捷方式直达。
4. **试多开**：新建第二个配置，导入另一个站点，来回切换确认站点与 localStorage 互不串。

出问题请按 [testing-android.md](testing-android.md) 记录机型 / Android 版本 / 步骤，提「Android 测试反馈」Issue。

## 三、电脑版（macOS DMG / Windows EXE）

> 安装包未签名，首次打开需手动放行一次（每个新版本可能再弹一次）。只从官方 Releases 下载。

1. **下载**：[Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases) 选 macOS DMG，或 Windows EXE（安装版/便携版）。
2. **放行打开**：
   - macOS：DMG 里把星坞拖进「应用程序」→ 双击被拦截点「完成」→「系统设置 → 隐私与安全性 → 仍要打开」。
   - Windows：SmartScreen 点「更多信息 → 仍要运行」（核对应用名，发布者「未知发布者」为未签名正常现象）。
3. **导入运行**：导入单个 `.html` / 整站 `.zip` / 文件夹，与手机端一致：多开隔离、挂起预览、中文默认双语。
4. **开发者小灶**：模拟手机界面（灵动岛/刘海/挖孔、多尺寸并排、横竖屏）、文件变化自动刷新、控制台、截图导出——在电脑上调好再同步真机验收（模拟只是预览，手感与性能以真机为准）。

细节与排障见[电脑版说明](desktop-guide.zh-CN.md)。

---

## 四、装好后 3 分钟玩转核心功能（三平台通用）

1. **导入整站**：把一个带 css/js/图片的站点打成 ZIP（`index.html` 在根或子目录均可）导入，相对路径全解析，离线可跑。
2. **多开**：新建配置 = 一个独立坞位，文件与数据完全隔离。给不同工具/账号/存档各开一个，来回切换互不串。
3. **挂起 / 恢复**：离开页面选「挂起」，主页出现快照预览卡片，点一下原样恢复；选「退出」则落盘关闭，下次从站点首页进。数据都不会丢。
4. **屏幕适配**：设置里选安全区 / 全屏沉浸 / 全屏+状态栏，灵动岛/刘海/挖孔自动避让；四边边距可微调，按配置保存。
5. **局域网联机（试验性）**：两台设备连同一 Wi-Fi，一台建房（显示 4 位配对码），另一台加入，打开示例 `examples/lan-party.html` 试聊天/同步画板/点击竞速。⚠️ LAN v2 加密分级（扫码已验证/手动码未验证/旧端明文标注），只在可信 Wi-Fi 用，勿传敏感数据；房主退出房间解散。

## 五、下一步

- 常见问题与排障：[faq.md](faq.md)
- 和其他方案的区别：[comparison.md](comparison.md)
- 页面作者兼容性（哪些 API 可用/需降级）：[compatibility.zh-CN.md](compatibility.zh-CN.md)
- 联机协议与 JS API：[lan-protocol.md](lan-protocol.md)
- 反馈与社区规范（公开投稿通道已关闭，精选仅官方渠道发布）：[community.md](community.md)
- 更新：覆盖安装保留数据；iOS 添加自签源自动提示，Android 可用 Obtainium 跟踪 Release。
