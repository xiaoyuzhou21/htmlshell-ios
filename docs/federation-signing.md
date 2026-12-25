# 联邦签名与验签分级

© 2026 xiaoyuzhou21 / 星坞 StarDock。个人自用免费（PolyForm
Noncommercial 1.0.0），商业使用须书面授权。

官方 `catalog.json` 与安全标记 `marks.json`（精选库
stardock-games）用 Ed25519 签名；第三方源可自助签名。签名对象
为规范化 JSON（递归键排序、排除 `signature` 本身），格式
`signature: {alg:"Ed25519", publicKey(SPKI base64), value, signedAt}`。
协议背景见 [flagship-federation.md](flagship-federation.md) §4.4–4.5。

## 官方信任锚

- 公钥登记：精选库 `keys/official.pub.json`（公钥入仓可公开）。
- 客户端内置同一公钥：三端精选页 `OFFICIAL_PUBLIC_KEY` 常量
  （`ios/www/catalog.html`、`android/app/src/main/assets/catalog.html`、
  `desktop/renderer/catalog.html`，自测保证三端一致：
  `desktop/test/federation-sign-test.js`）。
- **私钥由作者本人保管生成，绝不入仓、绝不经代理生成保管、
  绝不明文出现在聊天/日志。** 保管流程与 CI Secrets 签名方案
  见精选库 `docs/official-signing.md`（密钥仪式脚本
  `tools/official-keygen.mjs` 拒绝把私钥写进 git 仓库）。

当前状态（2026-12-26）：登记为 `pending-custody`，客户端常量
为空——官方目录/标记尚未签名，处于过渡期（下表警告放行档）。
作者完成密钥仪式、提交公钥、配置 GitHub Secret 后，CI 自动给
catalog/marks 签名；公钥填入客户端常量随下一版发布后，官方
文件进入强制验签档。旧版客户端对已签名目录仍可经 TOFU 路径
验签，不会中断。

## 验签分级（客户端已实现，三端同形）

### 官方 catalog / marks

| 状态 | 条件 | 处置 |
|---|---|---|
| `verified` | 签名有效且公钥与内置一致 | ✅ 正常，徽标「🔒 官方签名已验证」 |
| `verified-unpinned` | 过渡期签名有效、公钥未钉扎 | ⚠️ 放行，徽标如实标注未钉扎 |
| `unsigned-transition` | 过渡期未签名 | ⚠️ 放行，徽标/来源行警告「未签名（过渡期）」；包 sha256 仍逐件校验 |
| `unsupported` | 设备不支持 Ed25519 验签 | ⚠️ 放行并如实标注，不假装已验证 |
| `invalid` | 签名存在但验签失败（篡改） | ⛔ **强制拦截**：目录不可导入；marks 不采信（试下一镜像，只用曾通过校验的缓存） |
| `mismatch` | 签名公钥与内置官方公钥不一致 | ⛔ **强制拦截**（同上） |
| `unsigned-enforced` | 已内置公钥但文件未签名 | ⛔ **强制拦截**（防降级冒充） |

marks 被拦截时不采信其中的 reviewed/revoked，避免篡改者伪造
审核推荐或抹掉撤销记录；来源行明示「安全标记校验失败，未采信」。

### 第三方源

| 状态 | 处置 |
|---|---|
| 签名有效且与首次订阅钉扎公钥一致 | 🔒 身份已验证（只证明同一托管者，不代表内容安全） |
| 签名无效 | ⛔ 不能订阅、不能导入 |
| 公钥与钉扎不一致 | ⚠️ 强提示，用户确认后才可导入 |
| 未签名 | ⚠️ 可订阅，预览明示「无法确认托管者身份」 |
| 设备不支持验签 | ⚠️ 如实标注 |
| 被 marks 标记 revoked | ⛔ 不能订阅/导入，附理由与证据链接 |
| 被 marks 标记 reviewed | ✅ 官方审核推荐徽标（审核流程见精选库 `docs/source-review.md`；首个示范源已列入） |

原则不变：未审核不等于危险，审核推荐不等于保证安全；强制拦截
只针对可证明的篡改/冒充/降级，不针对未审核本身。
