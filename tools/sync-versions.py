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
# Never regress: an older Release published after a newer one must
# not roll the site version lines back (seen 2026-12-26).
def _vt(s):
    return tuple(int(x) for x in re.findall(r"\d+", s))
try:
    _cur = json.loads(pathlib.Path("version.json").read_text(encoding="utf-8"))
    if _vt(tag) < _vt(_cur.get("tag", "v0")):
        print(f"Release {tag} older than version.json {_cur.get('tag')}; skip.")
        raise SystemExit(0)
except SystemExit:
    raise
except Exception:
    pass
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
             "docs/china-guide.md", "docs/full-backup.md",
             "docs/perf-modes.md",
             "docs/dev-to-phone.md", "docs/dev-to-phone.en.md"]:
    sub(path, [(r"当前版本：iOS [\d.]+ / Android [\d.]+ / 电脑版 [\d.]+（Release `v[\d.]+`）", CUR_ZH),
               (r"Current version: iOS [\d.]+ / Android [\d.]+ / Desktop [\d.]+ \(Release `v[\d.]+`\)", CUR_EN)])
sub("ios/README.md", [(r"(# 星坞 StarDock v)[\d.]+( — (?:源码|Source))", rf"\g<1>{tag[1:]}\g<2>")])
sub("docs/desktop-guide.zh-CN.md", [(r"当前版本锚点：Release `v[\d.]+`（桌面 [\d.]+）", f"当前版本锚点：Release `{tag}`（桌面 {desktop}）")])
sub("docs/desktop-guide.en.md", [(r"Current release anchor: `v[\d.]+` \(desktop [\d.]+\)", f"Current release anchor: `{tag}` (desktop {desktop})")])
sub("skills/stardock-desktop/SKILL.md", [(r"desktop [\d.]+ in release v[\d.]+", f"desktop {desktop} in release {tag}"), (r"当前版本锚点：Release `v[\d.]+`（iOS [\d.]+ / Android [\d.]+ /\n桌面 [\d.]+）", f"当前版本锚点：Release `{tag}`（iOS {ios} / Android {android} /\n桌面 {desktop}）")])
# 镜像多源（国内链路，见 docs/china-access.md）：jsDelivr 三节点互为备份
# （单节点 @main 缓存可滞后数小时），再加 JSDMirror/Statically，
# 最后 raw 源站（JSDMirror 位于 raw 之前，既有源顺序不变）。
# 旧键 appsSource/catalog/packages 保持字符串不变（兼容已发布客户端），
# 新增 *List 数组键供新客户端竞速/自动切换。发版 push 后须跑
# `python3 tools/mirror-fetch.py purge` 刷新 jsDelivr 缓存。
def _mirrors(repo, path):
    return [f"https://cdn.jsdelivr.net/gh/{repo}@main/{path}",
            f"https://fastly.jsdelivr.net/gh/{repo}@main/{path}",
            f"https://cdn.jsdmirror.com/gh/{repo}@main/{path}",
            f"https://gcore.jsdelivr.net/gh/{repo}@main/{path}",
            f"https://cdn.statically.io/gh/{repo}/main/{path}",
            f"https://raw.githubusercontent.com/{repo}/main/{path}"]
pathlib.Path("version.json").write_text(json.dumps({
    "tag": tag, "ios": ios, "android": android, "desktop": desktop,
    "releaseUrl": f"https://github.com/xiaoyuzhou21/htmlshell-ios/releases/tag/{tag}",
    "mirrors": {
        "version": _mirrors("xiaoyuzhou21/htmlshell-ios", "version.json"),
        "appsSource": "https://cdn.jsdelivr.net/gh/xiaoyuzhou21/htmlshell-ios@main/apps.json",
        "appsSourceList": _mirrors("xiaoyuzhou21/htmlshell-ios", "apps.json"),
        "catalog": "https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/catalog.json",
        "catalogList": _mirrors("xiaoyuzhou21/stardock-games", "catalog.json"),
        "packages": "https://cdn.jsdelivr.net/gh/xiaoyuzhou21/stardock-games@main/packages/",
        "packagesList": [u + "packages/" if u.endswith("main/") else u
                         for u in _mirrors("xiaoyuzhou21/stardock-games", "")],
    }}, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(f"versions synced: {tag} iOS {ios} Android {android} Desktop {desktop}")
