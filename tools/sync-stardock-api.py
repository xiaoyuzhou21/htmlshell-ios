#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free, commercial
# use requires the author's written permission.
"""Sync the canonical StarDock API JS (api/) into each platform bundle.

api/stardock-api.js + api/permission-core.js + api/backup-core.js are
the single source of truth for window.StarDock v2, the fine-grained
permission model and the full-backup storage core.
Each platform ships a byte-identical copy where its loader expects it:

  desktop/                                  Electron guest-preload require
  docs/pwa/                                 PWA <script src>
  android/app/src/main/assets/              WebView evaluateJavascript
  ios/www/                                  WKUserScript (bundled www/)

Run after editing api/*.js; desktop/test/stardock-api-v2-test.js
fails when a copy drifts. --check verifies without writing.
"""
import hashlib
import shutil
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
FILES = ["stardock-api.js", "permission-core.js", "backup-core.js"]
TARGETS = [
    ROOT / "desktop",
    ROOT / "docs" / "pwa",
    ROOT / "android" / "app" / "src" / "main" / "assets",
    ROOT / "ios" / "www",
]


def digest(p: Path) -> str:
    return hashlib.sha256(p.read_bytes()).hexdigest()


def main() -> int:
    check = "--check" in sys.argv
    drift = 0
    for name in FILES:
        src = ROOT / "api" / name
        for target in TARGETS:
            dst = target / name
            if check:
                if not dst.exists() or digest(dst) != digest(src):
                    print(f"DRIFT {dst.relative_to(ROOT)}")
                    drift += 1
            else:
                target.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(src, dst)
                print(f"synced {dst.relative_to(ROOT)}")
    if check and drift:
        print(f"{drift} copy(ies) out of sync; run tools/sync-stardock-api.py")
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
