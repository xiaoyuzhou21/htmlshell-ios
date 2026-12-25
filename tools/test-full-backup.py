#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free, commercial
# use requires the author's written permission.
"""tools/full-backup.py 往返测试：pack -> verify -> unpack -> 对比。"""
import json
import pathlib
import subprocess
import sys
import tempfile

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOOL = ROOT / "tools" / "full-backup.py"


def run(*args):
    subprocess.run([sys.executable, str(TOOL), *args],
                   check=True, capture_output=True, text=True)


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
        cookies = [{"name": "sid", "value": "x", "httpOnly": True}]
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
        assert json.loads((out / "data" / "cookies.json").read_text()) == cookies
        # 非备份包拒绝
        bad = td / "bad.zip"
        import zipfile
        with zipfile.ZipFile(bad, "w") as z:
            z.writestr("index.html", "x")
        r = subprocess.run([sys.executable, str(TOOL), "verify", str(bad)],
                           capture_output=True, text=True)
        assert r.returncode != 0
    print("tools full-backup round-trip OK")


if __name__ == "__main__":
    main()
