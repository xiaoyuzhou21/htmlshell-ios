#!/usr/bin/env python3
"""文档与代码一致性检查：版本/签名/加密/许可口径不一致直接失败（CI 门禁）。

真相源：version.json（随 Release 自动同步，见 tools/sync-versions.py）。
- 当前文案（CURRENT）：根/子目录 README、docs 用户文档、skills、模板等，
  其中的当前版本行、签名/加密/许可口径必须与真相源一致，过期口径失败。
- 历史文档（HISTORICAL：CHANGELOG 旧条目、调研/审计/方向报告等）允许保留
  当时口径，但必须带「历史快照（非当前状态）」横幅，避免误读为当前；
  当前文案文件内的「历史更新记录」段落同样豁免过期口径检查。
- 许可口径：星坞自身是源码开放（source-available）非商业许可，
  不得称开源/open-source（第三方工具/项目可如实称开源）。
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
    print("❌ 文档一致性检查失败："); [print(" -", e) for e in errors]; sys.exit(1)

CUR_ZH = f"当前版本：iOS {ios} / Android {android} / 电脑版 {desktop}（Release `{tag}`）"
CUR_EN = f"Current version: iOS {ios} / Android {android} / Desktop {desktop} (Release `{tag}`)"

# 1) 当前版本行必须与 version.json 一致（根/子目录 README、docs 当前表述）
checks = [
    ("README.md", f"iOS {ios} / Android {android} / 电脑版 {desktop}"),
    ("README.md", f"Release `{tag}`"),
    ("README.en.md", f"iOS {ios} / Android {android} / Desktop {desktop}"),
    ("README.en.md", f"Release `{tag}`"),
    ("docs/index.html", f"最新版 {tag}（iOS {ios} / Android {android} / 电脑版 {desktop}）"),
    ("CHANGELOG.md", f"## {tag}"),
    ("ios/README.md", CUR_ZH), ("ios/README.md", CUR_EN),
    ("ios/README.md", f"# 星坞 StarDock {tag} — 源码"),
    ("ios/README.md", f"# 星坞 StarDock {tag} — Source"),
    ("android/README.md", CUR_ZH), ("android/README.md", CUR_EN),
    ("desktop/README.md", CUR_ZH),
    ("docs/faq.md", CUR_ZH),
    ("docs/quickstart.md", CUR_ZH),
    ("docs/roadmap.md", CUR_ZH),
    ("docs/dev-to-phone.md", CUR_ZH),
    ("docs/dev-to-phone.en.md", CUR_EN),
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

# 历史段落剥离：从「历史更新记录/Historical release notes」标题起，
# 到下一个一级标题（中英切换）或文末为止，不查过期口径。
HIST_HEAD = re.compile(r"^#{1,3}\s.*(历史更新记录|Historical release notes)", re.M)
def current_zone(text):
    out, pos = [], 0
    while True:
        m = HIST_HEAD.search(text, pos)
        if not m:
            out.append(text[pos:]); break
        out.append(text[pos:m.start()])
        nxt = re.search(r"^(?:#\s|##\s.*(?:许可证|License|已知限制|Known limitations))", text[m.end():], re.M)
        pos = m.end() + nxt.start() if nxt else len(text)
        if pos >= len(text):
            break
    return "".join(out)

# 2) 过期口径黑名单（当前文案文件，历史段落豁免）
CURRENT = ["README.md", "README.en.md", "SECURITY.md", "CONTRIBUTING.md",
           "ios/README.md", "android/README.md", "desktop/README.md",
           "docs/index.html", "docs/faq.md", "docs/quickstart.md",
           "docs/quick-import.md", "docs/quick-import.en.md",
           "docs/testing-android.md", "docs/desktop-guide.zh-CN.md",
           "docs/desktop-guide.en.md", "docs/dev-to-phone.md",
           "docs/dev-to-phone.en.md", "docs/comparison.md", "docs/roadmap.md",
           "docs/community.md", "docs/distribution.md", "docs/official-source.md",
           "docs/signing-guide.md", "docs/signing-guide.zh-CN.md",
           "docs/lan-protocol.md", "docs/lan-protocol.en.md",
           "skills/stardock-mobile/SKILL.md", "skills/stardock-desktop/SKILL.md",
           "skills/universal-prompt.md", "examples/README.md",
           ".github/ISSUE_TEMPLATE/bug_report.md"]
FORBIDDEN = [
    (r"debug[ -](签名|key|signed|signature)", "Android 已正式签名，不得再写当前包为 debug 签名（旧版迁移/本地自建须明确标注）"),
    (r"局域网明文传输", "LAN 已 v2 加密分级，不得笼统写局域网明文传输（旧端/DevPush/明文时标注须明确）"),
    (r"plaintext on the local network", "LAN 已 v2 加密分级，不得笼统写 plaintext（DevPush 须明确标注为独立信道）"),
    (r"联机明文|明文联机|当前 v1 明文|试验性明文", "联机已 LAN v2 加密分级，不得再称联机明文/试验性明文"),
    (r"随 iOS [\d.]+ / Android|ships with iOS [\d.]+", "功能引入版本须写「自…起提供」，不得写成随旧版提供（暗示当前即旧版）"),
    (r"开源空壳|open-source shell|开源的星坞|open-source StarDock",
     "源码开放口径：不得称星坞本身开源，须写源码开放/source-available 非商业许可"),
    (r"(星坞|StarDock|本项目|this project)[^。\n]{0,16}?(是|为|is)\s*(一款|一个|an?)?\s*(开源|open-source)",
     "源码开放口径：不得称星坞本身开源，须写源码开放/source-available 非商业许可"),
]
EXEMPT_CTX = ["旧 debug", "old debug", "本地自建", "local debug", "local builds",
              "自建 debug", "旧端", "DevPush", "明文时", "标注", "labelled",
              "非 OSI", "不是开源", "not OSI", "not open"]
for path in CURRENT:
    if not (ROOT / path).exists():
        errors.append(f"{path} 不存在（CURRENT 清单过期，请同步更新检查工具）"); continue
    text = current_zone(read(path))
    for pat, why in FORBIDDEN:
        for m in re.finditer(pat, text):
            ctx = text[max(0, m.start()-40):m.end()+40]
            if any(e in ctx or e in ctx.lower() for e in EXEMPT_CTX):
                continue
            line = text[:m.start()].count("\n") + 1
            errors.append(f"{path}:{line} 过期口径 {m.group(0)!r} — {why}")

    # 2b) 「当前/最新」语境里的版本号必须等于真相源（防版本漂移）
    for m in re.finditer(r"(当前版本|最新版|Current version|current release|latest release)([^\n]{0,90})", text):
        seg = m.group(2)
        for label, want in [(r"iOS ([\d.]+)", ios), (r"Android ([\d.]+)", android),
                            (r"(?:电脑版|Desktop) ([\d.]+)", desktop), (r"`(v[\d.]+)`", tag)]:
            vm = re.search(label, seg)
            if vm and vm.group(1) != want:
                line = text[:m.start()].count("\n") + 1
                errors.append(f"{path}:{line} 当前版本表述漂移: {m.group(0)[:60]!r} 中 {vm.group(1)} != {want}")

# 子目录 README 标题版本号必须等于当前 tag
for path in ["ios/README.md", "android/README.md", "desktop/README.md"]:
    for m in re.finditer(r"^#\s.*\b(v\d+\.\d+(?:\.\d+)?)\b", current_zone(read(path)), re.M):
        if m.group(1) != tag:
            errors.append(f"{path} 标题版本号 {m.group(1)} != 当前 {tag}")

# 3) 当前口径必须出现（防删改回退）
REQUIRED = [
    ("README.md", "正式签名"), ("README.md", "LAN v2 加密"), ("README.md", "星坞精选"),
    ("README.en.md", "release-signed"), ("README.en.md", "LAN v2"),
    ("docs/index.html", "正式签名"),
    ("ios/README.md", "星坞精选"), ("ios/README.md", "LAN v2 加密"),
    ("ios/README.md", "默认新建配置"), ("ios/README.md", "主屏幕快捷方式"),
    ("ios/README.md", "源码开放"), ("ios/README.md", "source-available"),
    ("android/README.md", "正式签名"), ("android/README.md", "release-signed"),
    ("android/README.md", "LAN v2"), ("android/README.md", "星坞精选"),
    ("android/README.md", "默认新建配置"), ("android/README.md", "主屏幕快捷方式"),
    ("android/README.md", "源码开放"), ("android/README.md", "source-available"),
    ("desktop/README.md", "LAN v2 加密"), ("desktop/README.md", "星坞精选"),
    ("desktop/README.md", "正式签名"), ("desktop/README.md", "源码开放"),
    ("docs/faq.md", "正式签名"), ("docs/comparison.md", "LAN v2"),
]
for path, needle in REQUIRED:
    if needle not in current_zone(read(path)):
        errors.append(f"{path} 缺当前口径: {needle!r}")

# 4) 历史文档必须带历史横幅（保留当时口径但不得误读为当前）
HISTORICAL = ["docs/moat-strategy.md", "docs/update-directions.md", "docs/next-plan.md",
              "docs/capability-deepening.md", "docs/design-system.zh-CN.md",
              "docs/layout-spec.zh-CN.md", "docs/desktop-selection.zh-CN.md",
              "docs/crash-audit-2026-12-25.md", "docs/crypto-audit-2026-12-25.md",
              "docs/lan-reliability-audit.md", "docs/compat-deepening-2026-12-25.md",
              "android/TESTING.md",
              "docs/directions/ai-integration.md", "docs/directions/content-ecosystem.md",
              "docs/directions/monetization.md", "docs/directions/network-evolution.md",
              "docs/directions/platform-expansion.md",
              "docs/lan/专家研讨报告.md", "docs/lan/联机设计规范.md", "docs/lan/调研报告.md",
              "docs/screen-fit/专家研讨报告.md", "docs/screen-fit/屏幕适配规范.md"]
for path in HISTORICAL:
    if "历史快照（非当前状态）" not in read(path)[:600]:
        errors.append(f"{path} 缺「历史快照（非当前状态）」横幅（历史口径须明确标注）")

if errors:
    print("❌ 文档一致性检查失败：")
    for e in errors:
        print(" -", e)
    sys.exit(1)
print(f"✅ 文档一致性检查通过（{tag} iOS {ios} / Android {android} / 桌面 {desktop}；"
      f"当前文案 {len(CURRENT)} 文件、历史横幅 {len(HISTORICAL)} 文件）")
