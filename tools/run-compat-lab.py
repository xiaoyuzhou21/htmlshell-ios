#!/usr/bin/env python3
"""兼容测试集无头真运行门禁：本地静态服务 + Chromium 无头跑 compat-lab。

不是存在性检查：真打开 examples/compat-lab/，等自动项全部跑完
（页面置 window.__compatLabDone / 标题 compat-lab-done），解析报告
JSON 并按阈值判定。核心项在现代 Chromium 上应全过（STO-02/LIFE-05
首次埋点为 ⚠️，本脚本预埋后重跑第二遍再判定）。

用法：
  python3 tools/run-compat-lab.py [--json] [--chrome PATH]
Chromium 定位顺序：--chrome > $CHROME_BIN > PATH 中的
chromium/google-chrome/chrome > ~/.cache/ms-playwright 下的
chrome-headless-shell。找不到则退出码 2 并说明（不假装跑过）。

退出码：0 通过 / 1 核心项失败 / 2 环境缺失或页面未跑完。
"""
import argparse
import base64
import functools
import glob
import http.server
import json
import os
import pathlib
import re
import shutil
import socket
import struct
import subprocess
import sys
import threading
import time
import urllib.request

ROOT = pathlib.Path(__file__).resolve().parent.parent
LAB = ROOT / "examples" / "compat-lab"


def find_chrome(explicit):
    candidates = [explicit, os.environ.get("CHROME_BIN")]
    for name in ("chromium", "chromium-browser", "google-chrome",
                 "google-chrome-stable", "chrome"):
        candidates.append(shutil.which(name))
    candidates += sorted(glob.glob(str(
        pathlib.Path.home() / ".cache/ms-playwright/*/chrome-headless-shell-linux64/chrome-headless-shell")))
    candidates += sorted(glob.glob(str(
        pathlib.Path.home() / ".cache/ms-playwright/*/chrome-linux/chrome")))
    for c in candidates:
        if c and pathlib.Path(c).exists():
            return c
    return None


class LabHandler(http.server.SimpleHTTPRequestHandler):
    """静态服务 + SPA 回退 + Range（与宿主托管语义对齐的最小实现）。

    - 无扩展名路径回退 index.html（NET-05）
    - .wasm MIME 由 mimetypes 保证 application/wasm（WASM-02）
    - Range 请求回 206（NET-03）
    """
    extensions_map = {
        **http.server.SimpleHTTPRequestHandler.extensions_map,
        ".wasm": "application/wasm",
        ".js": "text/javascript",
        ".json": "application/json",
        ".css": "text/css",
        ".png": "image/png",
    }

    def log_message(self, *args):  # 静默
        pass

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        fs_path = self.translate_path(path)
        if not pathlib.Path(fs_path).exists() and "." not in pathlib.PurePosixPath(path).name:
            self.path = "/index.html"
            fs_path = self.translate_path(self.path)
        range_header = self.headers.get("Range")
        if range_header and pathlib.Path(fs_path).is_file():
            m = re.match(r"bytes=(\d+)-(\d*)", range_header)
            if m:
                data = pathlib.Path(fs_path).read_bytes()
                start = int(m.group(1))
                end = int(m.group(2)) if m.group(2) else len(data) - 1
                end = min(end, len(data) - 1)
                chunk = data[start:end + 1]
                self.send_response(206)
                self.send_header("Content-Type", self.guess_type(fs_path))
                self.send_header("Content-Range",
                                 f"bytes {start}-{end}/{len(data)}")
                self.send_header("Content-Length", str(len(chunk)))
                self.end_headers()
                self.wfile.write(chunk)
                return
        super().do_GET()


