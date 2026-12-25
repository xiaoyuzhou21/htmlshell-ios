# .stardock 包加密（可选，仅官方精选）/ Package Encryption (Optional, Curated Only)

> Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock。
> 基础包格式见 [stardock-package.md](stardock-package.md)。

## 口径 / Scope

**只有上架官方精选的包才启用加密**（作者自愿的付费分发同理）。
普通自用/分享包**默认不加密、不设限**：工具默认打包明文，
裸 HTML / 普通 ZIP 照常导入运行，行为与加密功能出现前完全一致。
加密是给精选/付费内容提高盗用成本、让泄露可溯源的工具，
不是给普通分享加的锁。

**Encryption is only for packages listed in the official curated
collection** (and, at the author's option, paid distribution).
Everyday personal/shared packages are **unencrypted by default and
unrestricted**; bare HTML and plain ZIPs import exactly as before.

## 方案总览 / Design

```
内容文件 ──逐块 zlib(压不动存原文)──► AES-256-GCM 分块加密 ──► ZIP 内密文
每包随机内容密钥 CEK ──AES-256-GCM 包装──► manifest.encryption.wrappedKey
授权密钥 AK = HKDF-SHA256(licenseSecret, salt, info[+设备指纹])
licenseSecret（32B 随机）只存在于单独交付的 .key 文件，永不进包
每份分发包唯一 distributionId ──► provenance + HTML 水印 + 每块 AAD
```

- **算法**：AES-256-GCM（AEAD），三端原生可解——iOS 手写核心 HSGCMCore.h（CommonCrypto 硬件 AES + CTR/GHASH，向量钉死）
  `AES.GCM`、Android `Cipher "AES/GCM/NoPadding"`、桌面 Electron
  Node `crypto` 的 `aes-256-gcm`。选它而非 ChaCha20-Poly1305，
  是因为三端都有硬件加速的原生实现，零第三方依赖。
- **每包独立随机密钥**：CEK、licenseSecret、salt、baseNonce、
  distributionId 全部每份分发包重新随机。破解/泄露一份，
  不波及其他任何一份（防批量破解的地基）。
- **动态密钥派生 + 包装**：CEK 不直接交付，用 AK 包装后存
  manifest；AK 由 `.key` 里的 licenseSecret 经 HKDF 派生。
  换授权（换人/换设备）只需重新包装，不必重加密内容——
  但为防批量与溯源，**推荐每位接收者整包重新打包**
  （新 CEK + 新指纹 + 新水印），工具默认即如此。
- **授权绑定**：`binding.type = "key-file"`（默认，有 `.key`
  即可解）或 `"device"`（`--bind-device <指纹>`：设备指纹参与
  HKDF 派生，包+.key 一起复制到另一台设备也解不开，须作者按
  新设备指纹重新签发）。manifest 只存指纹的 SHA-256，不存原文。
- **manifest 明文**：仅元数据 + `encryption` 字段，导入前仍可
  显示名称/版本/权限确认；内容文件全部密文（`--plain` 明文
  例外见下）。加密包 `formatVersion = 2`：不支持加密的旧宿主
  按包格式规范拒绝导入并提示升级，而不是把密文当 HTML 跑乱码。
- **防批量破解/水印**：每份分发包唯一 `distributionId`（16B
  随机，32 位十六进制）写入三处——`manifest.provenance.
  distributionId`、每个 HTML 文件的 `<!--stardock-wm:<id>-->`
  注释、每块密文的 AAD。改 manifest 指纹想冒充别人的份，
  AAD 校验即失败；解密后泄露的 HTML 带水印可溯源到这一份。
  签发方应私下保存 `distributionId → 接收者` 对照表（不进包）。

## manifest.encryption 字段 / Fields

| 字段 | 说明 |
|---|---|
| `version` | 加密格式版本，当前 `1` |
| `algorithm` | 固定 `AES-256-GCM` |
| `kdf` | `{name: "HKDF-SHA256", salt: base64(16B)}` |
| `wrappedKey` | base64( wrapNonce 12B ‖ GCM(AK, CEK) 的 ct‖tag 48B ) |
| `baseNonce` | base64(12B)，逐块 nonce 由它异或计数器派生 |
| `chunkSize` | 分块明文字节数，默认 262144（256KiB） |
| `binding` | `{type: "key-file"}` 或 `{type: "device", fingerprintHash: hex64}` |
| `watermark` | `{distributionId: hex32, locations: [...]}` |
| `encryptedFiles` | 加密文件路径，排序无重复（下标即 fileIndex） |
| `plainFiles` | 明文文件路径（`--plain`，如预览图标；默认空） |
| `plaintextBytes` / `ciphertextBytes` | 加密文件明文/密文总字节（信息性） |

`provenance.packageSha256` 对加密包的定义不变：规范化内容哈希，
其中内容文件取**密文**字节、manifest 规范化时保留 `encryption`
（只去掉 provenance/sha256/signature），故哈希标识这一份分发包，
无钥匙也可验结构完整性。`provenance.distributionId` 与
`encryption.watermark.distributionId` 必须一致，不一致拒绝。

## 字节级规范（互操作）/ Byte-level Spec

三端运行时实现以本节为准，工具 `tools/stardock_pkg.py` 为参考实现。

1. **AK 派生**：`AK = HKDF-SHA256(IKM=licenseSecret, salt=kdf.salt,
   info, L=32)`，`info = "stardock-ak-v1" ‖ 0x00 ‖ binding.type`
   （ASCII），device 绑定时再 `‖ 0x00 ‖ 设备指纹原文（UTF-8）`。
2. **解包 CEK**：wrappedKey 前 12B 为 nonce，其余为 ct‖tag，
   `AAD = "stardock-wrap-v1" ‖ 0x00 ‖ distributionId ‖ 0x00 ‖
   manifest.id（缺省空串）‖ 0x00 ‖ binding.type ‖ 0x00 ‖
   fingerprintHash（key-file 时空串）`，均为 UTF-8/ASCII 字节。
3. **文件分块**：明文按 `chunkSize` 切块（空文件一块空明文）。
   每块先 zlib 压缩（RFC 1950 格式），压后更小才用压缩结果
   并置 `flags bit0=1`，否则存原文 `flags=0`。存储记录：
   `u32be 密文长（含 16B tag）‖ 1B flags ‖ ct‖tag`，顺序拼接
   即 ZIP 内该文件内容。ZIP 层对加密条目用 STORED（已压缩过）。
4. **逐块 nonce**：`nonce = baseNonce XOR ((fileIndex << 32) |
   chunkIndex)`，96 位大端整数异或。fileIndex 为路径在
   `encryptedFiles` 排序列表中的下标。CEK 每包随机绝不复用，
   故 (CEK, nonce) 永不重复。
5. **逐块 AAD**：`"stardock-enc-v1" ‖ 0x00 ‖ distributionId ‖
   0x00 ‖ 路径（UTF-8）‖ 0x00 ‖ fileIndex 十进制 ‖ 0x00 ‖
   chunkIndex 十进制 ‖ 0x00 ‖ flags 十进制 ‖ 0x00 ‖
   末块 ? "1" : "0"`。由此：改指纹、文件调包、截断尾块、
   追加块、改 flags 全部 tag 校验失败。
6. **解密**：逐块验 tag 后按 flags 决定是否 zlib 解压，
   解压输出上限 `chunkSize`（防解压炸弹）。任一块失败整文件
   失败，不返回部分明文。
7. **水印**：打包时每个 `.html/.htm` 文件在 `</body>` 前
   （无则文件尾）插入 `<!--stardock-wm:<distributionId>-->`，
   再加密。解包保留不删。

## .key 授权文件 / Key File

```json
{
  "format": "stardock-key", "version": 1,
  "packageId": "com.example.app",
  "distributionId": "<hex32，与包一致>",
  "licenseSecret": "<base64 32B>",
  "binding": {"type": "key-file"},
  "createdAt": "2026-12-25T08:00:00Z"
}
```

- 与包**分开渠道交付**；同发等于没加密。工具写出权限 `0600`，
  拒绝覆盖已有 `.key`（覆盖即丢钥匙）。
- **丢失无法恢复**：没有后门、没有找回。作者应离线备份
  每份签发的 `.key` 与 distributionId 对照表。
- 切勿提交代码仓库、切勿随包公开。运行时导入后应把
  licenseSecret 存入系统安全存储（iOS Keychain / Android
  Keystore / 桌面 safeStorage），不要明文落盘。

## 工具用法 / Tooling

```bash
# 普通包（默认，不加密）：自用/分享走这条
tools/pack-stardock my-app -o my-app.stardock --provenance author=小明

# 官方精选/付费：每位接收者单独打包一份（唯一指纹+水印+钥匙）
tools/pack-stardock my-app -o my-app-张三.stardock --encrypt \
    --key-out my-app-张三.key --provenance author=小明
# 绑定接收者设备（指纹由星坞 App 提供给用户转交作者）
tools/pack-stardock my-app -o my-app-张三.stardock --encrypt \
    --bind-device '<设备指纹>' --plain icon.png   # 图标明文供预览

tools/pack-stardock --check my-app-张三.stardock            # 结构校验
tools/pack-stardock --check my-app-张三.stardock --key my-app-张三.key
tools/unpack-stardock my-app-张三.stardock --key my-app-张三.key -o out/
python3 tools/test-stardock-encryption.py    # 自测（向量+攻击面）
python3 tools/bench-stardock-encryption.py   # 耗时/体积实测
```

工具零依赖：AES-GCM 后端自动选择 `cryptography` 库 →
系统 OpenSSL libcrypto → 内置纯 Python 实现（慢但正确，
NIST 向量测试覆盖）。`pack-stardock` / `unpack-stardock`
与同目录 `stardock_pkg.py` 一起使用，不要只拷单个文件。

## 性能设计 / Performance

- **按需解密**：运行时不必整包解密。入口与被请求资源逐文件、
  逐块解密（256KiB 块，内存有界），经自定义 scheme handler
  喂给 WebView；大媒体按 Range 映射到块。CEK 只驻内存，
  明文不落盘。
- **先压缩后加密**：逐块 zlib 保留了 ZIP deflate 的体积收益
  （密文不可压缩，裸加密会让文本包体积翻数倍）；压不动的
  媒体存原文，零浪费。块大小 256KiB 在压缩率、随机访问
  粒度、tag 开销（每块 21B）之间取平衡。
- **硬件 AES**：三端原生 AES-GCM 均有硬件加速，运行时解密
  远快于打包工具的 Python；下表工具数据是下限参考。

实测（2026-12-25，本机 Linux VM，OpenSSL 后端，每项 3 次中位；
小包耗时以 Python 进程启动约 80ms 为主，增量才是加密成本）：

| 样本 | 明文包 B | 加密包 B | 体积差 | 打包明文 ms | 打包加密* ms | --check --key ms | 解包 ms |
|---|---|---|---|---|---|---|---|
| stardock-hello 真示例（图标为主） | 249,545 | 249,921 | +376 (+0.15%) | 85 | 101 | 89 | 81 |
| 合成 1MiB 文本型 | 4,119 | 4,942 | +823 (+19.98%) | 82 | 99 | 89 | 83 |
| 合成 10MiB 混合型（5MiB 文本+5MiB 随机） | 5,262,937 | 5,264,523 | +1,586 (+0.03%) | 366 | 430 | 138 | 126 |

\* 打包加密含打包后带钥匙全量自检解密。1MiB 文本型体积差
百分比大，是因为明文包本身被 deflate 压到 4KB、加密包多了
manifest 加密字段与分块开销的固定成本（绝对值仅 +823B）。
纯 Python 兜底后端 1MiB 分块加密 2.53s（0.39 MiB/s），
仅在无 OpenSSL/cryptography 时启用；正式打包建议装
`cryptography` 或在有 libcrypto 的机器上跑。复现：
`python3 tools/bench-stardock-encryption.py`。

## 边界：诚实说明 / Honest Limits

加密**提高盗用成本、让泄露可溯源**，不是绝对不可破。
宣传与精选审核不得宣称「破解不了」。

- **HTML 本质可读**：内容最终要在 WebView 里以明文运行。
  被授权设备上，运行时内存、DOM、调试工具、Hook 都能取出
  明文——这是所有客户端加密的共同边界，本方案不例外。
  它挡住的是：随手解压看源码、改名转卖、批量复制分发、
  把一份包转发给所有人（设备绑定时）。
- **钥匙即授权**：拿到 `.key`（device 绑定时再加对应设备）
  就能解开。钥匙被分享，加密即失效，只剩水印溯源。
  设备指纹不是秘密：持钥匙者知道目标指纹即可自行重新
  签发/重打包（水印仍指向原份）。更强的未来路线是
  每设备公钥包装（ECDH），本版未做。
- **离线无撤销、无限流**：包一旦发出无法远程吊销；
  256 位随机 secret 使暴力破解不可行，弱点在钥匙保管与分享，
  不在算法。批量破解的成本来自每份独立密钥+指纹，
  而非在线限流。
- **水印可被懂行者去除**：注释水印防的是随手转发与
  改名冒充；明知水印存在的人可以删。它的价值是让
  「原样泄露」可溯源、提高处理成本，不是隐写级防伪。
- **元数据明文**：名称、权限、文件路径/数量/大小可见。
  `--plain` 的文件（如图标）完全公开，入口文件切勿 `--plain`。
- **丢失 .key = 内容不可恢复**，包括作者自己。备份责任在签发方。

## 运行时实现清单（三端）/ Runtime Checklist

本线只交付格式与工具；三端运行时接入时须做到：

1. `formatVersion=2` 才走解密路径；无加密支持的版本拒绝并提示升级。
2. 导入确认照常显示明文元数据，并标注「加密包 · 官方精选」；
   图标加密时显示占位，解锁后显示真图标。
3. 校验 `provenance.distributionId == watermark.distributionId`、
   文件分类完整、framing 限额（块长 ≤ chunkSize+16、条目/总量
   沿用 ZIP 导入限额），再要求导入 `.key`。
4. `.key` 的 distributionId 与包不一致、设备指纹不符、tag
   失败时给人话错误（「这把钥匙不是这一份的/此授权发给另一台
   设备」），不静默、不部分导入。
5. licenseSecret 进系统安全存储；CEK 与明文只驻内存，
   不写明文缓存到磁盘；配置删除时连钥匙一起删。
6. 设备指纹由 App 生成稳定标识的哈希转交作者签发，
   原始硬件标识不进包、不上云。

---

## English Summary

Encryption is **opt-in for the official curated collection only**
(and voluntary paid distribution); everyday packages stay
unencrypted and unrestricted. Content files are split into
256 KiB chunks, zlib-compressed per chunk when it helps, then
encrypted with AES-256-GCM under a fresh random per-copy content
key (CEK). The CEK is wrapped by an authorization key derived via
HKDF-SHA256 from a 32-byte license secret delivered separately in
a `.key` file, optionally bound to a device fingerprint so a copy
moved to another device will not open. Each distributed copy gets
a unique `distributionId` recorded in `provenance`, watermarked
into every HTML file, and bound into every chunk's AAD, so
relabeling fails authentication and leaked plaintext traces back
to its copy. Encrypted packages use `formatVersion: 2` so older
hosts refuse cleanly instead of rendering ciphertext. Honest
limit: HTML must run as plaintext in the WebView, so this raises
the cost of casual copying/repackaging and enables leak tracing —
it is not unbreakable, and must not be marketed as such. See the
byte-level spec above for interoperable implementations
(iOS HSGCMCore / Android Cipher+GcmStream / Node crypto) and
`tools/bench-stardock-encryption.py` for measured overhead
(~+0.03–0.15% size on realistic packages).
