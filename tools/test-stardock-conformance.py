#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""test-stardock-conformance — 格式/API 一致性回归测试。

覆盖: 格式向量集全过、API 表面与单一真源一致、仓库示例包
pack --check + 严格校验无 error、打包往返、Node 运行时行为
（永不抛错/未授权 false/撤销即时生效）。用法:
  python3 tools/test-stardock-conformance.py
"""
import glob
import importlib.machinery
import importlib.util
import json
import os
import shutil
import subprocess
import sys
import tempfile

HERE = os.path.dirname(os.path.realpath(__file__))
ROOT = os.path.dirname(HERE)
passed = 0


def ok(cond, label):
    global passed
    if not cond:
        print(f"✗ {label}")
        sys.exit(1)
    passed += 1
    print(f"✓ {label}")


def load_conformance():
    loader = importlib.machinery.SourceFileLoader(
        "conformance", os.path.join(HERE, "check-stardock-conformance.py"))
    spec = importlib.util.spec_from_loader("conformance", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


def main():
    conf = load_conformance()

    # 1) 格式向量集
    spec, results = conf.run_vectors()
    bad = [r["id"] for r in results if not r["ok"]]
    ok(not bad, f"格式向量 {len(results) - len(bad)}/{len(results)} 通过"
                + (f"，失败 {bad}" if bad else ""))
    expects = {r["expect"] for r in results}
    ok(expects == {"valid", "valid-with-warnings", "invalid"},
       "向量覆盖合法/带警告/非法三档")

    # 2) API 表面静态一致
    api_spec, findings = conf.check_api_surface()
    ok(not findings.errors,
       f"API v{api_spec['apiVersion']} 表面与单一真源一致"
       f"（{len(api_spec['capabilityPermission'])} 能力 / "
       f"{len(api_spec['methods'])} 方法）")
    ok(set(api_spec["capabilityPermission"].values()) - {None}
       <= set(conf.PERMISSIONS), "能力映射只引用定版权限枚举")

    # 3) 容器层兜底（向量外情形）
    f, _ = conf.check_zip_bytes(b"not a zip")
    ok(any(i["code"] == "SD-FMT-100" for i in f.errors), "非 ZIP 报 SD-FMT-100")
    big_icon = {"formatVersion": 1, "name": "x", "author": "a",
                "icon": "icon.png", "entry": "index.html"}
    f = conf.strict_validate(big_icon, ["manifest.json", "index.html",
                                        "icon.png"],
                             {"icon.png": conf.MAX_ICON_BYTES + 1})
    ok(any(i["code"] == "SD-FMT-133" for i in f.errors), "图标超 1MB 报 SD-FMT-133")

    # 4) 仓库示例包：基线校验 + 严格校验均无 error
    packs = sorted(glob.glob(os.path.join(ROOT, "examples", "*.stardock")))
    ok(len(packs) >= 10, f"示例包数量 {len(packs)}")
    for p in packs:
        r = subprocess.run([sys.executable,
                            os.path.join(HERE, "pack-stardock"),
                            "--check", p], capture_output=True, text=True)
        ok(r.returncode == 0,
           f"pack --check {os.path.basename(p)}" +
           ("" if r.returncode == 0 else f": {r.stdout}{r.stderr}"))
        findings, _ = conf.check_path(p)
        ok(not findings.errors,
           f"严格校验 {os.path.basename(p)} = {conf.verdict(findings)}")

    # 5) API 示例文件夹严格校验无 error + 打包往返
    for d in ("api-conformance", "api-v2-demo"):
        findings, _ = conf.check_path(os.path.join(ROOT, "examples", d))
        ok(not findings.errors,
           f"examples/{d} 严格校验 = {conf.verdict(findings)}"
           + ("" if not findings.errors else f" {findings.errors}"))
    with tempfile.TemporaryDirectory() as tmp:
        out = os.path.join(tmp, "api-conformance.stardock")
        r = subprocess.run([sys.executable, os.path.join(HERE, "pack-stardock"),
                            os.path.join(ROOT, "examples", "api-conformance"),
                            "-o", out, "--provenance", "source=cli"],
                           capture_output=True, text=True)
        ok(r.returncode == 0, f"打包 api-conformance 往返: {r.stdout.strip()}")
        findings, manifest = conf.check_path(out)
        ok(not findings.errors and manifest["provenance"]["packageSha256"],
           "往返包严格校验通过且带 provenance 哈希")

    # 6) Node 运行时行为（单一真源实测）
    node = shutil.which("node")
    if not node:
        print("– 无 node，跳过运行时行为实测")
    else:
        script = r"""
const { createStarDock } = require(process.argv[1]);
(async () => {
  const assert = (c, m) => { if (!c) { console.error('FAIL', m); process.exit(1); } };
  const SD = createStarDock({ platform: 'desktop', appVersion: '0.0.0',
    permissions: ['storage'], hostCaps: {}, env: {} });
  assert(SD.available === true && SD.version === 2 && SD.apiVersion === 2, 'version');
  const caps = SD.capabilities();
  assert(Object.keys(caps).length === 22 &&
    Object.values(caps).every(v => typeof v === 'boolean'), 'capabilities shape');
  assert(caps.notifications === false && caps.camera === false, 'undeclared caps false');
  assert(await SD.notify({ title: 'x' }) === false, 'denied notify false');
  assert(await SD.requestPermission('telepathy') === false, 'unknown perm false');
  assert(await SD.openExternal('javascript:alert(1)') === false, 'scheme false');
  assert(await SD.openExternal('file:///etc/passwd') === false, 'file scheme false');
  const off = SD.watchLocation(() => {});
  assert(off === false || typeof off === 'function', 'subscription contract');
  if (typeof off === 'function') off();
  const state = await SD.permissionState();
  assert(state && typeof state === 'object', 'permissionState shape');
  assert(SD.device().platform === 'desktop', 'device shape');
  assert(typeof SD.secureStore.backing === 'string', 'backing labelled');
  assert(await SD.db.get('s', 'k') === false, 'db without idb false');
  SD.haptics(); SD.vibrate('bad'); await SD.pickFile(null);
  await SD.saveFile({}); await SD.backgroundSync.register('');
  // 撤销即时生效：宿主实现 notifications 且已授权 -> 撤销后探测变 false
  const SD2 = createStarDock({ platform: 'ios', permissions: ['notifications'],
    hostCaps: { notifications: true }, env: {},
    call: async () => true });
  assert(SD2.capabilities().notifications === true, 'granted cap true');
  SD2._setPermissions([]);
  assert(SD2.capabilities().notifications === false, 'revoke immediate');
  assert(await SD2.notify({ title: 'x' }) === false, 'revoked call false');
  console.log('node behavior ok');
})().catch(e => { console.error(e); process.exit(1); });
"""
        r = subprocess.run([node, "-e", script,
                            os.path.join(ROOT, "api", "stardock-api.js")],
                           capture_output=True, text=True)
        ok(r.returncode == 0 and "node behavior ok" in r.stdout,
           f"Node 运行时行为实测 {r.stdout.strip()} {r.stderr.strip()}")

    print(f"\n全部 {passed} 项通过")
    return 0


if __name__ == "__main__":
    sys.exit(main())
