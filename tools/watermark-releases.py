#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock — PolyForm Noncommercial 1.0.0
"""幂等给全部 Release 说明补版权水印块（历史版本亦补，包本体不重打）。
用法: tools/watermark-releases.py [owner/repo] [--dry-run]"""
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
