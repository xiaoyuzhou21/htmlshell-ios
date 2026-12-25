# 星坞 StarDock 路线图

> 给你的 HTML，在手机上一个停靠的坞。
> 本页记录已交付、进行中与下一阶段候选。候选不等于承诺；标注「需拍板」的大件在维护者确认前不启动。
> English summary at the bottom. 更新日志见 [更新日志页](changelog-page.md) / [CHANGELOG.md](../CHANGELOG.md)。
> 当前版本：iOS 3.15.0 / Android 1.13.0 / 电脑版 1.7.0（Release `v3.15.0`）。

## 已完成：五版路线（2026-12-25）

| 版 | 主题 | 对应 Release | 平台版本 |
| --- | --- | --- | --- |
| 第一版 | 精致化 + 液态玻璃攻坚（渐变填充/镜面描边/弹性悬窗/深浅两套） | v3.3.0 | iOS 3.3 / Android 1.2.1 |
| 第二版 | 性能 + 兼容 + 挂起预览（包体 -70%、冷启动、玻璃分级降级、挂起快照卡片） | v3.4.0（+v3.4.1 挂起区展开/收起） | iOS 3.4.1 / Android 1.3.1 |
| 第三版 | 屏幕适配（灵动岛/刘海/挖孔避让、三显示模式、四边微调、折叠屏/平板初步） | v3.5.0 | iOS 3.5 / Android 1.4 |
| 第四版 | 局域网组网联机（试验性：同 Wi-Fi 建房/加入、4 位配对码、`window.StarDockLAN` API） | v3.6.0 | iOS 3.6 / Android 1.5 |
| 第五版 | 电脑版（Mac DMG + Windows EXE、手机界面模拟、文件监听刷新、与手机组网） | v3.7.0 | 电脑版 1.0（iOS/Android 不变） |

地基版本：v3.1.0 首个公开版（App 内导入 HTML/ZIP/文件夹、多开隔离存储、液态玻璃悬窗、中英双语）；v3.2.3 更名星坞 StarDock、返回/主页退出不丢数据、中文默认、新图标；v3.3.1 冷启动落主页 + 挂起/退出二选一。

## 已完成：分发与自检（零成本优先）

- **AltStore / SideStore 源**：仓库根 `apps.json`，Feather / KSign 同样可添加；发 Release 后 CI 自动更新版本与下载链接。国内镜像走 jsDelivr。
- **安装页（GitHub Pages）**：https://xiaoyuzhou21.github.io/htmlshell-ios/ —— 一键添加源、复制源地址、下载 Android/电脑版、PWA 入口。
- **PWA 轻量版**：免自签导入 HTML / 粘贴代码 / 本地保存 / 离线可用（ZIP 整站与联机需原生版）。
- **更新自检**：App 内检查新版本并提示（不自动下载安装，签名仍由用户完成）。
- **Obtainium**：Android 用户可直接跟踪本仓库 Release 更新。
- 渠道细节与待办见 [docs/distribution.md](distribution.md)。

> ⚠️ Android 版仍为实验版：仅经模拟器轻度验证（及少量真机反馈），邀请社区真机测试。iOS 为未签名 IPA，需自签；电脑版未签名/未公证。

## 进行中

- ~~**`.stardock` 包格式**~~ ✅ 已落地（清单/权限确认/官方精选加密包，见 `docs/stardock-package.md`）；后续为生态与工具打磨。
- **版权与许可加码**：已采用非商业许可（PolyForm Noncommercial）（个人使用免费，商业使用需联系维护者取得书面授权；属 source-available，非 OSI 开源）。已按 MIT 发布的历史副本不追溯撤销。同步项：LICENSE、README 徽章与许可证段、Issue 商业授权模板、包内版权声明。
- **真机验证补强**：Android 真机矩阵、折叠屏铰链避让实机验证、局域网跨品牌路由器兼容。

## 下一阶段候选（按优先级）

### P0 — 不做会留隐患
1. ~~Android 正式签名迁移~~ ✅ 已完成（v3.10.1 / Android 1.8.1 起正式签名，旧 debug 版卸载重装一次，此后覆盖升级保数据；keystore 须离线备份，见 distribution.md）。
2. **数据导出/备份** — 配置与站点数据一键导出/导入，为签名迁移和换机兜底。
3. **许可口径**（已落地）— PolyForm Noncommercial，README/LICENSE/Issue 模板已对齐。

### P1 — 体验补齐
4. `.stardock` 包导入/导出 + 清单校验 + 图标/名称呈现（承接进行中项）。
5. ~~局域网协议 v2~~ ✅ 已落地 LAN v2 加密分级 + 断线补发（v3.10.0 起，旧端明文标注）；后续候选：房主迁移（当前房主离开即散房，页面已明示）。
6. 导入体验：分享/打开/深链导入已落地且默认新建配置、主屏幕快捷方式已落地；后续候选：最近导入、导入失败原因人话化。
7. 电脑版：自动更新提示对齐手机端、窗口状态记忆、多窗口并排预览打磨。

### P2 — 生态与分发
8. 示例站/模板包（联机小游戏、工具类单页），配合 `.stardock` 一键装。
9. 分发渠道：IzzyOnDroid → F-Droid；Homebrew tap（Mac）；Scoop bucket（Windows）。
10. 开发者文档：`StarDockLAN` API 与屏幕适配 CSS 变量的独立参考页 + 最小示例集。

### P3 — 远期 / 需拍板大件
11. **App Store 上架**「需拍板」— Apple 开发者账号 $99/年，收入覆盖后再考虑；且空壳类 App 审核风险需先评估。
12. **电脑版签名/公证**「需拍板」— Apple 公证 + Windows 代码签名证书均需付费身份，当前靠安装说明绕过首次打开拦截。
13. **跨网联机（中继/打洞）**「需拍板」— 超出局域网范围需服务器与运维成本，与零成本定位冲突，默认不做。
14. **内容包/付费模板**「需拍板」— 涉及收费与分成，先有免费生态再谈。

## 不做清单（明确边界）

- 不预装网页内容：星坞默认是空的，内容由用户导入。
- 不索要用户证书、密码、令牌；签名永远在用户自己手里完成。
- 不做云端账号体系（除非维护者另行拍板）。
- 试验性功能（局域网）已落地 LAN v2 加密分级；旧端明文/手动码未验证的限制不淡化宣传。

---

## English summary

StarDock's five-version roadmap shipped on 2026-12-25: (1) liquid-glass polish, (2) performance/compatibility + suspended-page previews, (3) screen adaptation (Dynamic Island/notch, display modes, fine margins), (4) experimental LAN multiplayer, (5) desktop DMG/EXE with phone simulation. Distribution is zero-cost first: AltStore/SideStore source, GitHub Pages install page, PWA lite, in-app update check. Since then: the `.stardock` package format, LAN v2 tiered encryption, the in-app StarDock Curated library, release-signed Android APKs, home-screen profile shortcuts, and share imports creating a new profile by default have shipped; the license is source-available noncommercial (PolyForm Noncommercial; personal use free, commercial use by written permission; previously MIT-released copies are not retroactively revoked). Next candidates are prioritized above; items marked 需拍板 need the maintainer's decision before work starts.

