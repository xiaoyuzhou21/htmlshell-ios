#!/usr/bin/env python3
"""文档与代码一致性检查：版本/签名/加密口径不一致直接失败（CI 门禁）。

真相源：version.json（随 Release 自动同步）。
历史文档（CHANGELOG 旧条目、docs/directions、docs/lan 调研、审计报告）
允许保留当时口径，不在本检查范围；只查用户可见的当前文案。
"""
import json, pathlib, re, sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
errors = []

def read(p):
    f = ROOT / p
    return f.read_text(encoding="utf-8") if f.exists() else ""

ver = json.loads(read("version.json") or "{}")
tag, ios, android, desktop = ver.get("tag"), ver.get("ios"), ver.get("android"), ver.get("desktop")
if not all([tag, ios, android, desktop]):
    errors.append("version.json 缺 tag/ios/android/desktop")

# 1) 版本号三处一致：README 中英、安装页、apps.json
checks = [
    ("README.md", f"iOS {ios} / Android {android} / 电脑版 {desktop}"),
    ("README.md", f"Release `{tag}`"),
    ("README.en.md", f"iOS {ios} / Android {android} / Desktop {desktop}"),
    ("README.en.md", f"Release `{tag}`"),
    ("docs/index.html", f"最新版 {tag}（iOS {ios} / Android {android} / 电脑版 {desktop}）"),
    ("CHANGELOG.md", f"## {tag}"),
]
for path, needle in checks:
    if needle not in read(path):
        errors.append(f"{path} 缺当前版本文案: {needle!r}（与 version.json 不一致）")

try:
    apps = json.loads(read("apps.json"))
    if apps["apps"][0]["version"] != ios:
        errors.append(f"apps.json version={apps['apps'][0]['version']} != version.json ios={ios}")
except Exception as e:
    errors.append(f"apps.json 解析失败: {e}")

# 2) 过期口径黑名单（当前文案文件）
CURRENT = ["README.md", "README.en.md", "SECURITY.md", "docs/index.html",
           "docs/faq.md", "docs/quickstart.md", "docs/quick-import.md",
           "docs/quick-import.en.md", "docs/testing-android.md",
           "docs/desktop-guide.zh-CN.md", "docs/desktop-guide.en.md",
           "skills/stardock-mobile/SKILL.md", "skills/stardock-desktop/SKILL.md",
           "examples/README.md", "ios/README.md", "android/README.md"]
FORBIDDEN = [
    (r"debug 签名 APK|debug-signed APK|Debug-signed APK", "Android 已正式签名，不得再写 debug 签名 APK"),
    (r"局域网明文传输(?!（旧端|，旧端)", "LAN 已 v2 加密分级，不得笼统写局域网明文传输（DevPush/hello/旧端须明确标注）"),
    (r"plaintext on the local network", "LAN 已 v2 加密分级，不得笼统写 plaintext"),
    (r"开源空壳|open-source shell", "源码开放口径：不得称星坞本身开源"),
]
for path in CURRENT:
    text = read(path)
    # 历史条目豁免：android/README 版本历史段落之后
    if path == "android/README.md":
        text = text.split("## 版本历史")[0].split("## 更新历史")[0]
    for pat, why in FORBIDDEN:
        for m in re.finditer(pat, text):
            line = text[:m.start()].count("\n") + 1
            # 允许「旧 debug 签名版需卸载」这类历史迁移说明
            ctx = text[max(0, m.start()-30):m.end()+30]
            if "旧 debug" in ctx or "old debug" in ctx.lower() or "DevPush" in ctx:
                continue
            errors.append(f"{path}:{line} 过期口径 {m.group(0)!r} — {why}")

# 3) 当前口径必须出现（防删改回退）
REQUIRED = [
    ("README.md", "正式签名"), ("README.md", "LAN v2 加密"), ("README.md", "星坞精选"),
    ("README.en.md", "release-signed"), ("README.en.md", "LAN v2"),
    ("docs/index.html", "正式签名"),
]
for path, needle in REQUIRED:
    if needle not in read(path):
        errors.append(f"{path} 缺当前口径: {needle!r}")

if errors:
    print("❌ 文档一致性检查失败：")
    for e in errors:
        print(" -", e)
    sys.exit(1)
print(f"✅ 文档一致性检查通过（{tag} iOS {ios} / Android {android} / 桌面 {desktop}）")
