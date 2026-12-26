#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free, commercial
# use requires the author's written permission.
"""星坞完整备份命令行工具（格式见 docs/full-backup.md）。

  pack   <站点目录> -o out.sdbackup.zip [--name 名] [--entry index.html]
         [--storage storage.json] [--cookies cookies.json]
  verify <备份包>           校验清单/结构/计数
  unpack <备份包> -o <目录> 解包（拒绝路径穿越）

安全口径与桌面 zip.js / iOS 导入对齐：条目数/单文件/总量限额、
重复与 NFC·小写碰撞、符号链接/特殊文件/加密条目、profile.entry
安全相对路径，解包预检全部通过才落盘，末级 O_EXCL 创建（不跟随
链接、不截断硬链接指向的外部文件）；打包拒绝硬链接文件（防把
站外文件带进备份）。
"""
import argparse
import json
import os
import pathlib
import re
import shutil
import stat
import sys
import tempfile
import time
import unicodedata
import zipfile

FORMAT = "stardock-full-backup"
FORMAT_VERSION = 1
MAX_FILES = 9000
MAX_BYTES = 1024 * 1024 * 1024
# 解包限额：与桌面 zip.js 条目上限对齐；总量 = 打包站点上限 +
# 数据文件上限（storage/cookies/manifest），实际解压量同样封顶。
MAX_ENTRIES = 10000
MAX_FILE_BYTES = MAX_BYTES
MAX_MANIFEST_BYTES = 1024 * 1024
MAX_STORAGE_BYTES = 256 * 1024 * 1024
MAX_COOKIES_BYTES = 16 * 1024 * 1024
MAX_TOTAL_BYTES = (MAX_BYTES + MAX_STORAGE_BYTES + MAX_COOKIES_BYTES
                   + MAX_MANIFEST_BYTES)


def _segments(name):
    """安全相对路径 -> 规范化分段列表；非法返回 None。

    拒绝绝对路径/盘符/反斜杠/NUL 与控制符/.. 分段；空分段与
    '.' 分段规范化掉（'a//./b' -> ['a', 'b']）。"""
    if not isinstance(name, str) or not name:
        return None
    if "\\" in name or "\x00" in name or \
            re.search(r"[\x00-\x1f\x7f]", name):
        return None
    if name.startswith("/") or re.match(r"^[a-zA-Z]:", name):
        return None
    parts = [p for p in name.split("/") if p not in ("", ".")]
    if not parts or ".." in parts:
        return None
    # Windows 剥尾点/空格（'.. ' 即穿越）、冒号=盘符/ADS、保留
    # 设备名不可跨端落盘，与桌面 sanitizeEntryPath 同口径拒绝。
    for seg in parts:
        if ":" in seg or seg.endswith((".", " ")) or re.match(
                r"(?i)^(con|prn|aux|nul|com[1-9]|lpt[1-9])(\.|$)", seg):
            return None
    return parts


def safe_entry(value):
    """profile.entry 校验（R1）：缺省 -> index.html；非法即拒绝，
    返回规范化相对路径，绝不把原样 entry 交给下游拼路径。"""
    if value is None or value == "":
        return "index.html"
    parts = _segments(value)
    if parts is None:
        sys.exit(f"完整备份包的入口页路径不安全，已拒绝: {value!r}")
    return "/".join(parts)


def load_json(path, fallback, cap=MAX_STORAGE_BYTES):
    if not path:
        return fallback
    if os.path.getsize(path) > cap:
        sys.exit(f"JSON 文件过大（>{cap // 1048576}MB）: {path}")
    return json.loads(pathlib.Path(path).read_text(encoding="utf-8"))


def collect_site(site):
    """收集站点文件（相对 POSIX 路径列表 + 总量）：不跟随符号
    链接，硬链接（st_nlink>1，可能指向站外）整包拒绝。"""
    files, total = [], 0
    seen_keys = set()
    for dirpath, dirnames, filenames in os.walk(site, followlinks=False):
        dirnames[:] = sorted(
            d for d in dirnames
            if not os.path.islink(os.path.join(dirpath, d)))
        for fn in sorted(filenames):
            full = os.path.join(dirpath, fn)
            st = os.lstat(full)
            if stat.S_ISLNK(st.st_mode) or not stat.S_ISREG(st.st_mode):
                continue
            rel = os.path.relpath(full, site).replace(os.sep, "/")
            # 打包前验名：反斜杠/尾点/冒号/碰撞名打出的包恢复端
            # 必然整包拒绝，打包时报错好过产出不可恢复的备份。
            parts = _segments(rel)
            if parts is None or "/".join(parts) != rel:
                sys.exit(f"站点含不可跨端落盘的文件名，拒绝备份: {rel}")
            key = _collision_key(parts)
            if key in seen_keys:
                sys.exit(f"站点含大小写/Unicode 规范化碰撞文件名，"
                         f"拒绝备份: {rel}")
            seen_keys.add(key)
            if st.st_nlink > 1:
                sys.exit(f"站点含硬链接文件，拒绝备份"
                         f"（防带出站外文件）: {rel}")
            total += st.st_size
            files.append((rel, full))
            if len(files) > MAX_FILES or total > MAX_BYTES:
                sys.exit("站点超过备份上限（9000 文件 / 1GiB）")
    return files, total


