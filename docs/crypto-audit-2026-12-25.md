# 三端加密互验专项审计（2026-12-25）

> 📌 **历史快照（非当前状态）**：本文记录当时（2026-12-25 前后）的基线、调研与结论，其中版本 / 签名 / 加密口径均为当时状态，不代表当前；当前版本与口径以仓库根 `version.json`、README 与 `CHANGELOG.md` 为准。


起因：手写 AES-GCM 是高危动作，必须有标准测试向量三端互验，
验不过宁可先不上加密。

## 手写实现现状（审计前）

| 端 | LAN v2 | 精选包 | 原因 |
|---|---|---|---|
| iOS | 手写 CTR+GHASH（HSLAN.m） | 手写 GHASH 解密（HSPackageCrypto.m，**第二份**） | ObjC + Linux clang 交叉构建（ubuntu CI）：CryptoKit 是 Swift-only，CommonCrypto 无公开 GCM API（CCCryptorGCM* 为 SPI/私有）。AES 块本身走 CommonCrypto CCCrypt ECB（硬件 AES） |
| Android | JCA `AES/GCM/NoPadding` 标准库 | 手写流式 CTR+GHASH（PackageCrypto.GcmStream） | JCA Cipher 流式解密在部分 provider 全缓冲，500MB 包会整包驻留内存；手写保常数内存 |
| 桌面 | Node crypto 标准库 | Node crypto 标准库 | — |
| tools 打包 | — | cryptography / OpenSSL 标准库，纯 Python 手写兜底 | 无库环境兜底 |

数学构造审计结论：GHASH/CTR/tag/长度块均正确，无可伪造 tag
或恢复明文的构造错误。真问题在协议绑定与向量覆盖（下）。

## 发现与修复

1. **[P0 互通] iOS 首个 enc 帧 counter=0**，被桌面/安卓当重放
   丢弃（iOS 房主 welcome 对方收不到）。已修：三端 counter 自 1。
2. **[P1 规范] 安卓/iOS LAN nonce 随机**，与规范
   `docs/lan-protocol.md` 确定性 nonce（4 零字节‖counter BE64）
   冲突，生产路径复现不了固定向量。已修：三端统一确定性 nonce。
3. **[P1 认证绑定] counter 未认证**：改号重放帧验签照过，可
   抢先投递使合法帧全被判重放。已修：接收端校验
   nonce == 派生(counter)，改号在解密前拒绝。
4. **[P1 CI 假绿] 标准向量在 CI 大概率从未执行**：iOS workflow
   没装 libssl-dev，KAT 走 SKIP 且不失败；安卓/桌面测试零 CI。
   已修：装 libssl-dev、CI 中 SKIP 即 FAIL、新增
   `.github/workflows/crypto-vectors.yml`。
5. **[P2] iOS 两份手写 GCM** 已合并为 `ios/HSGCMCore.h` 一份
   核心，LAN 与包解密共用；禁止再加第二份。
6. **[P2] 桌面 LAN 未显式 authTagLength** 已钉死 16；
   安卓 PBKDF2 iterations 加 210000 下限、GcmStream nonce
   长度受控校验。

兼容说明：修复后接收端严格校验确定性 nonce，旧版（随机 nonce）
对端加密帧会被拒——推广前无存量用户，三端同升即可；明文/旧端
降级路径不变。

## 互验矩阵（同一向量文件三端执行）

向量：`docs/crypto-test-vectors.json`（NIST/McGrew AES-256-GCM
零向量、空明文、AAD 60B 原文 + 非整块/LAN 形/包块形参照向量）。
每例：seal 逐字节等于向量、open 还原、篡改 ct/tag、截断、
错 nonce/key/AAD 必须失败。

| 执行方 | 入口 | 结果 |
|---|---|---|
| iOS 手写核心 | `tools/crypto-crosscheck.py` 抽 HSGCMCore.h 编译执行 | ✅ 全过 |
| Android 手写流式 GCM + LAN EncSession | `android/tests/CryptoVectorsTest.java`（CI JVM） | ✅ CI 全过 |
| 桌面 Node（LAN encSeal/Open + 包 decryptBuffer） | `desktop/test/crypto-vectors-test.js` | ✅ 全过 |
| tools openssl + pure-python 双后端 | `tools/crypto-crosscheck.py` | ✅ 全过 |

CI：crypto-vectors job 在 v3.12.0 上 success（含安卓 JVM 真跑，
SKIP 即失败）；iOS/Android 构建 success。

## 残余风险（明示）

- 手写 GHASH 为逐比特/查表实现，无硬件 GHASH 指令级抗侧信道
  保证；LAN 场景攻击者需同网段精细计时，风险低但非零。
  换 CryptoKit 需 Swift 工具链进构建（macOS CI 或 Swift 交叉
  编译 + 运行时库），列为后续项。
- 旧 `.enc` 单文件格式三端不对齐（安卓独有 aad/PBKDF2，
  iOS 只支持分块格式）：官方精选走分块格式，旧格式明示为
  兼容路径，不作为上架格式。
- 真机双机加密联机手感仍待实测（自动化互验已覆盖字节级）。
- iOS 包解密逐文件落盘非原子：中途失败先前文件已明文、重试
  会失败（导入 staging 整体丢弃可兜底用户数据，但包本身不可
  重试）；manifest 类型校验已补，整体原子化列后续。
- GHASH 已无分支化（mask），但仍逐比特慢（约 4MB/s 量级）；
  PMULL 硬件加速列后续。
