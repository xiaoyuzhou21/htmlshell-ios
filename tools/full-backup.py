#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free, commercial
# use requires the author's written permission.
"""星坞完整备份命令行工具（格式见 docs/full-backup.md）。

  pack   <站点目录> -o out.sdbackup.zip [--name 名] [--entry index.html]
         [--storage storage.json] [--cookies cookies.json]
  verify <备份包>           校验清单/结构/计数
  unpack <备份包> -o <目录> 解包（拒绝路径穿越）
"""
import argparse
import json
import pathlib
import sys
import time
import zipfile

FORMAT = "stardock-full-backup"
FORMAT_VERSION = 1
MAX_FILES = 9000
MAX_BYTES = 1024 * 1024 * 1024


def load_json(path, fallback):
    if not path:
        return fallback
    return json.loads(pathlib.Path(path).read_text(encoding="utf-8"))


def cmd_pack(args):
    site = pathlib.Path(args.site)
    if not site.is_dir():
        sys.exit(f"站点目录不存在: {site}")
    entry = args.entry or "index.html"
    if not (site / entry).is_file():
        sys.exit(f"入口文件不存在: {entry}")
    storage = load_json(args.storage, {
        "origin": None, "localStorage": [], "indexedDB": [],
        "cookies": [], "enumeration": "unavailable"})
    cookies = load_json(args.cookies, storage.get("cookies") or [])
    files = []
    total = 0
    for p in sorted(site.rglob("*")):
        if p.is_symlink() or not p.is_file():
            continue
        total += p.stat().st_size
        files.append(p)
        if len(files) > MAX_FILES or total > MAX_BYTES:
            sys.exit("站点超过备份上限（9000 文件 / 1GiB）")
    idb_records = sum(
        len(s.get("records") or [])
        for d in storage.get("indexedDB") or []
        for s in d.get("stores") or [])
    manifest = {
        "format": FORMAT,
        "formatVersion": FORMAT_VERSION,
        "exportedAt": int(time.time() * 1000),
        "sourcePlatform": "cli",
        "appVersion": None,
        "profile": {"name": args.name or site.name, "entry": entry},
        "contents": {
            "siteFiles": len(files), "siteBytes": total,
            "localStorageEntries": len(storage.get("localStorage") or []),
            "indexedDBDatabases": len(storage.get("indexedDB") or []),
            "indexedDBRecords": idb_records,
            "cookies": len(cookies),
            "indexedDBEnumeration": storage.get("enumeration",
                                                "unavailable"),
        },
        "completeness": {
            "site": True,
            "localStorage": bool(args.storage),
            "indexedDB": bool(args.storage),
            "cookies": bool(args.cookies or storage.get("cookies")),
            "config": True,
        },
        "notes": ([] if args.storage else
                  ["未提供 --storage，localStorage/IndexedDB 未包含"]),
    }
    with zipfile.ZipFile(args.output, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("backup.json",
                   json.dumps(manifest, ensure_ascii=False, indent=2))
        z.writestr("data/storage.json",
                   json.dumps(storage, ensure_ascii=False))
        z.writestr("data/cookies.json",
                   json.dumps(cookies, ensure_ascii=False, indent=2))
        for p in files:
            z.write(p, "www/" + p.relative_to(site).as_posix())
    print(f"packed {args.output}: {len(files)} site files, "
          f"{manifest['contents']['localStorageEntries']} localStorage, "
          f"{idb_records} indexedDB records, {len(cookies)} cookies")


def read_manifest(z):
    try:
        manifest = json.loads(z.read("backup.json"))
    except KeyError:
        sys.exit("不是星坞完整备份包（缺 backup.json）")
    if manifest.get("format") != FORMAT:
        sys.exit("不是星坞完整备份包（format 不符）")
    if manifest.get("formatVersion") != FORMAT_VERSION:
        sys.exit(f"formatVersion 不支持: {manifest.get('formatVersion')}")
    return manifest


def cmd_verify(args):
    with zipfile.ZipFile(args.package) as z:
        manifest = read_manifest(z)
        names = z.namelist()
        for required in ("data/storage.json", "data/cookies.json"):
            if required not in names:
                sys.exit(f"备份包缺 {required}")
        www = [n for n in names if n.startswith("www/") and not n.endswith("/")]
        if not www:
            sys.exit("备份包缺 www/ 站点文件")
        entry = (manifest.get("profile") or {}).get("entry", "index.html")
        if f"www/{entry}" not in names:
            sys.exit(f"备份包缺入口 www/{entry}")
        storage = json.loads(z.read("data/storage.json"))
        cookies = json.loads(z.read("data/cookies.json"))
        bad = z.testzip()
        if bad:
            sys.exit(f"ZIP CRC 校验失败: {bad}")
    c = manifest.get("contents") or {}
    print(f"OK {args.package}: platform={manifest.get('sourcePlatform')} "
          f"name={(manifest.get('profile') or {}).get('name')} "
          f"siteFiles={len(www)} "
          f"localStorage={len(storage.get('localStorage') or [])} "
          f"indexedDB={len(storage.get('indexedDB') or [])}db "
          f"cookies={len(cookies)} manifestContents={c}")


def cmd_unpack(args):
    dest = pathlib.Path(args.output)
    dest.mkdir(parents=True, exist_ok=True)
    root = dest.resolve()
    with zipfile.ZipFile(args.package) as z:
        read_manifest(z)
        for info in z.infolist():
            name = info.filename.replace("\\", "/")
            if name.endswith("/"):
                continue
            target = (root / name).resolve()
            if root not in target.parents and target != root:
                sys.exit(f"路径穿越已拒绝: {name}")
            target.parent.mkdir(parents=True, exist_ok=True)
            target.write_bytes(z.read(info))
    print(f"unpacked to {dest}")


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("pack")
    p.add_argument("site")
    p.add_argument("-o", "--output", required=True)
    p.add_argument("--name")
    p.add_argument("--entry")
    p.add_argument("--storage")
    p.add_argument("--cookies")
    p.set_defaults(fn=cmd_pack)
    p = sub.add_parser("verify")
    p.add_argument("package")
    p.set_defaults(fn=cmd_verify)
    p = sub.add_parser("unpack")
    p.add_argument("package")
    p.add_argument("-o", "--output", required=True)
    p.set_defaults(fn=cmd_unpack)
    args = ap.parse_args()
    args.fn(args)


if __name__ == "__main__":
    main()
