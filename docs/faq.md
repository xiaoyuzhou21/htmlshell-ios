# 星坞 StarDock 常见问题（FAQ）

> 简体中文（默认）· [项目主页](https://github.com/xiaoyuzhou21/htmlshell-ios) · [快速上手](quickstart.md) · [自签指南](signing-guide.zh-CN.md) · [电脑版说明](desktop-guide.zh-CN.md)
>
> *English summary: StarDock is an empty HTML shell for iOS / Android / desktop. You import your own `.html` / `.zip` inside the app — no computer, no repackaging. iOS ships as an unsigned IPA (sign it yourself); Android is experimental; LAN multiplayer is experimental with LAN v2 tiered encryption (QR verified / manual-code unverified / old-peer labelled plaintext). Personal, non-commercial use is free; commercial use needs the author's written permission (see the repo `LICENSE`).*

当前版本：iOS 3.14.1 / Android 1.12.1 / 电脑版 1.6.0（Release `v3.14.1`）（以 [Releases](https://github.com/xiaoyuzhou21/htmlshell-ios/releases) 页最新版为准）。最省事的入口是[安装页](https://xiaoyuzhou21.github.io/htmlshell-ios/)：一键添加自签源、下载 Android / 电脑版、打开 PWA 轻量版。

---

## 一、它是什么 / 不是什么

### 星坞是干什么的？

给你的 HTML 在手机（和电脑）上一个停靠的坞。星坞默认是**空的**，不预装任何网页；你在 App 内导入单个 `.html`，或整站 `.zip`（含 css / js / 图片），全解析直接打开。相对路径、localStorage、cookie、fetch、媒体播放等整站按原样跑。

### 它和浏览器有什么区别？

浏览器是为「上网」设计的；星坞是为「在设备上运行你自己的本地 HTML」设计的：文件存在 App 内、离线可用、每个多开配置单独存储、液态玻璃悬窗提供原生按键（返回 / 前进 / 刷新 / 主页 / 导入 / 多开 / 设置），还有屏幕适配与局域网联机。它不是通用浏览器，不做书签同步、广告拦截这类浏览器功能。

### 它和 Capacitor / Pake 这类打包工具有什么区别？

一句话：**星坞不用打包**。Capacitor / Pake 是开发者在电脑上把网页构建成一个个独立 App；星坞是一个现成的空壳，你在手机上导入 HTML 就能跑，换内容不用重新构建、重新签名。详细对比见 [comparison.md](comparison.md)。

### 需要联网吗？要注册账号吗？

不需要账号。导入本地文件后离线可运行；只有你导入的页面自己要访问网络（如调远程 API）时才需要联网。局域网联机只在同一 Wi-Fi 内通信，不经任何云服务器。

---

## 二、安装

### iOS 怎么装？为什么没有 App Store 版？

iOS 版是**未签名 IPA**，需要你用自己的证书或免费 Apple ID 自签安装。原因：iOS 只允许安装带签名的 App，而签名绑定签名者自己的证书/账号，无法随项目一起分发；项目目前也没有付费的 Apple 开发者账号上架 App Store。

三条路线（详见[自签指南](signing-guide.zh-CN.md)）：

| 你的情况 | 路线 |
| --- | --- |
| 已有 `.p12` + `.mobileprovision` 证书 | Feather / KSign 手机端直接签（跟证书走，通常最长 1 年） |
| 只有免费 Apple ID | SideStore（首次需电脑配对，之后自动续签；7 天一续，同时最多 3 个自签 App） |
| 已有在用的签名工具（如全能签） | 直接导入 IPA 签名安装 |

也可以添加自签源，发新版自动提示更新（SideStore / AltStore / Feather / KSign 均可）：

```
https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/apps.json
```

国内镜像备用：`https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json`

> 本项目不提供、不出售任何证书，也不与任何证书卖家合作。**不要把 `.p12` 文件和密码发给任何人**，本项目也不会向你索要证书、密码或令牌。

### 不想自签，有别的办法吗？

有 [PWA 轻量版](https://xiaoyuzhou21.github.io/htmlshell-ios/pwa/)：浏览器打开即可导入 HTML、粘贴代码、本地保存、离线可用。限制：ZIP 整站与局域网联机需要原生版。

### Android 怎么装？「实验版」是什么意思？

到 Releases 下载 APK 直接安装（Android 9+）。**实验版 = 仅经模拟器轻度验证（及少量真机反馈），可能存在潜在问题。** 功能与 iOS 版对齐，但真机覆盖不足，诚邀社区按 [testing-android.md](testing-android.md) 清单测试并反馈机型 / Android 版本 / 出问题步骤。当前 APK 为正式签名（自 Android 1.8.1 起）；旧 debug 签名版需卸载重装一次（数据不保留），此后覆盖升级保数据。

### 电脑版怎么装？为什么系统警告「无法验证开发者」？

macOS（DMG）与 Windows（EXE 安装版/便携版）均**未签名**——项目没有 Apple Developer ID 与 Windows 代码签名证书，首次打开被系统拦截是未签名软件的正常现象，不等于文件有毒。但正因为无法靠签名验明正身，**只从官方 Releases 下载**，再按[电脑版说明](desktop-guide.zh-CN.md)放行：

- macOS：拖进「应用程序」→ 双击被拦截后点「完成」→「系统设置 → 隐私与安全性 → 仍要打开」。
- Windows：SmartScreen 点「更多信息 → 仍要运行」（核对应用名一致、发布者为「未知发布者」）。

每个新版本首次运行都可能再弹一次，重复放行即可。

### 系统要求？

| 平台 | 要求 |
| --- | --- |
| iOS | iOS 15+ |
| Android | Android 9+（API 28+），实验版 |
| macOS | macOS 11+（Apple Silicon，以 Release 说明为准） |
| Windows | Windows 10+ 64 位 |

---

## 三、自签常见问题（iOS）

### 7 天后 App 打不开了？

免费 Apple ID 签名 7 天到期（Apple 规定，与工具无关）。打开 SideStore / AltStore 刷新续签即可；过期太久可能需重装，数据通常保留。想省心可走证书路线（有效期跟证书走）。

### 提示「未受信任的开发者」/ 需要开发者模式？

- 「设置 → 通用 → VPN 与设备管理」信任对应开发者。
- iOS 16+ 还需「设置 → 隐私与安全性 → 开发者模式」开启并重启。

### 签名失败 / 描述文件不匹配 / 无法验证完整性？

多半是 `.p12` 与 `.mobileprovision` 不是一对、描述文件不含本机 UDID、证书被吊销（掉签），或 IPA 下载损坏。确认三件套来自同一来源、UDID 正确，重新下载 IPA 再试。换新证书覆盖安装一般保留数据；但**换 Bundle ID 会变成新 App，数据不互通**。

### 免费 ID 装不上第 4 个自签 App？

Apple 限制同时最多 3 个。删掉不用的，或用 LiveContainer，或改走证书路线。注意 AltStore PAL（欧盟替代应用市场）不能导入任意 IPA，不适用于本项目。

---

## 四、导入与运行

### 能导入什么？怎么导入？

- 单个 `.html` / `.htm`
- 整站 `.zip`（含 css / js / 图片），自动找 `index.html`（在子目录里也能找）
- 文件夹（iOS / 电脑版）
- 链接导入、剪贴板、粘贴代码
- 从其他 App 分享 / 打开 `.html` 或 `.zip` 进星坞

支持中文（GBK）文件名；有路径穿越防护；导入失败不破坏原有站点（staging + 回滚），换个包重试即可。

### 导入后页面空白 / 资源加载不出来？

按顺序排查：

1. ZIP 里有没有 `index.html`？资源是不是相对路径（`./style.css`）？写死本机绝对路径（`file:///Users/...`）或以 `/` 开头的根路径在本地包里容易出问题，改相对路径。
2. 页面是否依赖远程 CDN / 接口？离线或对方不给 CORS 头时 fetch 会失败——这是对方服务器的跨域策略，星坞不绕过 CORS。
3. 用了 Service Worker / 通知 / 振动 / WebGPU 等能力？本地包内多半不可用或需降级，见[兼容性清单](compatibility.zh-CN.md)。
4. 视频格式：双端通吃选 MP4（H.264+AAC）；WebM 在 iOS 支持有限，HLS 在 Android 需 hls.js。

仍不行请提 Issue：平台 / 系统版本 / App 版本 / 文件结构 / 报错截图，尽量附「设置 → 自检日志」截图。

### 我的数据存在哪？退出会丢吗？

文件与网页数据（localStorage、cookie、IndexedDB 等）存在 App 自己的沙盒里，按多开配置隔离。返回 / 主页退出**不丢数据**：退出、切配置、切后台前会落盘，重新打开恢复。卸载 App 会删掉其数据，重要内容请自行备份源文件。

### 页面里的相机 / 麦克风 / 定位能用吗？

有权限弹窗与授权流程（iOS 本地包的 getUserMedia 等个别能力取决于引擎策略，建议真机验证；Android 定位首次授权后可能需重试一次）。细节与降级建议见[兼容性清单](compatibility.zh-CN.md)。

---

## 五、多开与挂起

### 多开是什么？和克隆 App 一样吗？

不一样。多开是**一个 App 内**新建 / 切换 / 重命名 / 删除多个配置，每个配置的文件与网页数据完全隔离、互不串——相当于多个互不干扰的「坞位」，不用在桌面上装一排克隆 App。适合：同一工具开多个账号/数据集、多个小游戏存档分开、开发版与正式版并存。

### 挂起和退出有什么区别？

离开页面时可选：

- **挂起**：保留页面确切状态，主页出现带快照预览的挂起卡片，点一下原样恢复（杀进程后仍在）。
- **退出**：落盘后关闭页面，下次从站点首页重新打开（localStorage / cookie / 配置都保留）。

主页挂起预览区可展开/收起；冷启动先落主页（不自动跳回上次页面），热恢复保持页面，主页有「继续上次页面」入口。

### 悬窗挡内容怎么办？

液态玻璃悬窗有自动隐藏 / 常显 / 完全隐藏三模式，可拖动换边并记住位置，不挡内容；全屏沉浸模式下悬窗会淡出。屏幕适配方面：灵动岛/刘海/挖孔自动避让，安全区 / 全屏沉浸 / 全屏+状态栏三模式可自由选择，四边边距可微调（实时预览、按配置独立保存）。

---

## 六、局域网联机（试验性）

### 联机怎么玩？

同一 Wi-Fi 下建房 / 加入（4 位配对码），多设备同步状态、联机小游戏消息通道。手机与电脑版可互建房、互加入。页面侧用 `window.StarDockLAN` API（send / broadcast / onMessage / peers / state），示例见仓库 `examples/lan-party.html`，协议见 [lan-protocol.md](lan-protocol.md)。建房/加入由 App 原生界面完成，页面只负责连上之后玩什么。

### 安全吗？能跨网联机吗？

⚠️ **试验性功能，LAN v2 加密分级**：扫码加入加密已验证、手动 4 位码加密未验证（防被动窃听、防不了主动中间人）、旧端明文互通并标注；房主可开「仅加密」。只在你信任的家庭/个人 Wi-Fi 上用，**不要在公共 Wi-Fi 传敏感数据**。不能跨网（不暴露公网、不经云服务器）；房主退出房间即解散，重新建房生成新配对码。配对码只证明「你能看到房主屏幕」，不要发给不在场的人。

### 搜不到房间？

按顺序排查：① 两台设备是否真的同一 Wi-Fi（别一个连访客网络、一个连主网络；关掉 VPN/代理）；② 房主是否还停留在房间界面（切后台/锁屏会注销宣告）；③ 路由器是否开了 AP 隔离/客户端隔离；④ 电脑防火墙是否放行（只放行专用/家庭网络，不要整体关防火墙）；⑤ iOS 检查「设置 → 隐私与安全性 → 本地网络」权限。配对码输错多次会冷却或刷新，以房主屏幕当前显示为准。

---

## 七、更新

### 怎么更新？更新会丢数据吗？

- iOS：添加自签源后在签名工具里更新；或下载新 IPA 重新签名覆盖安装。
- Android：下载新 APK 覆盖安装；也可用 Obtainium 跟踪本仓库 Release 自动更新。
- 电脑版：下载新 DMG/EXE 覆盖/替换（未签名警告每个新版本可能再弹一次）。

覆盖安装（Bundle / 包名不变）保留原有配置与数据。例外：换 Bundle ID、换签名身份（如 Android 未来切正式签名）可能无法覆盖，Release 说明会提前醒目提示。

### 在哪看更新内容？

[CHANGELOG.md](../CHANGELOG.md) 与每个 Release 的说明。发新版后自签源（apps.json）由 CI 自动更新。

---

## 八、许可与商用授权

### 可以免费使用吗？可以商用吗？

**个人非商业使用免费。商业使用需要事先取得作者的书面授权**——包括但不限于：把星坞（或其修改版）打包进收费产品/服务、预装到出售的设备、用于公司内部经营性部署并对外提供服务、以星坞名义招揽客户等。拿不准算不算商用，先问再用。

申请方式：在仓库提「商业授权申请」Issue（只写用途概况，**不要在公开 Issue 里写价格、合同、个人信息**），作者会回复后续私下沟通方式。详见 [community.md](community.md)。

> 许可的法律文本以仓库根目录 `LICENSE` 当前版本为准；本 FAQ 是通俗说明，不替代许可证原文。此前已按旧许可证发布的副本，其权利义务按当时许可证处理，不追溯撤销。

*EN: Free for personal, non-commercial use. Commercial use requires the author's prior written permission — open a "Commercial license" issue with a brief description of your use case (no pricing/contracts/personal data in public). The `LICENSE` file in the repo is the authoritative text.*

### 我导入的 HTML 内容版权归谁？

归你或原作者。星坞只是运行容器，不主张你导入内容的任何权利；同理，请只导入你有权使用的内容，侵权内容与项目无关。

### 可以改源码 / 二次分发吗？

在许可证允许的非商业范围内可以；分发修改版请保留版权与许可证声明、注明修改，并不得冒充官方版（名称、图标、更新源请与官方区分，避免用户混淆）。商用分发同样需要书面授权。

---

## 九、反馈与求助

### 出问题了去哪反馈？

[Issues](https://github.com/xiaoyuzhou21/htmlshell-ios/issues)，请用对应模板（Bug / 功能请求 / 联机问题 / Android 测试 / 商业授权），写明平台、系统版本、机型、App 版本、复现步骤，尽量附「设置 → 自检日志」截图。中英文均可。反馈闭环与示例投稿规范见 [community.md](community.md)。

### 安全漏洞怎么报？

不要公开贴利用细节。先看仓库 `SECURITY.md` 的说明私下报告；涉及证书/密码的，永远不要发到 Issue 里。

### 界面语言？

简体中文（默认）+ English，跟随系统语言；系统为其他语言时回退中文。