def cmd_pack(args):
    site = pathlib.Path(args.site)
    if not site.is_dir():
        sys.exit(f"站点目录不存在: {site}")
    entry = safe_entry(args.entry)
    files, total = collect_site(str(site))
    if entry not in {rel for rel, _ in files}:
        # 入口必须是站点内真实收集到的普通文件（符号链接入口
        # 不在收集清单里，同样拒绝，避免包内缺入口）。
        sys.exit(f"入口文件不存在于站点（或为符号链接）: {entry}")
    storage = load_json(args.storage, {
        "origin": None, "localStorage": [], "indexedDB": [],
        "cookies": [], "enumeration": "unavailable"})
    cookies = load_json(args.cookies, storage.get("cookies") or [],
                        cap=MAX_COOKIES_BYTES)
    # Cookie 过期统一 expires 毫秒：桌面 Electron 的 expirationDate
    # 是秒，入包前转掉（与 api/backup-core.js normalizeCookie 同口径）
    for c in cookies if isinstance(cookies, list) else []:
        if not isinstance(c, dict):
            continue
        exp = c.get("expires")
        if not (isinstance(exp, (int, float)) and exp > 0):
            ed = c.get("expirationDate")
            if isinstance(ed, (int, float)) and ed > 0:
                c["expires"] = int(ed) if ed > 1e11 else int(round(ed * 1000))
            else:
                c["expires"] = None
        c.pop("expirationDate", None)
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
        # completeness 如实标注：枚举不可用/仅已知名单时 IndexedDB
        # 不算完整；Cookie 只有显式 --cookies 全量文件才算完整，
        # storage 里顺带的可见 Cookie 不冒充全量。
        "completeness": {
            "site": True,
            "localStorage": bool(args.storage),
            "indexedDB": bool(args.storage)
                and storage.get("enumeration") == "databases()",
            "cookies": bool(args.cookies),
            "config": True,
        },
        "notes": ([] if args.storage else
                  ["未提供 --storage，localStorage/IndexedDB 未包含"])
            + ([] if storage.get("enumeration") == "databases()" else
               ["IndexedDB 数据库枚举不可用或仅已知名单，可能未完整导出"])
            + ([] if args.cookies else
               ["未提供 --cookies，Cookie 未全量采集（HttpOnly 等可能缺失）"]),
    }
    if os.path.islink(args.output):
        sys.exit(f"输出路径是符号链接，已拒绝跟随写入: {args.output}")
    out_dir = os.path.dirname(os.path.abspath(args.output))
    fd, tmp_out = tempfile.mkstemp(prefix=".sdbackup-tmp-", dir=out_dir)
    os.close(fd)
    try:
        with zipfile.ZipFile(tmp_out, "w", zipfile.ZIP_DEFLATED) as z:
            z.writestr("backup.json",
                       json.dumps(manifest, ensure_ascii=False, indent=2))
            z.writestr("data/storage.json",
                       json.dumps(storage, ensure_ascii=False))
            z.writestr("data/cookies.json",
                       json.dumps(cookies, ensure_ascii=False, indent=2))
            for rel, full in files:
                # 收集后被换成链接/硬链接也不带出：O_NOFOLLOW
                # 打开后 fstat 复核，读的正是验过的那个 inode
                flags = os.O_RDONLY | getattr(os, "O_NOFOLLOW", 0) \
                    | getattr(os, "O_BINARY", 0)
                fd = os.open(full, flags)
                try:
                    st = os.fstat(fd)
                    if not stat.S_ISREG(st.st_mode) or st.st_nlink > 1:
                        sys.exit(f"打包期间文件变成链接/硬链接，"
                                 f"已中止: {rel}")
                    with os.fdopen(fd, "rb") as fin:
                        fd = None
                        info = zipfile.ZipInfo("www/" + rel)
                        info.compress_type = zipfile.ZIP_DEFLATED
                        info.external_attr = 0o644 << 16
                        with z.open(info, "w") as fout:
                            shutil.copyfileobj(fin, fout, 256 * 1024)
                finally:
                    if fd is not None:
                        os.close(fd)
        os.replace(tmp_out, args.output)
    except BaseException:
        try:
            os.unlink(tmp_out)
        except OSError:
            pass
        raise
    print(f"packed {args.output}: {len(files)} site files, "
          f"{manifest['contents']['localStorageEntries']} localStorage, "
          f"{idb_records} indexedDB records, {len(cookies)} cookies")


