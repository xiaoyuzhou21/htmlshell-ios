# 星坞联机派对示例 · lan-party.html 使用说明

> ⚠️ **试验性功能**：局域网联机为试验性功能，仅同一 Wi-Fi 内可用，LAN v2 加密分级（扫码已验证/手动码未验证/旧端明文标注），请勿发送敏感信息。协议见 [`../docs/lan-protocol.md`](../docs/lan-protocol.md)，选型调研见 [`../research/调研报告.md`](../research/调研报告.md)。
>
> English summary at the bottom.

`lan-party.html` 是单文件三合一演示：**聊天 + 同步画板 + 点击竞速小游戏**。中文默认，右上角可切换 EN；液态玻璃风，自动适配深色模式。它通过 `window.StarDockLAN` JS API 收发消息，建房/加入/输配对码在星坞 App 原生界面完成，本页只负责玩。

## 双机导入

1. 把 `lan-party.html` 分别导入两台设备（iPhone / Android 均可，未来电脑版同理）：在星坞里导入该 HTML 文件，各自打开一次确认页面能正常显示。
2. 两台设备连**同一个 Wi-Fi**（避开访客网络；路由器开 AP/客户端隔离时搜不到房间）。
3. iPhone 首次联机会弹「本地网络」权限，请允许；误拒后去系统设置里为星坞打开本地网络权限。

## 建房 / 加入步骤

**主机（建房者）：**

1. 在星坞 App 的联机界面点「建房」，填写/确认房间名。
2. 屏幕上会出现 **4 位配对码**，把它告诉朋友（口头/当面，不要发到公开渠道）。
3. 保持星坞在前台，打开 `lan-party.html`，顶部状态应显示「已连接 · 你是主机」。

**加入者：**

1. 在星坞 App 的联机界面点「加入房间」，在列表里找到朋友的房间（显示房间名与主机名）。
2. 输入主机屏幕上的 4 位配对码，确认加入。输错会提示重输，连续输错会被主机限流冷却。
3. 打开 `lan-party.html`，顶部状态应显示「已连接 · 已加入房间」，成员列表里能看到双方。

## 玩法

- **💬 聊天**：输入文字点发送（或回车），房间内所有人实时收到；自己的消息靠右显示。
- **🎨 同步画板**：选颜色后在画板上涂画，笔迹实时同步到所有人屏幕（坐标归一化，不同屏幕尺寸自动适配）；「清空画板」会同步清空所有人。
- **⚡ 点击竞速**：任意一人点「开始比赛」，全员 3 秒倒计时后 10 秒内疯狂点大按钮；排行榜实时更新，结束时公布第一名。可反复再来一局。

## 没有联机 API 时

直接用浏览器打开、或在不支持联机的旧版 App 里打开时，页面顶部会明确提示「未检测到星坞局域网联机能力」，并进入**单机演示模式**：聊天、画板、竞速都能自己玩，但不会发给任何人。在 App 内但还没建房/加入时，也会有相应提示，操作只在本机显示。

## 常见问题

| 现象 | 处理 |
|---|---|
| 搜不到房间 | 确认同一 Wi-Fi、避开访客网络、关路由器 AP 隔离；iPhone 检查本地网络权限；主机确认已建房且 App 在前台 |
| 配对码不对 | 看主机屏幕上的 4 位数字重新输入（注意前导零）；连续输错会冷却，稍等或让主机重建房间换新码 |
| 玩到一半断开 | 主机锁屏/切后台/退出房间会导致房间解散，页面会提示；重新建房加入即可 |
| 消息/笔迹没同步 | 确认顶部状态为「已连接」且成员列表有对方；未连接时操作只在本机 |

## 给 HTML 作者的最小接入

```js
if (window.StarDockLAN && window.StarDockLAN.available) {
  window.StarDockLAN.onMessage(({data, from}) => { /* 处理对方消息 */ });
  window.StarDockLAN.broadcast({kind: "hello", text: "hi"});   // 广播
  // window.StarDockLAN.send(data, peerId);                     // 定向
  // window.StarDockLAN.peers();  window.StarDockLAN.state();   // 成员 / 状态
} else {
  /* 明确提示用户在星坞 App 内打开并建房/加入，不要静默失败 */
}
```

完整 API 与协议语义见 [`../docs/lan-protocol.md`](../docs/lan-protocol.md) §6。注意：对方发来的数据一律不可信，渲染时用 `textContent` 等安全方式，勿拼 `innerHTML`。

---

## English Summary

`lan-party.html` is a single-file 3-in-1 demo — **chat + shared canvas + 10-second click race** — Chinese by default with an EN toggle, liquid-glass styling, dark-mode aware. Import it into StarDock on two devices on the same Wi-Fi; the host creates a room in the native UI and shares the 4-digit pairing code, the joiner picks the room and types the code; then both open the page and play. Without `window.StarDockLAN` (e.g. opened in a plain browser) it shows a clear notice and runs in solo demo mode. Experimental, LAN-only, LAN v2 tiered encryption (old peers plaintext) — see [`../docs/lan-protocol.en.md`](../docs/lan-protocol.en.md).

---

## 示例库（6 精品 + 联机派对）

装上就有好内容：中文默认、液态玻璃风格、无外部依赖、离线可用。导入各目录 `index.html` 或同名 `.stardock` 包即可。

| 示例 | 类型 | 联机 |
|---|---|---|
| [折星合成](star-merge/) | 滑动合成小游戏 | — |
| [专注舱 · 番茄钟](focus-cabin/) | 番茄钟+任务+统计 | — |
| [折纸星空](origami-starfield/) | 粒子星空创意展示 | — |
| [星光抢答王](lan-quiz/) | 多人抢答 | ✅ 试验性 |
| [你画我猜](draw-guess/) | 房主权威+笔迹同步 | ✅ 试验性 |
| [同步节拍](sync-metronome/) | 时钟同步全员同拍 | ✅ 试验性 |
| [联机派对](lan-party.html) | 聊天+画板+点击竞速 | ✅ 试验性 |

联机示例需同一 Wi-Fi 建房/加入（扫码或 4 位配对码），LAN v2 加密分级，请勿发送敏感信息。许可随仓库 `LICENSE`（PolyForm Noncommercial，自用免费，商用需作者书面授权）。
