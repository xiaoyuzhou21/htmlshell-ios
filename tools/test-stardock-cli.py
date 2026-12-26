#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""stardock-cli / stardock-mcp 自测（零依赖，unittest）。

运行: python3 tools/test-stardock-cli.py [-v]
覆盖: 权限推断 / manifest 生成 / 自动检查（兼容/体积/安全）/ 打包闭环 /
二维码与桌面实现逐格比对 / 一次性预览服务 / 分享链接 / MCP 协议 /
inspect-diff-verify-doctor / 资源上限与符号链接派生路径防护。
"""
import importlib.machinery
import importlib.util
import io
import json
import os
import shutil
import subprocess
import sys
import tempfile
import unittest
import urllib.error
import urllib.request
import zipfile
from contextlib import redirect_stdout

HERE = os.path.dirname(os.path.realpath(__file__))
ROOT = os.path.dirname(HERE)


def load_cli():
    loader = importlib.machinery.SourceFileLoader(
        "stardock_cli", os.path.join(HERE, "stardock-cli"))
    spec = importlib.util.spec_from_loader("stardock_cli", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


cli = load_cli()

GOOD_HTML = """<!DOCTYPE html><html lang="zh-CN"><head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
<meta name="description" content="测试应用">
<meta name="theme-color" content="#0B2A4A">
<title>测试星</title>
<style>body{padding-top:env(safe-area-inset-top)} button:active{opacity:.7}</style>
</head><body><button id="b">开始</button><script>
localStorage.setItem('k','1');
document.getElementById('b').onclick = () => {
  if (window.StarDockLAN) window.StarDockLAN.broadcast({hi:1});
};
</script></body></html>
"""


def make_project(tmp, html=GOOD_HTML, extra=None, manifest=None):
    folder = os.path.join(tmp, "app")
    os.makedirs(folder, exist_ok=True)
    with open(os.path.join(folder, "index.html"), "w", encoding="utf-8") as f:
        f.write(html)
    for name, content in (extra or {}).items():
        path = os.path.join(folder, name)
        os.makedirs(os.path.dirname(path), exist_ok=True)
        mode = "wb" if isinstance(content, bytes) else "w"
        with open(path, mode) as f:
            f.write(content)
    if manifest is not None:
        with open(os.path.join(folder, "manifest.json"), "w",
                  encoding="utf-8") as f:
            json.dump(manifest, f, ensure_ascii=False)
    return folder


class InferTest(unittest.TestCase):
    def infer(self, html):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, html)
            return cli.infer_permissions(cli.load_project(folder))

    def test_basic_permissions_with_evidence(self):
        found = self.infer(GOOD_HTML)
        self.assertEqual(set(found), {"lan", "storage"})
        self.assertEqual(found["lan"][0]["file"], "index.html")
        self.assertGreater(found["lan"][0]["line"], 1)

    def test_getusermedia_video_only_is_camera(self):
        found = self.infer("<script>navigator.mediaDevices.getUserMedia"
                           "({video:true})</script>")
        self.assertIn("camera", found)
        self.assertNotIn("microphone", found)

    def test_getusermedia_audio_only_is_microphone(self):
        found = self.infer("<script>getUserMedia({audio:true})</script>")
        self.assertIn("microphone", found)
        self.assertNotIn("camera", found)

    def test_sensitive_and_network(self):
        found = self.infer(
            "<script>navigator.geolocation.getCurrentPosition(()=>{});"
            "fetch('https://example.com/api');"
            "navigator.clipboard.writeText('x');"
            "Notification.requestPermission();</script>")
        self.assertTrue({"location", "network", "clipboard",
                         "notifications"} <= set(found))

    def test_readme_mentions_are_not_usage(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, "<html></html>", extra={
                "README.md": "本应用不用 localStorage 也不用 StarDockLAN"})
            self.assertEqual(cli.infer_permissions(cli.load_project(folder)), {})


class ManifestTest(unittest.TestCase):
    def test_generate_from_content_no_invented_author(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, extra={"icon.png": b"\x89PNG"})
            manifest, notes = cli.build_manifest(cli.load_project(folder))
            self.assertEqual(manifest["name"], "测试星")
            self.assertEqual(manifest["description"], "测试应用")
            self.assertEqual(manifest["themeColor"], "#0B2A4A")
            self.assertEqual(manifest["icon"], "icon.png")
            self.assertEqual(manifest["permissions"], ["lan", "storage"])
            self.assertTrue(manifest["lan"]["supported"])
            self.assertNotIn("author", manifest)
            self.assertNotIn("id", manifest)

    def test_merge_preserves_declared_permissions(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, manifest={
                "formatVersion": 1, "name": "旧名", "version": "2.0.0",
                "author": "小明", "permissions": ["storage", "camera"]})
            manifest, _ = cli.build_manifest(cli.load_project(folder))
            self.assertEqual(manifest["name"], "旧名")
            self.assertEqual(manifest["author"], "小明")
            self.assertEqual(set(manifest["permissions"]),
                             {"lan", "storage", "camera"})
            exact, _ = cli.build_manifest(cli.load_project(folder),
                                          exact_permissions=True)
            self.assertEqual(set(exact["permissions"]), {"lan", "storage"})


class CheckTest(unittest.TestCase):
    def check(self, html=GOOD_HTML, **kw):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, html, **kw)
            return cli.check_project(cli.load_project(folder))

    def codes(self, report, level=None):
        return {f["code"] for f in report["findings"]
                if level is None or f["level"] == level}

    def test_good_project_passes_after_manifest(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            proj = cli.load_project(folder)
            manifest, _ = cli.build_manifest(proj)
            report = cli.check_project(proj, effective_manifest=manifest)
            self.assertTrue(report["ok"], report["findings"])
            self.assertGreaterEqual(report["score"], 90)

    def test_undeclared_sensitive_permission_is_error(self):
        report = self.check(
            GOOD_HTML.replace("</script>",
                              "navigator.geolocation.getCurrentPosition(()=>{});</script>"),
            manifest={"formatVersion": 1, "name": "x",
                      "permissions": ["lan", "storage"]})
        self.assertIn("permission-undeclared", self.codes(report, "error"))
        self.assertFalse(report["ok"])

    def test_compat_and_security_findings(self):
        html = """<html><head><title>x</title>
        <script src="https://cdn.example.com/lib.js"></script>
        <script src="http://cdn.example.com/old.js"></script>
        <script src="missing.js"></script></head><body>
        <script>eval(location.hash); el.innerHTML = location.search;
        const k = "sk-1234567890abcdefghijklmnopqrst";</script>
        <iframe src="https://example.com"></iframe></body></html>"""
        report = self.check(html, manifest={
            "formatVersion": 1, "name": "x", "permissions": ["network"]})
        codes = self.codes(report)
        for expected in ("compat-viewport", "compat-external",
                         "compat-mixed-content", "ref-missing",
                         "sec-eval", "sec-innerhtml", "sec-secret",
                         "sec-iframe", "sec-sri"):
            self.assertIn(expected, codes, expected)
        # 密钥不得回显在报告里
        self.assertNotIn("sk-1234567890", json.dumps(report))

    def test_oversize_icon_and_secret_file(self):
        report = self.check(extra={"icon.png": b"x" * (1024 * 1024 + 1),
                                   ".env": "TOKEN=abc"},
                            manifest={"formatVersion": 1, "name": "x",
                                      "icon": "icon.png",
                                      "permissions": ["lan", "storage"]})
        self.assertIn("manifest-icon", self.codes(report, "error"))
        self.assertIn("sec-secret-file", self.codes(report, "error"))

    def test_missing_manifest_baseline(self):
        report = self.check()
        self.assertIn("manifest-missing", self.codes(report, "warn"))
        self.assertEqual(report["declaredPermissions"], ["network", "storage"])


class PackTest(unittest.TestCase):
    def test_pack_folder_without_manifest_full_loop(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            out = os.path.join(tmp, "测试星.stardock")
            with redirect_stdout(io.StringIO()):
                out_path, report = cli.pack_project(
                    folder, out=out, author="小明",
                    provenance_source="ai-skill")
            self.assertTrue(os.path.isfile(out_path))
            with zipfile.ZipFile(out_path) as z:
                manifest = json.loads(z.read("manifest.json"))
            self.assertEqual(manifest["permissions"], ["lan", "storage"])
            self.assertEqual(manifest["provenance"]["source"], "ai-skill")
            self.assertEqual(manifest["provenance"]["author"], "小明")
            self.assertEqual(len(manifest["provenance"]["packageSha256"]), 64)
            # 官方校验工具复核
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "pack-stardock"),
                 "--check", out_path], capture_output=True, text=True)
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            # 本工具检查打包产物也应通过
            self.assertTrue(cli.check_project(
                cli.load_project(out_path))["ok"])

    def test_pack_single_html(self):
        with tempfile.TemporaryDirectory() as tmp:
            single = os.path.join(tmp, "solo.html")
            with open(single, "w", encoding="utf-8") as f:
                f.write(GOOD_HTML)
            out = os.path.join(tmp, "solo.stardock")
            with redirect_stdout(io.StringIO()):
                cli.pack_project(single, out=out)
            with zipfile.ZipFile(out) as z:
                self.assertIn("index.html", z.namelist())
                manifest = json.loads(z.read("manifest.json"))
            self.assertEqual(manifest["entry"], "index.html")

    def test_pack_refuses_on_check_errors(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(
                tmp, "<html><body><script>eval('1')</script></body></html>")
            with redirect_stdout(io.StringIO()):
                with self.assertRaises(ValueError):
                    cli.pack_project(folder, out=os.path.join(tmp, "x.stardock"))

    def test_tampered_package_hash_detected(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            out = os.path.join(tmp, "a.stardock")
            with redirect_stdout(io.StringIO()):
                cli.pack_project(folder, out=out)
            tampered = os.path.join(tmp, "b.stardock")
            with zipfile.ZipFile(out) as zin, \
                    zipfile.ZipFile(tampered, "w") as zout:
                for item in zin.infolist():
                    data = zin.read(item.filename)
                    if item.filename == "index.html":
                        data += b"<!-- tampered -->"
                    zout.writestr(item.filename, data)
            report = cli.check_project(cli.load_project(tampered))
            self.assertIn("provenance-hash",
                          {f["code"] for f in report["findings"]})


class EncryptPackTest(unittest.TestCase):
    """作者可选的加密分发：CLI pack/dev 与 MCP pack/dev 暴露 --encrypt/
    --key-out（encrypt/keyOut），自动 provenance 水印、密钥分离交付、
    密钥禁止打进包。默认不加密行为不变。"""

    MARKER = "ENCRYPT_MARKER_正文"

    def make_marked(self, tmp):
        return make_project(
            tmp, GOOD_HTML.replace("开始", self.MARKER))

    def test_cli_pack_encrypt_key_separate_and_watermark(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = self.make_marked(tmp)
            keys = os.path.join(tmp, "keys")
            os.makedirs(keys)
            out = os.path.join(tmp, "app.stardock")
            key_out = os.path.join(keys, "app.key")
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "stardock-cli"),
                 "pack", folder, "-o", out, "--author", "小明",
                 "--encrypt", "--key-out", key_out, "--json"],
                capture_output=True, text=True, cwd=tmp, timeout=60)
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            result = json.loads(proc.stdout)
            enc = result["encryption"]
            self.assertTrue(enc["encrypted"])
            self.assertEqual(enc["keyFile"], key_out)
            self.assertIn("分开交付", enc["note"])
            self.assertTrue(os.path.isfile(key_out))
            if os.name == "posix":
                self.assertEqual(
                    os.stat(key_out).st_mode & 0o777, 0o600)
            with open(key_out, encoding="utf-8") as f:
                key_meta = json.load(f)
            with zipfile.ZipFile(out) as z:
                names = z.namelist()
                manifest = json.loads(z.read("manifest.json"))
            self.assertFalse(any(n.endswith(".key") for n in names), names)
            self.assertEqual(manifest["formatVersion"], 2)
            dist = manifest["provenance"]["distributionId"]
            self.assertEqual(manifest["provenance"]["author"], "小明")
            self.assertEqual(
                manifest["encryption"]["watermark"]["distributionId"], dist)
            self.assertEqual(key_meta["distributionId"], dist)
            self.assertEqual(enc["distributionId"], dist)
            with open(out, "rb") as f:
                pkg_bytes = f.read()
            self.assertNotIn(self.MARKER.encode(), pkg_bytes)
            self.assertNotIn(key_meta["licenseSecret"].encode(), pkg_bytes)
            self.assertNotIn(key_meta["licenseSecret"], proc.stdout)
            # 官方校验带钥匙全量解密 + 解包后 HTML 带水印指纹
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "pack-stardock"),
                 "--check", out, "--key", key_out],
                capture_output=True, text=True, timeout=60)
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            unpacked = os.path.join(tmp, "unpacked")
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "unpack-stardock"),
                 out, "--key", key_out, "-o", unpacked],
                capture_output=True, text=True, timeout=60)
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            with open(os.path.join(unpacked, "index.html"),
                      encoding="utf-8") as f:
                self.assertIn(f"<!--stardock-wm:{dist}-->", f.read())

    def test_default_plain_and_default_key_out_and_unique_copies(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = self.make_marked(tmp)
            plain = os.path.join(tmp, "plain.stardock")
            with redirect_stdout(io.StringIO()):
                cli.pack_project(folder, out=plain)
            with zipfile.ZipFile(plain) as z:
                manifest = json.loads(z.read("manifest.json"))
            self.assertNotIn("encryption", manifest)
            self.assertFalse(os.path.exists(
                os.path.join(tmp, "plain.key")))
            dists = []
            for stem in ("copy-a", "copy-b"):
                out = os.path.join(tmp, stem + ".stardock")
                with redirect_stdout(io.StringIO()):
                    cli.pack_project(folder, out=out, encrypt=True)
                key_out = os.path.join(tmp, stem + ".key")
                self.assertTrue(os.path.isfile(key_out))
                info = cli.encryption_info(out, key_out)
                dists.append(info["distributionId"])
            # 每份分发包独立指纹（水印可溯源到这一份）
            self.assertNotEqual(dists[0], dists[1])

    def test_dev_encrypt_result_and_handoff_no_secret(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = self.make_marked(tmp)
            out = os.path.join(tmp, "dev.stardock")
            key_out = os.path.join(tmp, "dev.key")
            with redirect_stdout(io.StringIO()):
                result = cli.run_dev(folder, out=out, encrypt=True,
                                     key_out=key_out)
            self.assertTrue(result["ok"], result)
            self.assertEqual(result["encryption"]["keyFile"], key_out)
            self.assertIn("分开交付", result["next"])
            handoff_pkg = result["handoff"]["package"]
            self.assertEqual(handoff_pkg["path"], out)
            self.assertEqual(
                handoff_pkg["encryption"]["distributionId"],
                result["encryption"]["distributionId"])
            with open(key_out, encoding="utf-8") as f:
                secret = json.load(f)["licenseSecret"]
            self.assertNotIn(secret, json.dumps(result, ensure_ascii=False))

    def test_encrypt_argument_refusals(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = self.make_marked(tmp)
            out = os.path.join(tmp, "app.stardock")
            # --key-out 无 --encrypt
            with self.assertRaises(ValueError):
                cli.pack_project(folder, out=out,
                                 key_out=os.path.join(tmp, "a.key"))
            with self.assertRaises(ValueError):
                cli.run_dev(folder, out=out,
                            key_out=os.path.join(tmp, "a.key"))
            # 密钥写进源目录（下次打包会把密钥打进包）
            with redirect_stdout(io.StringIO()):
                with self.assertRaises(ValueError):
                    cli.pack_project(
                        folder, out=out, encrypt=True,
                        key_out=os.path.join(folder, "app.key"))
            self.assertFalse(os.path.exists(out))
            # 后缀强制 .key
            with redirect_stdout(io.StringIO()):
                with self.assertRaises(ValueError):
                    cli.pack_project(
                        folder, out=out, encrypt=True,
                        key_out=os.path.join(tmp, "app.txt"))
            # 拒绝覆盖已有 .key 且内容不动
            key_out = os.path.join(tmp, "app.key")
            with open(key_out, "w", encoding="utf-8") as f:
                f.write("old-key")
            with redirect_stdout(io.StringIO()):
                with self.assertRaises(ValueError):
                    cli.pack_project(folder, out=out, encrypt=True,
                                     key_out=key_out)
            with open(key_out, encoding="utf-8") as f:
                self.assertEqual(f.read(), "old-key")

    def test_secret_files_never_packed_even_force(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, extra={
                "app.key": '{"format":"stardock-key"}'})
            with self.assertRaises(ValueError):
                cli.pack_project(folder, out=os.path.join(tmp, "x.stardock"),
                                 force=True)
            folder2 = make_project(os.path.join(tmp, "b"), extra={
                "data.json": '{"licenseSecret": '
                             '"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="}'})
            with self.assertRaises(ValueError):
                cli.pack_project(folder2,
                                 out=os.path.join(tmp, "y.stardock"),
                                 force=True)
            # pack-stardock 直用同样拒绝（最低层防护）
            manifest = {"formatVersion": 1, "name": "直用星",
                        "entry": "index.html", "permissions": []}
            with open(os.path.join(folder, "manifest.json"), "w",
                      encoding="utf-8") as f:
                json.dump(manifest, f)
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "pack-stardock"),
                 folder, "-o", os.path.join(tmp, "z.stardock")],
                capture_output=True, text=True, timeout=60)
            self.assertEqual(proc.returncode, 1, proc.stdout + proc.stderr)
            self.assertIn("禁止打进包", proc.stdout + proc.stderr)
            os.unlink(os.path.join(folder, "app.key"))
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "pack-stardock"),
                 folder, "-o", os.path.join(tmp, "z.stardock"),
                 "--encrypt", "--key-out",
                 os.path.join(folder, "z.key")],
                capture_output=True, text=True, timeout=60)
            self.assertEqual(proc.returncode, 1, proc.stdout + proc.stderr)
            self.assertIn("源文件夹", proc.stdout + proc.stderr)

    def rpc(self, messages, cwd):
        proc = subprocess.run(
            [sys.executable, os.path.join(HERE, "stardock-mcp")],
            input="\n".join(json.dumps(m) for m in messages) + "\n",
            capture_output=True, text=True, cwd=cwd, timeout=60)
        self.assertEqual(proc.returncode, 0, proc.stderr)
        return [json.loads(line) for line in proc.stdout.splitlines()
                if line]

    def test_mcp_pack_dev_encrypt_and_boundaries(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = self.make_marked(tmp)
            out = os.path.join(tmp, "mcp.stardock")
            key_out = os.path.join(tmp, "mcp.key")
            replies = self.rpc([
                {"jsonrpc": "2.0", "id": 1, "method": "tools/list"},
                {"jsonrpc": "2.0", "id": 2, "method": "tools/call",
                 "params": {"name": "stardock_pack",
                            "arguments": {"path": folder, "out": out,
                                          "encrypt": True,
                                          "keyOut": key_out}}},
                {"jsonrpc": "2.0", "id": 3, "method": "tools/call",
                 "params": {"name": "stardock_pack",
                            "arguments": {"path": folder,
                                          "keyOut": key_out}}},
                {"jsonrpc": "2.0", "id": 4, "method": "tools/call",
                 "params": {"name": "stardock_pack",
                            "arguments": {
                                "path": folder, "encrypt": True,
                                "keyOut": os.path.join(folder, "in.key")}}},
                {"jsonrpc": "2.0", "id": 5, "method": "tools/call",
                 "params": {"name": "stardock_dev",
                            "arguments": {
                                "path": folder,
                                "out": os.path.join(tmp, "dev.stardock"),
                                "encrypt": True, "share": False}}},
            ], cwd=tmp)
            tools = {t["name"]: t for t in replies[0]["result"]["tools"]}
            for tool_name in ("stardock_pack", "stardock_dev"):
                props = tools[tool_name]["inputSchema"]["properties"]
                self.assertIn("encrypt", props, tool_name)
                self.assertIn("keyOut", props, tool_name)
            packed = replies[1]["result"]
            self.assertFalse(packed["isError"], packed)
            enc = packed["structuredContent"]["encryption"]
            self.assertEqual(enc["keyFile"], key_out)
            self.assertTrue(os.path.isfile(key_out))
            with open(key_out, encoding="utf-8") as f:
                secret = json.load(f)["licenseSecret"]
            self.assertNotIn(secret, json.dumps(replies))
            # keyOut 无 encrypt / 密钥进源目录：工具错误，不产包外文件
            self.assertTrue(replies[2]["result"]["isError"])
            self.assertTrue(replies[3]["result"]["isError"])
            dev = replies[4]["result"]["structuredContent"]
            self.assertTrue(dev["ok"], dev)
            self.assertEqual(dev["encryption"]["keyFile"],
                             os.path.join(tmp, "dev.key"))
            self.assertTrue(os.path.isfile(os.path.join(tmp, "dev.key")))


class QrTest(unittest.TestCase):
    def test_matrix_shape_and_capacity(self):
        m = cli.qr_matrix("stardock://import?url=http%3A%2F%2F192.168.1.2%3A8080%2Fd%2Fabc")
        self.assertEqual(len(m), len(m[0]))
        self.assertIn(len(m), (21, 25, 29, 33, 37, 41))
        with self.assertRaises(ValueError):
            cli.qr_matrix("x" * 200)

    @unittest.skipUnless(shutil.which("node"), "需要 node 与桌面实现比对")
    def test_matches_desktop_devpush_implementation(self):
        script = (
            "const {qrMatrix}=require(%s);"
            "for (const t of JSON.parse(process.argv[1]))"
            " console.log(JSON.stringify(qrMatrix(t)));"
            % json.dumps(os.path.join(ROOT, "desktop", "devpush.js")))
        texts = ["hello", "stardock://import?url=http%3A%2F%2F192.168.0.9%3A9%2Fd%2F0123456789abcdef01234567",
                 "星坞 StarDock 分享", "x" * 106]
        proc = subprocess.run(["node", "-e", script, json.dumps(texts)],
                              capture_output=True, text=True)
        self.assertEqual(proc.returncode, 0, proc.stderr)
        for text, line in zip(texts, proc.stdout.strip().splitlines()):
            self.assertEqual(cli.qr_matrix(text), json.loads(line), text[:30])


class PreviewTest(unittest.TestCase):
    def test_one_time_download_and_range(self):
        server = cli.PreviewServer(b"hello-stardock" * 10, "测试星",
                                   host="127.0.0.1", ttl=60).start()
        try:
            base = f"http://127.0.0.1:{server.port}"
            req = urllib.request.Request(base + "/d/" + server.token,
                                         headers={"Range": "bytes=0-4"})
            with urllib.request.urlopen(req, timeout=5) as resp:
                self.assertEqual(resp.status, 206)
                self.assertEqual(resp.read(), b"hello")
                self.assertEqual(resp.headers["X-StarDock-Sha256"],
                                 server.sha256)
            with urllib.request.urlopen(base + "/d/" + server.token,
                                        timeout=5) as resp:
                self.assertEqual(len(resp.read()), 140)
            with self.assertRaises(urllib.error.HTTPError) as ctx:
                urllib.request.urlopen(base + "/d/" + server.token, timeout=5)
            self.assertEqual(ctx.exception.code, 410)
            with self.assertRaises(urllib.error.HTTPError) as ctx:
                urllib.request.urlopen(base + "/d/wrong-token", timeout=5)
            self.assertEqual(ctx.exception.code, 410)
        finally:
            server.shutdown()


class ShareTest(unittest.TestCase):
    def test_share_link_forms(self):
        pick = cli.build_share_link(pick_id="focus-cabin")
        self.assertIn("?id=focus-cabin", pick["shareUrl"])
        hosted = cli.build_share_link(
            name="测试星", author="小明",
            url="https://example.com/app.stardock")
        self.assertIn("url=https%3A%2F%2Fexample.com%2Fapp.stardock",
                      hosted["shareUrl"])
        self.assertTrue(hosted["deepLink"].startswith("stardock://import?url="))
        local = cli.build_share_link(name="测试星")
        self.assertIsNone(local["deepLink"])
        self.assertIn("不含文件本身", local["note"])

    def test_share_rejects_http_and_bad_suffix(self):
        with self.assertRaises(ValueError):
            cli.build_share_link(url="http://example.com/app.stardock")
        with self.assertRaises(ValueError):
            cli.build_share_link(url="https://example.com/app.exe")


class CliSmokeTest(unittest.TestCase):
    def run_cli(self, *args, cwd=None):
        return subprocess.run([sys.executable, os.path.join(HERE, "stardock-cli"),
                               *args], capture_output=True, text=True, cwd=cwd)

    def test_check_json_exit_codes(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, manifest={
                "formatVersion": 1, "name": "测试星",
                "permissions": ["lan", "storage"]})
            proc = self.run_cli("check", folder, "--json")
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            self.assertTrue(json.loads(proc.stdout)["ok"])
            bad = make_project(tmp, "<html></html>")
            proc = self.run_cli("check", bad)
            self.assertEqual(proc.returncode, 1)


class McpTest(unittest.TestCase):
    def rpc(self, messages, cwd, env=None):
        proc = subprocess.run(
            [sys.executable, os.path.join(HERE, "stardock-mcp")],
            input="\n".join(json.dumps(m) if not isinstance(m, str) else m
                             for m in messages) + "\n",
            capture_output=True, text=True, cwd=cwd, timeout=30,
            env={**os.environ, **(env or {})})
        self.assertEqual(proc.returncode, 0, proc.stderr)
        return [json.loads(line) for line in proc.stdout.splitlines() if line]

    def test_initialize_tools_and_call(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            replies = self.rpc([
                {"jsonrpc": "2.0", "id": 1, "method": "initialize",
                 "params": {"protocolVersion": "2025-03-26"}},
                {"jsonrpc": "2.0", "method": "notifications/initialized"},
                {"jsonrpc": "2.0", "id": 2, "method": "tools/list"},
                {"jsonrpc": "2.0", "id": 3, "method": "tools/call",
                 "params": {"name": "stardock_check",
                            "arguments": {"path": folder}}},
                {"jsonrpc": "2.0", "id": 4, "method": "tools/call",
                 "params": {"name": "stardock_check",
                            "arguments": {"path": "/etc"}}},
                {"jsonrpc": "2.0", "id": 5, "method": "tools/call",
                 "params": {"name": "stardock_preview",
                            "arguments": {"path": folder}}},
            ], cwd=tmp)
            self.assertEqual(len(replies), 5)
            self.assertEqual(replies[0]["result"]["serverInfo"]["name"],
                             "stardock-mcp")
            tool_names = {t["name"] for t in replies[1]["result"]["tools"]}
            self.assertEqual(len(tool_names), 20)
            self.assertTrue({"stardock_inspect", "stardock_diff",
                             "stardock_verify", "stardock_preview_stop",
                             "stardock_scaffold", "stardock_dev",
                             "stardock_handoff"}
                            <= tool_names)
            self.assertFalse(replies[2]["result"]["isError"])
            self.assertIn("score", replies[2]["result"]["structuredContent"])
            # 路径白名单外拒绝（工具错误 isError）
            self.assertTrue(replies[3]["result"]["isError"])
            # preview 未显式确认局域网暴露：必填参数缺失回 -32602
            self.assertEqual(replies[4]["error"]["code"], -32602)
            self.assertIn("confirmLanExposure", replies[4]["error"]["message"])

    def test_validation_resources_prompts_and_new_tools(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            replies = self.rpc([
                {"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                 "params": {"name": "stardock_check",
                            "arguments": {"path": folder, "bogus": 1}}},
                {"jsonrpc": "2.0", "id": 2, "method": "tools/call",
                 "params": {"name": "stardock_check",
                            "arguments": {"path": 123}}},
                {"jsonrpc": "2.0", "id": 3, "method": "tools/call",
                 "params": {"name": "stardock_nope", "arguments": {}}},
                {"jsonrpc": "2.0", "id": 4, "method": "resources/list"},
                {"jsonrpc": "2.0", "id": 5, "method": "resources/read",
                 "params": {"uri": "stardock://spec/workflow"}},
                {"jsonrpc": "2.0", "id": 6, "method": "resources/read",
                 "params": {"uri": "stardock://spec/nope"}},
                {"jsonrpc": "2.0", "id": 7, "method": "prompts/list"},
                {"jsonrpc": "2.0", "id": 8, "method": "prompts/get",
                 "params": {"name": "stardock-create-app",
                            "arguments": {"idea": "记账本"}}},
                {"jsonrpc": "2.0", "id": 9, "method": "tools/call",
                 "params": {"name": "stardock_inspect",
                            "arguments": {"path": folder}}},
                "not-json{{{",
                {"jsonrpc": "2.0", "id": 10, "method": "nope/method"},
            ], cwd=tmp)
            self.assertEqual([r["error"]["code"] for r in replies[:3]],
                             [-32602, -32602, -32602])
            self.assertEqual(len(replies[3]["result"]["resources"]), 3)
            self.assertIn("stardock_check",
                          replies[4]["result"]["contents"][0]["text"])
            self.assertEqual(replies[5]["error"]["code"], -32002)
            self.assertEqual(len(replies[6]["result"]["prompts"]), 3)
            self.assertIn("记账本", replies[7]["result"]["messages"][0]
                          ["content"]["text"])
            self.assertFalse(replies[8]["result"]["isError"])
            self.assertEqual(replies[8]["result"]["structuredContent"]
                             ["kind"], "folder")
            self.assertEqual(replies[9]["error"]["code"], -32700)
            self.assertEqual(replies[10]["error"]["code"], -32601)

    def test_default_pack_out_stays_in_roots_and_preview_stop(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            # server cwd 在根目录外、根目录只含 tmp：派生 out 必须落源旁
            replies = self.rpc([
                {"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                 "params": {"name": "stardock_pack",
                            "arguments": {"path": folder}}},
            ], cwd=ROOT, env={"STARDOCK_MCP_ROOTS": tmp})
            result = replies[0]["result"]["structuredContent"]
            self.assertTrue(result["package"].startswith(tmp), result)
            self.assertTrue(os.path.isfile(result["package"]))
            replies = self.rpc([
                {"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                 "params": {"name": "stardock_preview",
                            "arguments": {"path": result["package"],
                                          "confirmLanExposure": True,
                                          "ttlSeconds": 60}}},
                {"jsonrpc": "2.0", "id": 2, "method": "tools/call",
                 "params": {"name": "stardock_verify",
                            "arguments": {"path": result["package"]}}},
            ], cwd=tmp)
            preview = replies[0]["result"]["structuredContent"]
            self.assertIn("previewId", preview)
            self.assertTrue(replies[1]["result"]["structuredContent"]["ok"])
            # 新进程里 previewId 不存在：stop 给人话错误而非崩溃
            replies = self.rpc([
                {"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                 "params": {"name": "stardock_preview_stop",
                            "arguments": {"previewId": preview["previewId"]}}},
            ], cwd=tmp)
            self.assertTrue(replies[0]["result"]["isError"])



class McpPreviewRegistryTest(unittest.TestCase):
    def test_preview_stop_same_process_and_cap(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            old_env = os.environ.get("STARDOCK_MCP_ROOTS")
            os.environ["STARDOCK_MCP_ROOTS"] = tmp
            try:
                loader = importlib.machinery.SourceFileLoader(
                    "stardock_mcp_test", os.path.join(HERE, "stardock-mcp"))
                spec = importlib.util.spec_from_loader(
                    "stardock_mcp_test", loader)
                mcp = importlib.util.module_from_spec(spec)
                loader.exec_module(mcp)
            finally:
                if old_env is None:
                    os.environ.pop("STARDOCK_MCP_ROOTS", None)
                else:
                    os.environ["STARDOCK_MCP_ROOTS"] = old_env
            ids = []
            try:
                for _ in range(mcp.MAX_PREVIEWS):
                    result = mcp.call_tool("stardock_preview", {
                        "path": folder, "confirmLanExposure": True,
                        "ttlSeconds": 60})
                    ids.append(result["previewId"])
                with self.assertRaises(ValueError):
                    mcp.call_tool("stardock_preview", {
                        "path": folder, "confirmLanExposure": True,
                        "ttlSeconds": 60})
                stopped = mcp.call_tool(
                    "stardock_preview_stop", {"previewId": ids[0]})
                self.assertEqual(stopped["active"], mcp.MAX_PREVIEWS - 1)
                stopped = mcp.call_tool(
                    "stardock_preview_stop", {"all": True})
                self.assertEqual(stopped["active"], 0)
            finally:
                mcp.call_tool("stardock_preview_stop", {"all": True})


class ScaffoldTest(unittest.TestCase):
    def test_all_templates_check_clean_zero_external(self):
        with tempfile.TemporaryDirectory() as tmp:
            for template in ("blank", "game", "tool", "lan"):
                dest = os.path.join(tmp, template)
                result = cli.scaffold_project(
                    dest, template=template, name="模板" + template,
                    author="测试者")
                self.assertEqual(result["externalResources"], 0)
                for rel in ("index.html", "manifest.json", "icon.svg",
                            "README.md"):
                    self.assertTrue(os.path.isfile(os.path.join(dest, rel)))
                with open(os.path.join(dest, "index.html"),
                          encoding="utf-8") as f:
                    html = f.read()
                self.assertNotIn("http://", html)
                self.assertNotIn("https://", html)
                report = cli.check_project(cli.load_project(dest))
                self.assertTrue(report["ok"], (template, report["findings"]))
                self.assertEqual(report["counts"]["error"], 0)
                self.assertEqual(report["counts"]["warn"], 0)
                self.assertEqual(report["externalHosts"], [])
                self.assertEqual(
                    sorted(report["declaredPermissions"]),
                    sorted(result["permissions"]))
                handoff = result["handoff"]
                self.assertEqual(handoff["schema"], "stardock.handoff/1")
                self.assertEqual(handoff["state"], "scaffolded")
                dev_action = handoff["nextActions"][0]
                self.assertEqual(dev_action["mcp"]["tool"], "stardock_dev")
                self.assertIn("stardock-cli dev", dev_action["cli"])

    def test_nonempty_refused_force_keeps_other_files(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            cli.scaffold_project(dest, template="blank")
            keep = os.path.join(dest, "mine.txt")
            with open(keep, "w", encoding="utf-8") as f:
                f.write("keep")
            with self.assertRaises(ValueError):
                cli.scaffold_project(dest, template="tool")
            cli.scaffold_project(dest, template="tool", force=True)
            with open(keep, encoding="utf-8") as f:
                self.assertEqual(f.read(), "keep")
            with open(os.path.join(dest, "manifest.json"),
                      encoding="utf-8") as f:
                self.assertEqual(json.load(f)["permissions"], ["storage"])

    def test_symlink_and_unknown_template_and_name_escaping(self):
        with tempfile.TemporaryDirectory() as tmp:
            real = os.path.join(tmp, "real")
            os.makedirs(real)
            link = os.path.join(tmp, "link")
            os.symlink(real, link)
            with self.assertRaises(ValueError):
                cli.scaffold_project(link)
            with self.assertRaises(ValueError):
                cli.scaffold_project(os.path.join(tmp, "x"),
                                     template="nope")
            dest = os.path.join(tmp, "esc")
            cli.scaffold_project(dest, name="<script>alert(1)</script>")
            with open(os.path.join(dest, "index.html"),
                      encoding="utf-8") as f:
                html = f.read()
            self.assertNotIn("<title><script>", html)
            self.assertIn("&lt;script&gt;", html)


class DevTest(unittest.TestCase):
    def test_dev_one_command_steps_timing_handoff(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            cli.scaffold_project(dest, template="game", name="接星星",
                                 author="测试者")
            out = os.path.join(tmp, "app.stardock")
            with redirect_stdout(io.StringIO()):
                result = cli.run_dev(dest, out=out)
            self.assertTrue(result["ok"], result)
            self.assertEqual([s["step"] for s in result["steps"]],
                             ["check", "pack", "share"])
            self.assertEqual(result["stepCount"], 3)
            self.assertEqual(result["commands"], 1)
            self.assertEqual(result["manualCommandsEquivalent"], 3)
            self.assertGreater(result["totalMs"], 0)
            for step in result["steps"]:
                self.assertGreaterEqual(step["ms"], 0)
                self.assertTrue(step["ok"])
            self.assertTrue(os.path.isfile(out))
            self.assertIn("shareUrl", result["share"])
            handoff = result["handoff"]
            self.assertEqual(handoff["state"], "shared")
            self.assertEqual(handoff["package"]["path"], out)
            self.assertTrue(handoff["package"]["packageSha256"])
            preview_action = handoff["nextActions"][0]
            self.assertEqual(preview_action["id"], "preview")
            self.assertTrue(preview_action["requiresConfirmation"])
            self.assertEqual(preview_action["mcp"]["tool"],
                             "stardock_preview")
            self.assertTrue(
                preview_action["mcp"]["arguments"]["confirmLanExposure"])
            # 交接不带一次性预览 token
            self.assertNotIn("stardock://import?url=http",
                             json.dumps(handoff))

    def test_dev_stops_at_check_and_no_share(self):
        with tempfile.TemporaryDirectory() as tmp:
            bad = make_project(tmp, "<html></html>")
            with redirect_stdout(io.StringIO()):
                result = cli.run_dev(bad, out=os.path.join(tmp, "x.stardock"))
            self.assertFalse(result["ok"])
            self.assertEqual(result["stage"], "check")
            self.assertEqual(result["stepCount"], 1)
            self.assertEqual(result["handoff"]["state"], "failed-check")
            self.assertTrue(result["handoff"]["errors"])
            dest = os.path.join(tmp, "ok-app")
            cli.scaffold_project(dest, template="blank", author="测试者")
            with redirect_stdout(io.StringIO()):
                result = cli.run_dev(dest, out=os.path.join(tmp, "ok.stardock"),
                                     do_share=False)
            self.assertTrue(result["ok"])
            self.assertEqual([s["step"] for s in result["steps"]],
                             ["check", "pack"])
            self.assertEqual(result["handoff"]["state"], "packed")

    def test_cli_dev_json_is_pure_and_scaffold_dev_chain(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "stardock-cli"),
                 "scaffold", dest, "--template", "tool", "--name", "清单",
                 "--dev", "--json",
                 "--handoff-file", os.path.join(tmp, "handoff.json")],
                capture_output=True, text=True, cwd=tmp, timeout=60)
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)
            result = json.loads(proc.stdout)
            self.assertTrue(result["ok"])
            self.assertEqual(result["dev"]["stepCount"], 3)
            with open(os.path.join(tmp, "handoff.json"),
                      encoding="utf-8") as f:
                saved = json.load(f)
            self.assertEqual(saved["schema"], "stardock.handoff/1")
            self.assertEqual(saved["state"], "shared")


class WatchTest(unittest.TestCase):
    def test_watch_once(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            cli.scaffold_project(dest, template="blank", author="测试者")
            out = os.path.join(tmp, "app.stardock")
            with redirect_stdout(io.StringIO()):
                summary = cli.run_watch(dest, out=out, once=True)
            self.assertEqual(summary["totalRuns"], 1)
            self.assertTrue(summary["ok"])
            self.assertTrue(os.path.isfile(out))
            self.assertEqual(summary["handoff"]["state"], "packed")

    def test_watch_change_triggers_repack_with_debounce(self):
        import threading
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            cli.scaffold_project(dest, template="blank", author="测试者")
            out = os.path.join(dest, "app.stardock")  # 包在源内不自触发

            def edit():
                import time as _t
                _t.sleep(0.4)
                for i in range(3):  # 连存三次，防抖后只应多跑一轮
                    with open(os.path.join(dest, "index.html"), "a",
                              encoding="utf-8") as f:
                        f.write(f"<!-- edit {i} -->\n")
                    _t.sleep(0.03)

            threading.Thread(target=edit, daemon=True).start()
            with redirect_stdout(io.StringIO()):
                summary = cli.run_watch(dest, out=out, interval=0.05,
                                        debounce=0.15, max_runs=2)
            self.assertEqual(summary["totalRuns"], 2)
            self.assertTrue(summary["ok"])
            self.assertEqual(summary["runs"][1]["trigger"], "change")
            self.assertIn("index.html",
                          summary["runs"][1]["changedFiles"])

    def test_watch_snapshot_excludes_output_and_validates(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            cli.scaffold_project(dest, template="blank")
            out = os.path.join(dest, "app.stardock")
            with open(out, "wb") as f:
                f.write(b"pkg")
            snap = cli._watch_snapshot(dest, exclude_abs=out)
            self.assertNotIn("app.stardock", snap)
            self.assertIn("index.html", snap)
            with self.assertRaises(ValueError):
                cli.run_watch(dest, interval=0)
            with self.assertRaises(ValueError):
                cli.run_watch(dest, max_runs=0)


class HandoffTest(unittest.TestCase):
    def test_capability_map_mutual_discovery(self):
        caps = cli.capability_map()
        self.assertEqual(caps["mcp"]["tools"], cli.MCP_TOOL_NAMES)
        by_id = {c["id"]: c for c in caps["capabilities"]}
        self.assertEqual(by_id["dev"]["mcp"]["tool"], "stardock_dev")
        self.assertIn("stardock-cli dev", by_id["dev"]["cli"])
        self.assertIsNone(by_id["watch"]["mcp"])  # 长驻仅 CLI，如实标注
        for cap in caps["capabilities"]:
            if cap["mcp"]:
                self.assertIn(cap["mcp"]["tool"], cli.MCP_TOOL_NAMES)

    def test_handoff_file_roundtrip_and_guards(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            result = cli.scaffold_project(dest, template="lan",
                                          author="测试者")
            path = os.path.join(tmp, "state.json")
            cli.write_handoff_file(path, result["handoff"])
            loaded = cli.read_handoff_file(path)
            self.assertEqual(loaded["state"], "scaffolded")
            self.assertEqual(loaded["template"], "lan")
            bad = os.path.join(tmp, "bad.json")
            with open(bad, "w", encoding="utf-8") as f:
                json.dump({"schema": "other/1"}, f)
            with self.assertRaises(ValueError):
                cli.read_handoff_file(bad)
            link = os.path.join(tmp, "link.json")
            os.symlink(path, link)
            with self.assertRaises(ValueError):
                cli.write_handoff_file(link, result["handoff"])
            with self.assertRaises(ValueError):
                cli.write_handoff_file(os.path.join(tmp, "x.txt"),
                                       result["handoff"])

    def test_handoff_from_package_and_cli_discover(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "app")
            cli.scaffold_project(dest, template="tool", name="清单",
                                 author="测试者")
            out = os.path.join(tmp, "app.stardock")
            with redirect_stdout(io.StringIO()):
                cli.run_dev(dest, out=out)
            handoff = cli.handoff_from_source(out)
            self.assertEqual(handoff["state"], "packed")
            self.assertEqual(handoff["package"]["path"], out)
            self.assertTrue(handoff["share"]["shareUrl"])
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "stardock-cli"),
                 "handoff", "--discover", "--json"],
                capture_output=True, text=True, timeout=30)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            caps = json.loads(proc.stdout)
            self.assertIn("stardock_dev", caps["mcp"]["tools"])


class McpNewToolsTest(unittest.TestCase):
    def rpc(self, messages, cwd, env=None):
        proc = subprocess.run(
            [sys.executable, os.path.join(HERE, "stardock-mcp")],
            input="\n".join(json.dumps(m) for m in messages) + "\n",
            capture_output=True, text=True, cwd=cwd, timeout=60,
            env={**os.environ, **(env or {})})
        self.assertEqual(proc.returncode, 0, proc.stderr)
        return [json.loads(line) for line in proc.stdout.splitlines() if line]

    def test_scaffold_dev_handoff_and_boundaries(self):
        with tempfile.TemporaryDirectory() as tmp:
            dest = os.path.join(tmp, "my-game")
            replies = self.rpc([
                {"jsonrpc": "2.0", "id": 1, "method": "tools/call",
                 "params": {"name": "stardock_scaffold",
                            "arguments": {"path": dest, "template": "game",
                                          "name": "接星星", "dev": True,
                                          "handoffFile": os.path.join(
                                              tmp, "handoff.json")}}},
                {"jsonrpc": "2.0", "id": 2, "method": "tools/call",
                 "params": {"name": "stardock_handoff",
                            "arguments": {"discover": True}}},
                {"jsonrpc": "2.0", "id": 3, "method": "tools/call",
                 "params": {"name": "stardock_handoff",
                            "arguments": {"path": os.path.join(
                                tmp, "handoff.json")}}},
                {"jsonrpc": "2.0", "id": 4, "method": "tools/call",
                 "params": {"name": "stardock_dev",
                            "arguments": {"path": dest, "preview": True}}},
                {"jsonrpc": "2.0", "id": 5, "method": "tools/call",
                 "params": {"name": "stardock_scaffold",
                            "arguments": {"path": "/etc/evil-app"}}},
                {"jsonrpc": "2.0", "id": 6, "method": "tools/call",
                 "params": {"name": "stardock_scaffold",
                            "arguments": {"path": os.path.join(tmp, "x"),
                                          "template": "nope"}}},
                {"jsonrpc": "2.0", "id": 7, "method": "tools/call",
                 "params": {"name": "stardock_dev",
                            "arguments": {"path": dest, "bogus": 1}}},
            ], cwd=tmp)
            first = replies[0]["result"]["structuredContent"]
            self.assertFalse(replies[0]["result"]["isError"], first)
            self.assertTrue(first["ok"])
            self.assertEqual(first["dev"]["stepCount"], 3)
            self.assertEqual(first["handoff"]["producer"]["kind"], "mcp")
            self.assertTrue(os.path.isfile(
                first["dev"]["package"]))
            caps = replies[1]["result"]["structuredContent"]
            self.assertIn("stardock_scaffold", caps["mcp"]["tools"])
            loaded = replies[2]["result"]["structuredContent"]
            self.assertEqual(loaded["state"], "shared")
            # preview 未确认局域网暴露：拒绝（边界不回退）
            self.assertTrue(replies[3]["result"]["isError"])
            self.assertIn("confirmLanExposure",
                          replies[3]["result"]["content"][0]["text"])
            # 白名单外路径拒绝
            self.assertTrue(replies[4]["result"]["isError"])
            # 枚举/未知参数走 schema 校验 -32602
            self.assertEqual(replies[5]["error"]["code"], -32602)
            self.assertEqual(replies[6]["error"]["code"], -32602)


class AiLoopClosureTest(unittest.TestCase):
    """第 5 条补齐：截图推断/不兼容 API/import/fork/feedback/loop。"""

    def test_screenshot_infer_png(self):
        import struct
        import zlib
        with tempfile.TemporaryDirectory() as tmp:
            w, h = 100, 200
            rows = b"".join(b"\x00" + bytes([20, 60, 120]) * w
                            for _ in range(h))

            def chunk(typ, data):
                return (struct.pack(">I", len(data)) + typ + data
                        + struct.pack(">I", zlib.crc32(typ + data)
                                      & 0xffffffff))
            png = (b"\x89PNG\r\n\x1a\n"
                   + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2,
                                                 0, 0, 0))
                   + chunk(b"IDAT", zlib.compress(rows))
                   + chunk(b"IEND", b""))
            shot = os.path.join(tmp, "shot.png")
            with open(shot, "wb") as f:
                f.write(png)
            result = cli.infer_screenshot(shot)
            self.assertEqual((result["width"], result["height"]), (100, 200))
            self.assertEqual(result["orientation"], "portrait")
            self.assertEqual(result["themeColorCandidate"], "#143C78")

    def test_compat_api_scan(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(
                tmp, html=GOOD_HTML.replace(
                    "</script>",
                    "navigator.usb.requestDevice({});"
                    "showOpenFilePicker();</script>"))
            findings = cli.compat_api_scan(cli.load_project(folder))
            codes = {f["code"] for f in findings}
            self.assertIn("api-web-usb-bluetooth", codes)
            self.assertIn("api-file-system-access", codes)
            report = cli.check_project(cli.load_project(folder))
            self.assertFalse(report["ok"])  # error 级并入 check

    def test_import_vite_dist_and_unbuilt(self):
        with tempfile.TemporaryDirectory() as tmp:
            app = os.path.join(tmp, "viteapp")
            os.makedirs(os.path.join(app, "dist", "assets"))
            with open(os.path.join(app, "package.json"), "w") as f:
                json.dump({"scripts": {"build": "vite build"},
                           "dependencies": {"react": "^18"},
                           "devDependencies": {"vite": "^5"}}, f)
            with open(os.path.join(app, "dist", "index.html"), "w") as f:
                f.write(GOOD_HTML.replace(
                    "</body>",
                    '<script type="module" src="/assets/i.js">'
                    "</script></body>"))
            with open(os.path.join(app, "dist", "assets", "i.js"),
                      "w") as f:
                f.write("console.log(1)")
            result = cli.import_project(
                app, out=os.path.join(tmp, "v.stardock"))
            self.assertEqual(result["project"]["framework"], "react")
            with open(os.path.join(app, "dist", "index.html")) as f:
                self.assertIn('src="./assets/i.js"', f.read())
            bare = os.path.join(tmp, "bare")
            os.makedirs(bare)
            with open(os.path.join(bare, "package.json"), "w") as f:
                json.dump({"dependencies": {"react": "^18"},
                           "devDependencies": {"vite": "^5"}}, f)
            with self.assertRaises(ValueError):
                cli.import_project(bare)

    def test_fork_lineage_feedback_loop(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            out = os.path.join(tmp, "a.stardock")
            loop = cli.run_loop(folder, out=out, author="原作者")
            self.assertTrue(loop["ok"])
            self.assertIn("shareUrl", loop["share"])
            workdir = os.path.join(tmp, "remix")
            meta = cli.fork_package(out, workdir)
            self.assertEqual(meta["forkedFromAuthor"], "原作者")
            remix = os.path.join(tmp, "remix.stardock")
            cli.pack_project(workdir, out=remix, author="二创者")
            lin = cli.package_lineage(remix)
            self.assertEqual(lin["forkedFrom"]["author"], "原作者")
            self.assertEqual(lin["parentSha256"],
                             loop["lineage"]["packageSha256"])
            log = os.path.join(tmp, "app.log")
            with open(log, "w") as f:
                f.write("boom")
            fb = cli.make_feedback_bundle(
                folder, out=os.path.join(tmp, "fb.zip"), logs=[log],
                note="白屏")
            with zipfile.ZipFile(fb["out"]) as z:
                self.assertIn("PROMPT-FOR-AI.md", z.namelist())
                self.assertIn("logs/0-app.log", z.namelist())


class InspectDiffVerifyDoctorTest(unittest.TestCase):
    def test_inspect_diff_verify_doctor(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            info = cli.inspect_project(folder)
            self.assertEqual(info["kind"], "folder")
            self.assertEqual(info["entry"], "index.html")
            self.assertEqual(info["inferredPermissions"], ["lan", "storage"])
            out1 = os.path.join(tmp, "v1.stardock")
            with redirect_stdout(io.StringIO()):
                cli.pack_project(folder, out=out1, author="小明")
            ver = cli.verify_package(out1)
            self.assertTrue(ver["ok"], ver)
            self.assertTrue(ver["hashMatch"])
            # 改版：加文件 + 改入口，未递增版本时 diff 应提醒
            make_project(tmp, GOOD_HTML + "<!-- v2 -->",
                         extra={"new.txt": "hi"})
            out2 = os.path.join(tmp, "v2.stardock")
            with redirect_stdout(io.StringIO()):
                cli.pack_project(folder, out=out2, author="小明")
            diff = cli.diff_projects(out1, out2)
            self.assertFalse(diff["identical"])
            self.assertIn("new.txt", diff["added"])
            self.assertTrue(any(c["path"] == "index.html"
                                for c in diff["changed"]))
            self.assertFalse(diff["versionBumped"])
            self.assertIn("版本号", diff["next"])
            same = cli.diff_projects(out1, out1)
            self.assertTrue(same["identical"])
            doc = cli.doctor()
            self.assertIn("checks", doc)
            self.assertEqual(doc["limits"]["maxEntries"], cli.MAX_ENTRIES)
            with self.assertRaises(ValueError):
                cli.verify_package(folder)

    def test_cli_new_subcommands_json(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            for args in (["inspect", folder, "--json"],
                         ["doctor", "--json"],
                         ["diff", folder, folder, "--json"]):
                proc = subprocess.run(
                    [sys.executable, os.path.join(HERE, "stardock-cli"), *args],
                    capture_output=True, text=True)
                self.assertEqual(proc.returncode, 0, proc.stderr)
                json.loads(proc.stdout)
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "stardock-cli"),
                 "preview", folder, "--ttl", "5"],
                capture_output=True, text=True)
            self.assertEqual(proc.returncode, 2)  # argparse 范围校验
            self.assertIn("ttl", proc.stderr)


class ResourceLimitTest(unittest.TestCase):
    def test_scan_budget_is_hard_cap(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp, extra={
                f"f{i}.js": "x" * 5000 for i in range(10)})
            old = cli.MAX_SCAN_TOTAL
            cli.MAX_SCAN_TOTAL = 8000
            try:
                proj = cli.load_project(folder)
            finally:
                cli.MAX_SCAN_TOTAL = old
            stored = sum(len(t) for pth, t in proj.texts.items()
                         if pth != "manifest.json")
            self.assertLessEqual(stored, 8000)
            self.assertTrue(proj.truncated)

    @unittest.skipUnless(hasattr(os, "symlink"), "需要符号链接")
    def test_symlink_dir_reported_and_derived_writes_refuse_link(self):
        with tempfile.TemporaryDirectory() as tmp:
            outside = os.path.join(tmp, "outside")
            os.makedirs(outside)
            with open(os.path.join(outside, "secret.txt"), "w") as f:
                f.write("x")
            folder = make_project(tmp)
            os.symlink(outside, os.path.join(folder, "linked"))
            proj = cli.load_project(folder)
            self.assertIn("linked/", proj.symlinks)
            report = cli.check_project(proj)
            self.assertIn("path-symlink",
                          {f["code"] for f in report["findings"]})
            # manifest 派生写不跟随链接
            target = os.path.join(tmp, "target.json")
            with open(target, "w") as f:
                f.write("original")
            link = os.path.join(folder, "manifest.json")
            os.symlink(target, link)
            with self.assertRaises(ValueError):
                cli.write_bytes_no_follow(link, b"pwned")
            with open(target) as f:
                self.assertEqual(f.read(), "original")
            # pack 输出是链接也拒绝
            out_link = os.path.join(tmp, "out.stardock")
            os.symlink(target, out_link)
            with redirect_stdout(io.StringIO()):
                with self.assertRaises(ValueError):
                    cli.pack_project(folder, out=out_link)
            with open(target) as f:
                self.assertEqual(f.read(), "original")

    @unittest.skipUnless(hasattr(os, "mkfifo"), "需要 mkfifo")
    def test_fifo_is_special_not_blocking(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            os.mkfifo(os.path.join(folder, "pipe.html"))
            proj = cli.load_project(folder)  # 不应阻塞
            self.assertIn("pipe.html", proj.special)

    def test_zip_symlink_entry_fork_refused(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            out = os.path.join(tmp, "a.stardock")
            with redirect_stdout(io.StringIO()):
                cli.pack_project(folder, out=out)
            evil = os.path.join(tmp, "evil.stardock")
            with zipfile.ZipFile(out) as zin, \
                    zipfile.ZipFile(evil, "w") as zout:
                for item in zin.infolist():
                    zout.writestr(item.filename, zin.read(item.filename))
                info = zipfile.ZipInfo("link")
                info.external_attr = 0o120777 << 16
                zout.writestr(info, "/etc/passwd")
            with self.assertRaises(ValueError):
                cli.fork_package(evil, os.path.join(tmp, "work"))
            self.assertFalse(os.path.lexists(os.path.join(tmp, "work", "link")))

    def test_feedback_log_truncated_and_caps(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            log = os.path.join(tmp, "big.log")
            with open(log, "wb") as f:
                f.write(b"x" * (cli.MAX_FEEDBACK_LOG_BYTES + 1000))
            fb = cli.make_feedback_bundle(
                folder, out=os.path.join(tmp, "fb.zip"), logs=[log])
            with zipfile.ZipFile(fb["out"]) as z:
                data = z.read("logs/0-big.log")
            self.assertIn("截断".encode(), data[:80])
            self.assertLess(len(data), cli.MAX_FEEDBACK_LOG_BYTES + 200)
            with self.assertRaises(ValueError):
                cli.make_feedback_bundle(
                    folder, out=os.path.join(tmp, "fb2.zip"),
                    logs=[log] * (cli.MAX_FEEDBACK_FILES + 1))

    def test_screenshot_png_bomb_and_share_userinfo(self):
        import struct
        import zlib
        with tempfile.TemporaryDirectory() as tmp:
            def chunk(typ, data):
                return (struct.pack(">I", len(data)) + typ + data
                        + struct.pack(">I", zlib.crc32(typ + data)
                                      & 0xffffffff))
            png = (b"\x89PNG\r\n\x1a\n"
                   + chunk(b"IHDR", struct.pack(">IIBBBBB", 100000, 100000,
                                                 8, 2, 0, 0, 0))
                   + chunk(b"IDAT", zlib.compress(b"\x00" * 100))
                   + chunk(b"IEND", b""))
            shot = os.path.join(tmp, "bomb.png")
            with open(shot, "wb") as f:
                f.write(png)
            with self.assertRaises(ValueError):
                cli.infer_screenshot(shot)
        with self.assertRaises(ValueError):
            cli.build_share_link(
                url="https://user:pass@example.com/app.stardock")
        with self.assertRaises(ValueError):
            cli.build_share_link(pick_id="../etc")

    def test_manifest_field_validation(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            proj = cli.load_project(folder)
            for kw in ({"version": "v1; rm"}, {"app_id": "../evil"},
                       {"author": "a" * 81}, {"name": "x\x01y"}):
                with self.assertRaises(ValueError, msg=str(kw)):
                    cli.build_manifest(proj, **kw)
            bad = make_project(tmp, manifest={
                "formatVersion": 1, "name": "x", "permissions": "camera"})
            with self.assertRaises(ValueError):
                cli.build_manifest(cli.load_project(bad))

    def test_preview_validation_and_huge_range(self):
        for kw in ({"ttl": 0}, {"ttl": "60"}, {"port": 70000},
                   {"host": "a b"}):
            with self.assertRaises(ValueError, msg=str(kw)):
                cli.PreviewServer(b"x", "n", **kw)
        server = cli.PreviewServer(b"hello" * 10, "n",
                                   host="127.0.0.1", ttl=60).start()
        try:
            req = urllib.request.Request(
                f"http://127.0.0.1:{server.port}/d/{server.token}",
                headers={"Range": "bytes=" + "9" * 40 + "-"})
            with urllib.request.urlopen(req, timeout=5) as resp:
                self.assertEqual(resp.status, 200)  # 畸形 Range 不崩、整包给
                self.assertEqual(len(resp.read()), 50)
        finally:
            server.shutdown()


class PathTraversalFixTest(unittest.TestCase):
    """修复组2：打包拒硬链接 / import dist 符号链接 / unpack 防护。"""

    def test_pack_rejects_hardlink_even_force(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = make_project(tmp)
            outside = os.path.join(tmp, "outside-secret.txt")
            with open(outside, "w") as f:
                f.write("secret")
            try:
                os.link(outside, os.path.join(folder, "leak.txt"))
            except OSError:
                self.skipTest("文件系统不支持硬链接")
            proj = cli.load_project(folder)
            self.assertEqual(proj.hardlinks, ["leak.txt"])
            report = cli.check_project(proj)
            self.assertIn("path-hardlink",
                          {f["code"] for f in report["findings"]})
            self.assertFalse(report["ok"])
            for force in (False, True):
                with self.assertRaises(ValueError, msg=f"force={force}"):
                    cli.pack_project(
                        folder, out=os.path.join(tmp, "x.stardock"),
                        author="测试", force=force)
            self.assertFalse(os.path.exists(os.path.join(tmp, "x.stardock")))

    def test_pack_rejects_hardlinked_single_html(self):
        with tempfile.TemporaryDirectory() as tmp:
            outside = os.path.join(tmp, "outside.html")
            with open(outside, "w", encoding="utf-8") as f:
                f.write(GOOD_HTML)
            linked = os.path.join(tmp, "app.html")
            try:
                os.link(outside, linked)
            except OSError:
                self.skipTest("文件系统不支持硬链接")
            with self.assertRaises(ValueError):
                cli.pack_project(linked,
                                 out=os.path.join(tmp, "x.stardock"),
                                 author="测试", force=True)

    def _vite_app_with_dist_link(self, tmp):
        app = os.path.join(tmp, "viteapp")
        os.makedirs(app)
        with open(os.path.join(app, "package.json"), "w") as f:
            json.dump({"scripts": {"build": "vite build"},
                       "dependencies": {"react": "^18"},
                       "devDependencies": {"vite": "^5"}}, f)
        outside = os.path.join(tmp, "outside-dist")
        os.makedirs(outside)
        with open(os.path.join(outside, "index.html"), "w",
                  encoding="utf-8") as f:
            f.write(GOOD_HTML.replace(
                "</body>",
                '<script src="/assets/i.js"></script></body>'))
        os.symlink(outside, os.path.join(app, "dist"))
        return app, outside

    def test_import_rejects_dist_symlink(self):
        with tempfile.TemporaryDirectory() as tmp:
            app, outside = self._vite_app_with_dist_link(tmp)
            with self.assertRaises(ValueError):
                cli.import_project(app,
                                   out=os.path.join(tmp, "v.stardock"))
            # 外部 dist 的 index.html 未被改写、未被打包
            with open(os.path.join(outside, "index.html"),
                      encoding="utf-8") as f:
                self.assertIn('src="/assets/i.js"', f.read())
            self.assertFalse(os.path.exists(os.path.join(tmp, "v.stardock")))

    def test_mcp_import_rejects_dist_symlink_outside_roots(self):
        with tempfile.TemporaryDirectory() as tmp:
            roots = os.path.join(tmp, "roots")
            os.makedirs(roots)
            app, _outside = self._vite_app_with_dist_link(roots)
            # dist 指向 roots 外：把链接改指 tmp 下的外部目录
            os.unlink(os.path.join(app, "dist"))
            outside = os.path.join(tmp, "outside-dist")
            os.makedirs(outside)
            with open(os.path.join(outside, "index.html"), "w",
                      encoding="utf-8") as f:
                f.write(GOOD_HTML)
            os.symlink(outside, os.path.join(app, "dist"))
            old_env = os.environ.get("STARDOCK_MCP_ROOTS")
            os.environ["STARDOCK_MCP_ROOTS"] = roots
            try:
                loader = importlib.machinery.SourceFileLoader(
                    "stardock_mcp_test2", os.path.join(HERE, "stardock-mcp"))
                spec = importlib.util.spec_from_loader(
                    "stardock_mcp_test2", loader)
                mcp = importlib.util.module_from_spec(spec)
                loader.exec_module(mcp)
            finally:
                if old_env is None:
                    os.environ.pop("STARDOCK_MCP_ROOTS", None)
                else:
                    os.environ["STARDOCK_MCP_ROOTS"] = old_env
            with self.assertRaises(ValueError):
                mcp.call_tool("stardock_import", {"path": app})

    def _make_stardock_pkg(self, tmp, extra=None):
        pkg = os.path.join(tmp, "app.stardock")
        with zipfile.ZipFile(pkg, "w") as z:
            z.writestr("manifest.json", json.dumps({
                "formatVersion": 1, "name": "测试", "entry": "index.html"}))
            z.writestr("index.html", GOOD_HTML)
            for name, data in (extra or {}).items():
                z.writestr(name, data)
        return pkg

    def _run_unpack(self, pkg, out, force=False):
        argv = [sys.executable, os.path.join(HERE, "unpack-stardock"),
                pkg, "-o", out]
        if force:
            argv.append("--force")
        return subprocess.run(argv, capture_output=True, text=True)

    def test_unpack_rejects_out_symlink(self):
        with tempfile.TemporaryDirectory() as tmp:
            pkg = self._make_stardock_pkg(tmp)
            real = os.path.join(tmp, "real-out")
            os.makedirs(real)
            link = os.path.join(tmp, "link-out")
            os.symlink(real, link)
            r = self._run_unpack(pkg, link, force=True)
            self.assertNotEqual(r.returncode, 0, r.stdout + r.stderr)
            self.assertEqual(os.listdir(real), [])

    def test_unpack_hardlink_target_not_truncated_no_partial(self):
        with tempfile.TemporaryDirectory() as tmp:
            pkg = self._make_stardock_pkg(tmp, {"aaa.txt": "first"})
            outside = os.path.join(tmp, "outside-keep.txt")
            with open(outside, "w") as f:
                f.write("keep-me")
            out = os.path.join(tmp, "out")
            os.makedirs(out)
            try:
                os.link(outside, os.path.join(out, "index.html"))
            except OSError:
                self.skipTest("文件系统不支持硬链接")
            r = self._run_unpack(pkg, out, force=True)
            self.assertNotEqual(r.returncode, 0, r.stdout + r.stderr)
            with open(outside) as f:
                self.assertEqual(f.read(), "keep-me")
            # 预检先于写入：aaa.txt 不应落盘
            self.assertFalse(os.path.exists(os.path.join(out, "aaa.txt")))

    def test_unpack_parent_symlink_no_outside_mkdir(self):
        with tempfile.TemporaryDirectory() as tmp:
            pkg = self._make_stardock_pkg(
                tmp, {"sub/deep/evil.txt": "evil"})
            outside = os.path.join(tmp, "outside-dir")
            os.makedirs(outside)
            out = os.path.join(tmp, "out")
            os.makedirs(out)
            os.symlink(outside, os.path.join(out, "sub"))
            r = self._run_unpack(pkg, out, force=True)
            self.assertNotEqual(r.returncode, 0, r.stdout + r.stderr)
            # 旧实现先 makedirs 穿过链接在外部建 deep/ 才拒绝
            self.assertEqual(os.listdir(outside), [])

    def test_unpack_case_collision_rejected(self):
        with tempfile.TemporaryDirectory() as tmp:
            pkg = self._make_stardock_pkg(
                tmp, {"A.txt": "1", "a.txt": "2"})
            r = self._run_unpack(pkg, os.path.join(tmp, "out"))
            self.assertNotEqual(r.returncode, 0, r.stdout + r.stderr)


if __name__ == "__main__":
    unittest.main(verbosity=2)