def _collision_key(parts):
    return unicodedata.normalize(
        "NFC", "/".join(parts)).lower()


def validate_entries(z):
    """全量校验条目清单（限额/重复·碰撞/穿越/链接/加密），
    返回 [(info, 规范化相对路径)]（仅文件条目）。verify 与
    unpack 共用同一口径，且 unpack 在落盘前先跑完本校验。"""
    infos = z.infolist()
    if len(infos) > MAX_ENTRIES:
        sys.exit(f"备份包条目过多（>{MAX_ENTRIES}），已拒绝")
    files, total = [], 0
    file_keys, dir_keys = {}, {}
    for info in infos:
        name = info.filename
        if info.flag_bits & 0x1:
            sys.exit(f"备份包含 ZIP 加密条目，已拒绝: {name}")
        mode = (info.external_attr >> 16) & 0xFFFF
        if stat.S_ISLNK(mode):
            sys.exit(f"备份包含符号链接条目，已拒绝: {name}")
        if stat.S_IFMT(mode) and not (
                stat.S_ISREG(mode) or stat.S_ISDIR(mode)):
            sys.exit(f"备份包含特殊文件条目，已拒绝: {name}")
        parts = _segments(name)
        if parts is None:
            if info.is_dir() and name.replace("/", "") in ("", "."):
                continue
            sys.exit(f"备份包含非法路径条目，已拒绝: {name}")
        rel = "/".join(parts)
        if info.is_dir():
            for i in range(1, len(parts) + 1):
                dir_rel = "/".join(parts[:i])
                key = _collision_key(parts[:i])
                if key in file_keys:
                    sys.exit(f"备份包路径冲突（文件与目录同名）: {rel}")
                prev = dir_keys.setdefault(key, dir_rel)
                if prev != dir_rel:
                    sys.exit(f"备份包含大小写/Unicode 规范化碰撞"
                             f"的目录，已拒绝: {prev} 与 {dir_rel}")
            continue
        key = _collision_key(parts)
        if key in file_keys:
            sys.exit(f"备份包含重复/大小写·Unicode 规范化碰撞"
                     f"条目，已拒绝: {file_keys[key]} 与 {rel}")
        if key in dir_keys:
            sys.exit(f"备份包路径冲突（文件与目录同名）: {rel}")
        for i in range(1, len(parts)):
            dir_rel = "/".join(parts[:i])
            dkey = _collision_key(parts[:i])
            if dkey in file_keys:
                sys.exit(f"备份包路径冲突（文件与目录同名）: {rel}")
            prev = dir_keys.setdefault(dkey, dir_rel)
            if prev != dir_rel:
                sys.exit(f"备份包含大小写/Unicode 规范化碰撞"
                         f"的目录，已拒绝: {prev} 与 {dir_rel}")
        file_keys[key] = rel
        if info.file_size > MAX_FILE_BYTES:
            sys.exit(f"备份包单文件过大: {rel}")
        total += info.file_size
        if total > MAX_TOTAL_BYTES:
            sys.exit(f"备份包解压总量过大"
                     f"（>{MAX_TOTAL_BYTES // 1048576}MB），已拒绝")
        files.append((info, rel))
    return files


def read_capped(z, info, cap, what):
    with z.open(info) as f:
        raw = f.read(cap + 1)
    if len(raw) > cap:
        sys.exit(f"{what} 过大（>{cap // 1024}KB），已拒绝")
    return raw


def read_manifest(z, files):
    by_rel = {rel: info for info, rel in files}
    if "backup.json" not in by_rel:
        sys.exit("不是星坞完整备份包（缺 backup.json）")
    raw = read_capped(z, by_rel["backup.json"],
                      MAX_MANIFEST_BYTES, "backup.json")
    try:
        manifest = json.loads(raw.decode("utf-8-sig"))
    except (ValueError, UnicodeDecodeError):
        sys.exit("不是星坞完整备份包（backup.json 不是有效 JSON）")
    if not isinstance(manifest, dict):
        sys.exit("不是星坞完整备份包（backup.json 不是 JSON 对象）")
    if manifest.get("format") != FORMAT:
        sys.exit("不是星坞完整备份包（format 不符）")
    if manifest.get("formatVersion") != FORMAT_VERSION:
        sys.exit(f"formatVersion 不支持: {manifest.get('formatVersion')}")
    profile = manifest.get("profile")
    if profile is not None and not isinstance(profile, dict):
        sys.exit("完整备份包 profile 不是对象，已拒绝")
    entry = safe_entry((profile or {}).get("entry"))
    manifest.setdefault("profile", {})["entry"] = entry
    return manifest


