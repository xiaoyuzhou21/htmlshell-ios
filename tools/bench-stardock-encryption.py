#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""bench-stardock-encryption — 加密包耗时/体积实测（输出 Markdown 表）。

样本: examples/stardock-hello 真示例 + 合成 1MiB 文本型 + 10MiB 混合型
（半可压缩文本、半随机媒体型）。每项跑 3 次取中位。--encrypt 耗时含
打包后带钥匙全量自检解密（工具行为），单列 --check --key 与解包耗时。
另测纯 Python 兜底后端 1MiB 分块加密耗时（无 OpenSSL/cryptography 时）。
"""
import json
import os
import shutil
import statistics
import subprocess
import sys
import tempfile
import time

sys.path.insert(0, os.path.dirname(os.path.realpath(__file__)))
import stardock_pkg as sp  # noqa: E402

TOOLS = os.path.dirname(os.path.realpath(__file__))
REPO = os.path.dirname(TOOLS)
PACK = os.path.join(TOOLS, "pack-stardock")
UNPACK = os.path.join(TOOLS, "unpack-stardock")


def timed(args):
    start = time.perf_counter()
    r = subprocess.run([sys.executable] + args, capture_output=True, text=True)
    elapsed = time.perf_counter() - start
    if r.returncode != 0:
        raise RuntimeError(f"{args}\n{r.stdout}{r.stderr}")
    return elapsed


def median_time(fn, runs=3):
    return statistics.median(fn() for _ in range(runs))


def make_synthetic(root, text_bytes, random_bytes):
    os.makedirs(root)
    manifest = {"formatVersion": 1, "id": "com.example.bench",
                "name": "bench", "version": "1.0.0", "author": "bench",
                "entry": "index.html", "permissions": []}
    with open(os.path.join(root, "manifest.json"), "w") as f:
        json.dump(manifest, f)
    line = "<div class='card'>星坞 StarDock benchmark content 0123456789</div>\n"
    with open(os.path.join(root, "index.html"), "w") as f:
        f.write("<html><body>" + line * (text_bytes // len(line.encode()))
                + "</body></html>")
    if random_bytes:
        with open(os.path.join(root, "media.bin"), "wb") as f:
            f.write(os.urandom(random_bytes))


def bench_one(label, app, tmp):
    plain = os.path.join(tmp, "plain.stardock")
    t_plain = median_time(lambda: timed([PACK, app, "-o", plain,
                                         "--provenance"]))
    counter = [0]

    def pack_enc():
        counter[0] += 1
        enc = os.path.join(tmp, f"enc{counter[0]}.stardock")
        return timed([PACK, app, "-o", enc, "--encrypt", "--provenance"])
    t_enc = median_time(pack_enc)
    enc = os.path.join(tmp, "enc1.stardock")
    key = os.path.join(tmp, "enc1.key")
    t_check = median_time(lambda: timed([PACK, "--check", enc, "--key", key]))
    out = os.path.join(tmp, "out")
    t_unpack = median_time(lambda: timed(
        [UNPACK, enc, "--key", key, "-o", out, "--force"]))
    plain_size, enc_size = os.path.getsize(plain), os.path.getsize(enc)
    overhead = (enc_size - plain_size) / plain_size * 100
    return (f"| {label} | {plain_size:,} | {enc_size:,} | "
            f"{enc_size - plain_size:+,} ({overhead:+.2f}%) | "
            f"{t_plain * 1000:.0f} | {t_enc * 1000:.0f} | "
            f"{t_check * 1000:.0f} | {t_unpack * 1000:.0f} |")


def main():
    print(f"后端: {sp.backend()[0]}（STARDOCK_CRYPTO_BACKEND 可强制）")
    print("| 样本 | 明文包 B | 加密包 B | 体积差 | 打包明文 ms | "
          "打包加密* ms | --check --key ms | 解包 ms |")
    print("|---|---|---|---|---|---|---|---|")
    tmp = tempfile.mkdtemp(prefix="stardock-bench-")
    try:
        hello = os.path.join(REPO, "examples", "stardock-hello")
        work = os.path.join(tmp, "a")
        os.makedirs(work)
        print(bench_one("stardock-hello 真示例（图标为主）", hello, work))
        for label, text_b, rand_b, sub in (
                ("合成 1MiB 文本型", 1024 * 1024, 0, "b"),
                ("合成 10MiB 混合型（5MiB 文本+5MiB 随机）",
                 5 * 1024 * 1024, 5 * 1024 * 1024, "c")):
            app = os.path.join(tmp, sub + "-app")
            make_synthetic(app, text_b, rand_b)
            work = os.path.join(tmp, sub)
            os.makedirs(work)
            print(bench_one(label, app, work))
    finally:
        shutil.rmtree(tmp, ignore_errors=True)
    print("\n* 打包加密含打包后带钥匙全量自检解密。")
    # 纯 Python 兜底后端速度（1MiB 随机，分块加密含压缩尝试）
    os.environ["STARDOCK_CRYPTO_BACKEND"] = "pure-python"
    sp._selected = None
    data = os.urandom(1024 * 1024)
    start = time.perf_counter()
    sp.encrypt_file(os.urandom(32), os.urandom(12), "0" * 32, "media.bin",
                    0, data)
    elapsed = time.perf_counter() - start
    print(f"纯 Python 兜底后端 1MiB 分块加密: {elapsed:.2f}s "
          f"（{1 / elapsed:.2f} MiB/s；装 cryptography 或有 libcrypto "
          "时自动用快后端）")
    return 0


if __name__ == "__main__":
    sys.exit(main())
