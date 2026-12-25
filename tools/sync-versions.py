#!/usr/bin/env python3
"""Sync README/install-page version lines from the latest Release title.
Title format: ... (iOS X + Android Y + 桌面 Z) and tag vX.Y.Z.
Called by .github/workflows/update-source.yml after apps.json update."""
import json, re, subprocess, pathlib
rel = json.loads(subprocess.check_output(
    ["gh", "release", "view", "--json", "tagName,name"], text=True))
tag, title = rel["tagName"], rel["name"]
m = re.search(r"iOS ([\d.]+) \+ Android ([\d.]+) \+ (?:桌面|Desktop) ([\d.]+)", title)
if not m:
    print("No platform versions in release title; skip."); raise SystemExit(0)
ios, android, desktop = m.groups()
def sub(path, pairs):
    p = pathlib.Path(path)
    if not p.exists(): return
    t = p.read_text(encoding="utf-8")
    for pat, rep in pairs: t = re.sub(pat, rep, t)
    p.write_text(t, encoding="utf-8")
sub("README.md", [(r"当前 \*\*iOS [\d.]+ / Android [\d.]+ / 电脑版 [\d.]+\*\*，对应 Release `v[\d.]+`",
                   f"当前 **iOS {ios} / Android {android} / 电脑版 {desktop}**，对应 Release `{tag}`")])
sub("README.en.md", [(r"current release: \*\*iOS [\d.]+ / Android [\d.]+ / Desktop [\d.]+\*\*, Release `v[\d.]+`",
                      f"current release: **iOS {ios} / Android {android} / Desktop {desktop}**, Release `{tag}`")])
sub("docs/index.html", [
    (r"去 Releases 下载最新版 v[\d.]+（iOS [\d.]+ / Android [\d.]+ / 电脑版 [\d.]+）",
     f"去 Releases 下载最新版 {tag}（iOS {ios} / Android {android} / 电脑版 {desktop}）"),
    (r"Download latest release v[\d.]+ \(iOS [\d.]+ / Android [\d.]+ / Desktop [\d.]+\)",
     f"Download latest release {tag} (iOS {ios} / Android {android} / Desktop {desktop})")])
# Canonical current-version lines in subdir READMEs + docs (kept in sync so
# tools/check-doc-consistency.py stays green after a release).
CUR_ZH = f"当前版本：iOS {ios} / Android {android} / 电脑版 {desktop}（Release `{tag}`）"
CUR_EN = f"Current version: iOS {ios} / Android {android} / Desktop {desktop} (Release `{tag}`)"
for path in ["ios/README.md", "android/README.md", "desktop/README.md",
             "docs/faq.md", "docs/quickstart.md", "docs/roadmap.md",
             "docs/dev-to-phone.md", "docs/dev-to-phone.en.md"]:
    sub(path, [(r"当前版本：iOS [\d.]+ / Android [\d.]+ / 电脑版 [\d.]+（Release `v[\d.]+`）", CUR_ZH),
               (r"Current version: iOS [\d.]+ / Android [\d.]+ / Desktop [\d.]+ \(Release `v[\d.]+`\)", CUR_EN)])
sub("ios/README.md", [(r"(# 星坞 StarDock v)[\d.]+( — (?:源码|Source))", rf"\g<1>{tag[1:]}\g<2>")])
pathlib.Path("version.json").write_text(json.dumps({"tag":tag,"ios":ios,"android":android,"desktop":desktop,"releaseUrl":f"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/{tag}","mirrors":{"version":["https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/version.json","https://raw.githubusercontent.com/xiaoyuzhou21/htmlshell-ios/main/version.json"],"appsSource":"https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json","catalog":"https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/catalog.json","packages":"https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/packages/"}},ensure_ascii=False,indent=2)+"\n",encoding="utf-8")
print(f"versions synced: {tag} iOS {ios} Android {android} Desktop {desktop}")