def cmd_verify(args):
    with zipfile.ZipFile(args.package) as z:
        files = validate_entries(z)
        manifest = read_manifest(z, files)
        by_rel = {rel: info for info, rel in files}
        for required in ("data/storage.json", "data/cookies.json"):
            if required not in by_rel:
                sys.exit(f"备份包缺 {required}")
        www = [rel for _, rel in files if rel.startswith("www/")]
        if not www:
            sys.exit("备份包缺 www/ 站点文件")
        entry = manifest["profile"]["entry"]
        if f"www/{entry}" not in by_rel:
            sys.exit(f"备份包缺入口 www/{entry}")
        storage = json.loads(read_capped(
            z, by_rel["data/storage.json"],
            MAX_STORAGE_BYTES, "data/storage.json"))
        cookies = json.loads(read_capped(
            z, by_rel["data/cookies.json"],
            MAX_COOKIES_BYTES, "data/cookies.json"))
        if not isinstance(storage, dict) or not isinstance(cookies, list):
            sys.exit("备份包 data/storage.json 或 data/cookies.json 结构非法")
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
    if dest.is_symlink():
        sys.exit(f"输出目录是符号链接，已拒绝跟随写入: {dest}")
    if dest.exists() and not dest.is_dir():
        sys.exit(f"输出路径已存在且不是目录: {dest}")
    with zipfile.ZipFile(args.package) as z:
        # 先全量校验（限额/重复/穿越/链接/entry），再预检落盘
        # 目标，最后才写任何文件：拒绝时不留半成品、不动外部文件。
        files = validate_entries(z)
        manifest = read_manifest(z, files)
        # 与 verify 同口径的目录真实性：缺 www/入口/data 的包
        # unpack 也拒绝，不出现 verify 拒、unpack 放行的落差。
        by_rel = {rel for _, rel in files}
        for required in ("data/storage.json", "data/cookies.json"):
            if required not in by_rel:
                sys.exit(f"备份包缺 {required}")
        if not any(rel.startswith("www/") for rel in by_rel):
            sys.exit("备份包缺 www/ 站点文件")
        entry = manifest["profile"]["entry"]
        if f"www/{entry}" not in by_rel:
            sys.exit(f"备份包缺入口 www/{entry}")
        targets = []
        for info, rel in files:
            parts = rel.split("/")
            cur = dest
            for seg in parts[:-1]:
                cur = cur / seg
                if cur.is_symlink() or \
                        (cur.exists() and not cur.is_dir()):
                    sys.exit(f"输出路径父级是符号链接/非目录，"
                             f"已拒绝写入: {rel}")
            target = dest.joinpath(*parts)
            if target.is_symlink():
                sys.exit(f"输出目标是符号链接，已拒绝跟随写入: {rel}")
            if target.exists():
                st = target.lstat()
                if not stat.S_ISREG(st.st_mode):
                    sys.exit(f"输出目标不是普通文件，已拒绝写入: {rel}")
                if st.st_nlink > 1:
                    sys.exit(f"输出目标是硬链接，已拒绝截断"
                             f"其指向的外部文件: {rel}")
            targets.append((info, rel, target))
        dest.mkdir(parents=True, exist_ok=True)
        written = 0
        for info, rel, target in targets:
            # 逐级建父目录并复核不是链接（预检后被换入也拦）
            cur = dest
            for seg in rel.split("/")[:-1]:
                cur = cur / seg
                cur.mkdir(exist_ok=True)
                if cur.is_symlink() or not cur.is_dir():
                    sys.exit(f"输出路径父级异常，已拒绝写入: {rel}")
            if target.exists():
                # 已预检为普通文件且 st_nlink==1：先摘名再 O_EXCL
                # 创建，绝不原地截断（硬链接竞态也写不穿）。
                target.unlink()
            flags = os.O_WRONLY | os.O_CREAT | os.O_EXCL
            flags |= getattr(os, "O_NOFOLLOW", 0) | \
                getattr(os, "O_BINARY", 0)
            fd = os.open(target, flags, 0o644)
            try:
                with z.open(info) as fin, os.fdopen(fd, "wb") as fout:
                    fd = None
                    while True:
                        chunk = fin.read(256 * 1024)
                        if not chunk:
                            break
                        written += len(chunk)
                        if written > MAX_TOTAL_BYTES:
                            fout.close()
                            target.unlink(missing_ok=True)
                            sys.exit("实际解压总量过大，已中止")
                        fout.write(chunk)
            except BaseException:
                if fd is not None:
                    os.close(fd)
                raise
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
