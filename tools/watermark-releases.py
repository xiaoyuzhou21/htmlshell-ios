#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
"""幂等给全部 Release 说明补版权水印块（历史版本亦补，包本体不重打）。

水印只加在 Release 说明末尾（标记 <!-- stardock-official-watermark -->，
已有标记的跳过，可重复运行）；安装包本体不重打、不改字节，以免
SHA256SUMS 与已分发副本哈希失效——溯源以 Release 说明水印块 +
SHA256SUMS + 提交记录为准，规则见 docs/official-source.md。
每次发版后运行一次，给新 Release 补齐水印块。
用法: tools/watermark-releases.py [owner/repo] [--dry-run]
  --dry-run 只报告将补哪些版本，不改动远端。"""
import json, subprocess, sys
repo = next((a for a in sys.argv[1:] if not a.startswith("-")), "xiaoyuzhou21/htmlshell-ios")
dry = "--dry-run" in sys.argv
MARK = "<!-- stardock-official-watermark -->"
FOOTER = f"""
---
{MARK}
© 2026 xiaoyuzhou21 / 星坞 StarDock · 个人自用免费，商业使用须书面授权（PolyForm Noncommercial 1.0.0）。
官方源 Official source: https://github.com/xiaoyuzhou21/htmlshell-ios · 安装页 https://xiaoyuzhou21.github.io/htmlshell-ios/ · 精选库 https://github.com/xiaoyuzhou21/stardock-games
精选目录与加密密钥只走官方渠道；非官方搬运/去水印/冒充官方将按 DMCA 投诉下架，见 docs/dmca-takedown.md。
"""
rels = json.loads(subprocess.check_output(["gh","release","list","-R",repo,"--limit","200","--json","tagName"],text=True))
done=skip=0
for r in rels:
    tag=r["tagName"]
    body=json.loads(subprocess.check_output(["gh","release","view",tag,"-R",repo,"--json","body"],text=True))["body"] or ""
    if MARK in body: skip+=1; continue
    if not dry:
        subprocess.check_call(["gh","release","edit",tag,"-R",repo,"--notes",body.rstrip()+"\n"+FOOTER])
    done+=1; print(("would patch " if dry else "patched ")+tag)
print(f"total={len(rels)} patched={done} already={skip}")
