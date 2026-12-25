# 加密包示例（仅官方精选）/ Encrypted Package Example (Curated Only)

> 只有上架官方精选的包才启用加密；普通自用/分享包默认不加密、不设限。
> 规范与诚实边界见 [`../../docs/package-encryption.md`](../../docs/package-encryption.md)。
> 本目录不放真实加密包与 `.key`——钥匙永不进仓库，下面命令本地现生成。

用现成的 `stardock-hello` 示例演示完整流程：

```bash
cd examples

# 1) 普通包（默认不加密）：自用/分享走这条
../tools/pack-stardock stardock-hello -o hello.stardock --provenance

# 2) 官方精选/加密分发：每位接收者单独打包一份（唯一指纹+水印+钥匙）
../tools/pack-stardock stardock-hello -o hello-curated.stardock \
    --encrypt --provenance author=xiaoyuzhou21
# 产出 hello-curated.stardock + hello-curated.key（0600）
# .key 与包分开渠道交付；丢失无法恢复

# 3) 校验：无钥匙验结构，带钥匙全量解密验签
../tools/pack-stardock --check hello-curated.stardock
../tools/pack-stardock --check hello-curated.stardock --key hello-curated.key

# 4) 解包（HTML 内分发水印注释保留）
../tools/unpack-stardock hello-curated.stardock --key hello-curated.key -o hello-out

# 5) 设备绑定变体：复制到另一台设备即使有 .key 也解不开
../tools/pack-stardock stardock-hello -o hello-device.stardock \
    --encrypt --bind-device '<接收者设备指纹>' --plain icon.png
```

自测与实测：

```bash
python3 ../tools/test-stardock-encryption.py
python3 ../tools/bench-stardock-encryption.py
```

English: encryption is opt-in for the official curated collection
only; everyday packages stay unencrypted. The commands above pack
the `stardock-hello` example plain, then encrypted with a separate
`.key`, verify it with and without the key, unpack it, and show
the device-bound variant. No real key is committed to this repo.
