#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free, commercial
# use requires the author's written permission.
"""tools/full-backup.py 测试：往返 + 路径穿越/限额/重复/硬链接防护。"""
import importlib.machinery
import importlib.util
import json
import os
import pathlib
import subprocess
import sys
import tempfile
import unicodedata
import zipfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOOL = ROOT / "tools" / "full-backup.py"


def run(*args):
    subprocess.run([sys.executable, str(TOOL), *args],
                   check=True, capture_output=True, text=True)


def run_fail(*args):
    r = subprocess.run([sys.executable, str(TOOL), *args],
                       capture_output=True, text=True)
    assert r.returncode != 0, (args, r.stdout, r.stderr)
    return r


def load_module():
    loader = importlib.machinery.SourceFileLoader(
        "full_backup_tool", str(TOOL))
    spec = importlib.util.spec_from_loader("full_backup_tool", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


def make_backup(path, entry="index.html", extra=(), manifest_extra=None):
    manifest = {
        "format": "stardock-full-backup", "formatVersion": 1,
        "exportedAt": 0, "sourcePlatform": "test", "appVersion": None,
        "profile": {"name": "测试", "entry": entry},
        "contents": {}, "completeness": {}, "notes": [],
    }
    if manifest_extra:
        manifest.update(manifest_extra)
    with zipfile.ZipFile(path, "w") as z:
        z.writestr("backup.json", json.dumps(manifest))
        z.writestr("data/storage.json", "{}")
        z.writestr("data/cookies.json", "[]")
        z.writestr("www/index.html", "<h1>星坞</h1>")
        for name, data in extra:
            z.writestr(name, data)
    return path


def main():
    with tempfile.TemporaryDirectory() as td:
        td = pathlib.Path(td)
        site = td / "site"
        (site / "assets").mkdir(parents=True)
        (site / "index.html").write_text("<h1>星坞</h1>", encoding="utf-8")
        (site / "assets" / "a.txt").write_text("asset", encoding="utf-8")
        storage = {
            "origin": "app://p-test",
            "localStorage": [["save", '{"level":7}']],
            "indexedDB": [{"name": "db", "version": 1, "stores": [
                {"name": "kv", "keyPath": None, "autoIncrement": False,
                 "indexes": [], "records": [{"key": "k", "value": 1}]}]}],
            "cookies": [], "enumeration": "databases()",
        }
        cookies = [{"name": "sid", "value": "x", "httpOnly": True,
                    "expirationDate": 1893456000}]  # 桌面秒，入包转 expires 毫秒
        (td / "storage.json").write_text(json.dumps(storage))
        (td / "cookies.json").write_text(json.dumps(cookies))
        pkg = td / "app.sdbackup.zip"
        run("pack", str(site), "-o", str(pkg), "--name", "测试应用",
            "--storage", str(td / "storage.json"),
            "--cookies", str(td / "cookies.json"))
        run("verify", str(pkg))
        out = td / "out"
        run("unpack", str(pkg), "-o", str(out))
        assert (out / "www" / "index.html").read_text(
            encoding="utf-8") == "<h1>星坞</h1>"
        assert (out / "www" / "assets" / "a.txt").read_text() == "asset"
        manifest = json.loads((out / "backup.json").read_text())
        assert manifest["format"] == "stardock-full-backup"
        assert manifest["contents"]["localStorageEntries"] == 1
        assert manifest["contents"]["indexedDBRecords"] == 1
        assert manifest["contents"]["cookies"] == 1
        assert json.loads((out / "data" / "storage.json").read_text()) == storage
        packed_cookies = json.loads((out / "data" / "cookies.json").read_text())
        assert packed_cookies == [{"name": "sid", "value": "x",
                                   "httpOnly": True, "expires": 1893456000000}], packed_cookies
        assert manifest["completeness"] == {
            "site": True, "localStorage": True, "indexedDB": True,
            "cookies": True, "config": True}, manifest["completeness"]
        # 非备份包拒绝
        bad = td / "bad.zip"
        with zipfile.ZipFile(bad, "w") as z:
            z.writestr("index.html", "x")
        run_fail("verify", str(bad))

        # --- R1: profile.entry 穿越/绝对/反斜杠，verify+unpack 都拒 ---
        for i, evil_entry in enumerate((
                "../../outside.html", "/etc/passwd", "a\\..\\b.html",
                "..\\outside.html", "C:/evil.html", ".. /outside.html",
                "index.html:ads", "CON.html")):
            evil = make_backup(td / f"evil-entry-{i}.zip", entry=evil_entry)
            run_fail("verify", str(evil))
            dest = td / f"evil-out-{i}"
            run_fail("unpack", str(evil), "-o", str(dest))
            assert not dest.exists(), evil_entry
        # entry 指向包内不存在文件
        run_fail("verify", str(make_backup(
            td / "missing-entry.zip", entry="nope.html")))
        run_fail("unpack", str(make_backup(
            td / "missing-entry2.zip", entry="nope.html")),
            "-o", str(td / "missing-out"))
        # pack 时 entry 穿越直接拒绝
        run_fail("pack", str(site), "-o", str(td / "x.zip"),
                 "--entry", "../../etc/passwd")

        # --- 重复 / 大小写 / NFC-NFD 碰撞 ---
        dup = td / "dup.zip"
        with zipfile.ZipFile(dup, "w") as z:
            z.writestr("backup.json", json.dumps({
                "format": "stardock-full-backup", "formatVersion": 1,
                "profile": {"name": "x", "entry": "index.html"}}))
            z.writestr("data/storage.json", "{}")
            z.writestr("data/cookies.json", "[]")
            z.writestr("www/index.html", "one")
            z.writestr("www/index.html", "two")
        run_fail("verify", str(dup))
        run_fail("unpack", str(dup), "-o", str(td / "dup-out"))
        run_fail("verify", str(make_backup(
            td / "case.zip",
            extra=[("www/A.txt", "1"), ("www/a.txt", "2")])))
        nfc = unicodedata.normalize("NFC", "www/café.txt")
        nfd = unicodedata.normalize("NFD", "www/café.txt")
        assert nfc != nfd
        run_fail("verify", str(make_backup(
            td / "nfc.zip", extra=[(nfc, "1"), (nfd, "2")])))

        # --- 符号链接条目 / 路径穿越条目 ---
        link_pkg = td / "link-entry.zip"
        with zipfile.ZipFile(link_pkg, "w") as z:
            z.writestr("backup.json", json.dumps({
                "format": "stardock-full-backup", "formatVersion": 1,
                "profile": {"name": "x", "entry": "index.html"}}))
            z.writestr("data/storage.json", "{}")
            z.writestr("data/cookies.json", "[]")
            z.writestr("www/index.html", "x")
            info = zipfile.ZipInfo("www/leak")
            info.external_attr = (0o120777 << 16)
            z.writestr(info, "/etc/passwd")
        run_fail("verify", str(link_pkg))
        run_fail("verify", str(make_backup(
            td / "traversal.zip", extra=[("../evil.txt", "evil")])))
        assert not (td / "evil.txt").exists()

        # --- 限额（模块级收紧上限验证校验逻辑本身） ---
        fb = load_module()
        good = make_backup(td / "good.zip",
                           extra=[("www/big.txt", "x" * 4096)])
        with zipfile.ZipFile(good) as z:
            assert len(fb.validate_entries(z)) == 5
        fb.MAX_TOTAL_BYTES = 1024
        try:
            with zipfile.ZipFile(good) as z:
                fb.validate_entries(z)
            raise AssertionError("总量限额未生效")
        except SystemExit:
            pass
        fb.MAX_TOTAL_BYTES = 10 ** 12
        fb.MAX_ENTRIES = 3
        try:
            with zipfile.ZipFile(good) as z:
                fb.validate_entries(z)
            raise AssertionError("条目数限额未生效")
        except SystemExit:
            pass

        # --- unpack 落盘防护：dest 链接 / 父级链接 / 硬链接目标 ---
        good = make_backup(td / "good2.zip",
                           extra=[("www/aaa.txt", "first")])
        real_out = td / "real-out"
        real_out.mkdir()
        link_out = td / "link-out"
        link_out.symlink_to(real_out, target_is_directory=True)
        run_fail("unpack", str(good), "-o", str(link_out))
        assert list(real_out.iterdir()) == []

        outside = td / "outside-keep.txt"
        outside.write_text("keep-me")
        dest = td / "hardlink-out"
        (dest / "www").mkdir(parents=True)
        try:
            os.link(outside, dest / "www" / "index.html")
        except OSError:
            pass
        else:
            run_fail("unpack", str(good), "-o", str(dest))
            assert outside.read_text() == "keep-me"
            # 预检先于写入：aaa.txt / backup.json 不应落盘
            assert not (dest / "www" / "aaa.txt").exists()
            assert not (dest / "backup.json").exists()

        outside_dir = td / "outside-dir"
        outside_dir.mkdir()
        dest2 = td / "parent-link-out"
        dest2.mkdir()
        (dest2 / "www").symlink_to(outside_dir, target_is_directory=True)
        run_fail("unpack", str(good), "-o", str(dest2))
        assert list(outside_dir.iterdir()) == []

        # --- pack 拒硬链接站点文件（站外内容不进包） ---
        outside_secret = td / "outside-secret.txt"
        outside_secret.write_text("secret")
        site2 = td / "site2"
        site2.mkdir()
        (site2 / "index.html").write_text("<h1>x</h1>")
        try:
            os.link(outside_secret, site2 / "leak.txt")
        except OSError:
            pass
        else:
            run_fail("pack", str(site2), "-o", str(td / "leak.zip"))
            assert not (td / "leak.zip").exists()
    print("tools full-backup round-trip + traversal guards OK")


if __name__ == "__main__":
    main()