class CdpSocket:
    """最小 WebSocket 客户端（stdlib only），够 CDP 文本帧往返。

    不用 --virtual-time-budget：虚拟时间会让 IndexedDB/rAF 假超时。
    CDP 实时等待页面置 __compatLabDone，才是真运行。
    """

    def __init__(self, ws_url):
        m = re.match(r"ws://([^:/]+):(\d+)(/.*)", ws_url)
        self.sock = socket.create_connection((m.group(1), int(m.group(2))), timeout=30)
        key = base64.b64encode(os.urandom(16)).decode()
        req = (f"GET {m.group(3)} HTTP/1.1\r\nHost: {m.group(1)}:{m.group(2)}\r\n"
               "Upgrade: websocket\r\nConnection: Upgrade\r\n"
               f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n")
        self.sock.sendall(req.encode())
        buf = b""
        while b"\r\n\r\n" not in buf:
            chunk = self.sock.recv(4096)
            if not chunk:
                raise RuntimeError("CDP WebSocket 握手失败")
            buf += chunk
        if b"101" not in buf.split(b"\r\n", 1)[0]:
            raise RuntimeError(f"CDP WebSocket 握手被拒：{buf[:200]!r}")
        self.buf = buf.split(b"\r\n\r\n", 1)[1]
        self.next_id = 0

    def _read_exact(self, n):
        while len(self.buf) < n:
            chunk = self.sock.recv(65536)
            if not chunk:
                raise RuntimeError("CDP 连接关闭")
            self.buf += chunk
        out, self.buf = self.buf[:n], self.buf[n:]
        return out

    def _send_frame(self, payload, opcode=1):
        data = payload.encode() if isinstance(payload, str) else payload
        mask = os.urandom(4)
        header = bytes([0x80 | opcode])
        if len(data) < 126:
            header += bytes([0x80 | len(data)])
        elif len(data) < 65536:
            header += bytes([0x80 | 126]) + struct.pack(">H", len(data))
        else:
            header += bytes([0x80 | 127]) + struct.pack(">Q", len(data))
        masked = bytes(b ^ mask[i % 4] for i, b in enumerate(data))
        self.sock.sendall(header + mask + masked)

    def _recv_message(self):
        payload = b""
        while True:
            h = self._read_exact(2)
            fin, opcode = h[0] & 0x80, h[0] & 0x0F
            length = h[1] & 0x7F
            if length == 126:
                length = struct.unpack(">H", self._read_exact(2))[0]
            elif length == 127:
                length = struct.unpack(">Q", self._read_exact(8))[0]
            data = self._read_exact(length) if length else b""
            if opcode == 9:  # ping -> pong
                self._send_frame(data, opcode=10)
                continue
            if opcode == 8:
                raise RuntimeError("CDP 连接被关闭")
            payload += data
            if fin:
                return payload.decode("utf-8", "replace")

    def call(self, method, params=None):
        self.next_id += 1
        mid = self.next_id
        self._send_frame(json.dumps({"id": mid, "method": method,
                                     "params": params or {}}))
        while True:
            msg = json.loads(self._recv_message())
            if msg.get("id") == mid:
                if "error" in msg:
                    raise RuntimeError(f"CDP {method} 失败：{msg['error']}")
                return msg.get("result", {})

    def evaluate(self, expr):
        r = self.call("Runtime.evaluate",
                      {"expression": expr, "returnByValue": True})
        if r.get("exceptionDetails"):
            raise RuntimeError(f"页面求值异常：{r['exceptionDetails']}")
        return r.get("result", {}).get("value")


def run_lab(chrome, url, profile_dir):
    """启动无头 Chromium 跑两遍（第二遍验持久项），返回第二遍报告。"""
    proc = subprocess.Popen(
        [chrome, "--headless", "--disable-gpu", "--no-sandbox",
         "--disable-dev-shm-usage", "--mute-audio",
         "--enable-unsafe-swiftshader",
         "--autoplay-policy=no-user-gesture-required",
         f"--user-data-dir={profile_dir}",
         "--remote-debugging-port=0", url],
        stdout=subprocess.DEVNULL, stderr=subprocess.PIPE, text=True)
    try:
        # DevTools 端口从 stderr 的 "DevTools listening on ws://..." 读
        ws_browser = None
        deadline = time.time() + 30
        while time.time() < deadline:
            line = proc.stderr.readline()
            if not line:
                break
            m = re.search(r"DevTools listening on (ws://\S+)", line)
            if m:
                ws_browser = m.group(1)
                break
        if not ws_browser:
            raise RuntimeError("Chromium 未输出 DevTools 端口")
        port = int(re.match(r"ws://[^:/]+:(\d+)", ws_browser).group(1))
        page_ws = None
        for _ in range(50):
            try:
                with urllib.request.urlopen(
                        f"http://127.0.0.1:{port}/json/list", timeout=2) as r:
                    targets = json.loads(r.read())
                page = next((x for x in targets if x.get("type") == "page"), None)
                if page:
                    page_ws = page["webSocketDebuggerUrl"]
                    break
            except Exception:  # noqa: BLE001 - 等 DevTools 就绪
                pass
            time.sleep(0.2)
        if not page_ws:
            raise RuntimeError("找不到页面 target")
        cdp = CdpSocket(page_ws)
        report = None
        for round_no in (1, 2):
            deadline = time.time() + 90
            while time.time() < deadline:
                if cdp.evaluate("window.__compatLabDone === true"):
                    break
                time.sleep(0.25)
            else:
                raise RuntimeError(f"第 {round_no} 遍自动项 90s 未跑完")
            report = json.loads(cdp.evaluate(
                "document.getElementById('report').value"))
            if round_no == 1:
                cdp.evaluate("location.reload()")
                time.sleep(0.5)
        return report
    finally:
        proc.terminate()
        try:
            proc.wait(timeout=10)
        except subprocess.TimeoutExpired:
            proc.kill()


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--json", action="store_true")
    ap.add_argument("--chrome", default=None)
    args = ap.parse_args()

    chrome = find_chrome(args.chrome)
    if not chrome:
        print("❌ 找不到 Chromium/Chrome（设 CHROME_BIN 或 --chrome 指定）。"
              "未实跑，不假装通过。", file=sys.stderr)
        return 2

    handler = functools.partial(LabHandler, directory=str(LAB))
    server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), handler)
    port = server.server_address[1]
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    import tempfile
    profile = tempfile.mkdtemp(prefix="compat-lab-profile-")
    try:
        url = f"http://127.0.0.1:{port}/index.html"
        report = run_lab(chrome, url, profile)  # 两遍：第二遍验持久项
    except Exception as e:  # noqa: BLE001
        print(f"❌ 无头真运行失败：{e}", file=sys.stderr)
        return 2
    finally:
        server.shutdown()
        shutil.rmtree(profile, ignore_errors=True)

    summary = report["summary"]
    core_fail = [r for r in report["results"]
                 if r["level"] == "core" and r["status"] == "fail"]
    core_warn = [r for r in report["results"]
                 if r["level"] == "core" and r["status"] == "warn"]
    opt_fail = [r for r in report["results"]
                if r["level"] == "opt" and r["status"] == "fail"]

    if args.json:
        print(json.dumps(report, ensure_ascii=False, indent=2))
    else:
        print(f"兼容实验室无头真运行（{chrome}）")
        print(f"  核心 {summary['core']['pass']}/{summary['core']['total']} 通过，"
              f"降级 {summary['core']['warn']}，失败 {summary['core']['fail']}")
        print(f"  可选 {summary['opt']['pass']}/{summary['opt']['total']} 通过，"
              f"降级 {summary['opt']['warn']}，失败 {summary['opt']['fail']}")
        print(f"  手工 {summary['manual']['pending']} 项待判（无头不判定）")
        for r in core_fail + core_warn:
            print(f"  {'❌' if r['status'] == 'fail' else '⚠️'} {r['id']} {r['name']}：{r['detail']}")
        for r in opt_fail:
            print(f"  ❌(可选) {r['id']} {r['name']}：{r['detail']}")

    # 门禁：核心失败或可选以抛错形态失败 = 不通过。核心降级（⚠️）
    # 在现代 Chromium 上同样视为回归（如安全上下文/根托管坏了），
    # 唯一登记例外 MED-01：开源 Chromium 无 H.264 专有编解码，
    # WebM 可播即降级通过（正式版三端均支持 H.264，见 compat-testset）。
    allowed_warn = {"MED-01"}
    bad_warn = [r for r in core_warn if r["id"] not in allowed_warn]
    if core_fail or bad_warn or opt_fail:
        print("❌ 兼容门禁未过：核心项必须全 ✅（登记例外 MED-01 编解码降级），"
              "可选项失败只能是 ⚠️ 降级形态。", file=sys.stderr)
        return 1
    if not args.json:
        print("✅ 兼容门禁通过：核心全 ✅（MED-01 编解码降级除外），可选无 ❌。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
