#!/usr/bin/env python3
"""星坞国内镜像链工具：多源竞速检查 / 断点续传下载 / 镜像缓存刷新 / 离线清单。

背景（见 docs/china-access.md）：GitHub 直连在国内可能慢或中断。仓库文件
（version.json / apps.json / catalog.json / .stardock 包）有多家零成本 CDN
镜像；Release 资产（IPA/APK/桌面 DMG/EXE）没有官方镜像，只能直连 GitHub，
靠断点续传 + 重试 + SHA256 校验兜底。本工具把这三件事做成一条命令：

  check     并发竞速全部镜像源，报状态码/耗时/大小/哈希，标出缓存滞后源
  fetch     对冲竞速拉取一个仓库文件（镜像先行、超时并行其它源，先到先得）
  download  下载 Release 资产：Range 断点续传、失败退避重试、多源切换、
            下完自动核对 Release 的 SHA256SUMS；失败保留 .part 并给出续传命令
  purge     发版推送后刷新 jsDelivr 缓存（@main 分支缓存可滞后数小时，
            purge 接口实测约 1 秒生效），避免用户拿到旧 version/apps/catalog
  manifest  打印离线包清单（资产名/大小/SHA256/直链 + 镜像地址），可存档转发

只用标准库。镜像源均为公开 CDN 对官方仓库的只读镜像，内容以官方仓库为准；
任何来源下载的安装包都必须过 SHA256 校验才可用（download 自动做）。
"""
import argparse, concurrent.futures, hashlib, json, os, sys, time
import urllib.error, urllib.request

REPO = "xiaoyuzhou21/htmlshell-ios"
GAMES = "xiaoyuzhou21/stardock-games"
UA = {"User-Agent": "StarDock-mirror-fetch/1.0 (+https://github.com/" + REPO + ")"}

# 仓库文件镜像模板：{repo}=owner/name，{path}=仓库内路径（main 分支）。
# 顺序即推荐顺序：jsDelivr 三节点（cdn/fastly/gcore 互为备份，单节点
# 缓存滞后时换节点即可）→ Statically → GitHack → JSDMirror → GitHub raw 源站。
MIRROR_TEMPLATES = [
    ("jsdelivr",   "https://cdn.jsdelivr.net/gh/{repo}@main/{path}"),
    ("jsdelivr-fastly", "https://fastly.jsdelivr.net/gh/{repo}@main/{path}"),
    ("jsdelivr-gcore",  "https://gcore.jsdelivr.net/gh/{repo}@main/{path}"),
    ("statically", "https://cdn.statically.io/gh/{repo}/main/{path}"),
    ("githack",    "https://rawcdn.githack.com/{repo}/main/{path}"),
    ("jsdmirror",  "https://cdn.jsdmirror.com/gh/{repo}@main/{path}"),
    ("github-raw", "https://raw.githubusercontent.com/{repo}/main/{path}"),
]

# 常用文件别名 -> (仓库, 路径)
ALIASES = {
    "version": (REPO, "version.json"),
    "apps": (REPO, "apps.json"),
    "catalog": (GAMES, "catalog.json"),
    "marks": (GAMES, "marks.json"),
}


def mirror_urls(repo, path):
    return [(name, tpl.format(repo=repo, path=path))
            for name, tpl in MIRROR_TEMPLATES]


def http_get(url, timeout=20, headers=None, limit=None):
    req = urllib.request.Request(url, headers={**UA, **(headers or {})})
    with urllib.request.urlopen(req, timeout=timeout) as r:
        return r.status, r.headers, r.read(limit) if limit else r.read()


def probe(name, url, timeout):
    t = time.time()
    try:
        status, headers, body = http_get(url, timeout=timeout)
        return {"name": name, "url": url, "status": status,
                "secs": time.time() - t, "size": len(body),
                "sha": hashlib.sha256(body).hexdigest(),
                "age": headers.get("age"), "body": body}
    except Exception as e:  # 网络错误/超时/HTTP 错误统一记为不可用
        code = getattr(e, "code", None)
        return {"name": name, "url": url, "status": code or "ERR",
                "secs": time.time() - t, "size": 0, "sha": None,
                "age": None, "body": b"", "error": str(e)}


def cmd_check(args):
    targets = args.targets or ["version", "apps", "catalog"]
    all_ok = True
    for target in targets:
        repo, path = ALIASES.get(target, (REPO, target))
        urls = mirror_urls(repo, path)
        with concurrent.futures.ThreadPoolExecutor(len(urls)) as ex:
            results = list(ex.map(lambda nu: probe(nu[0], nu[1], args.timeout), urls))
        # 以源站 github-raw 的哈希为“最新”基准；源站也挂时取多数派哈希。
        fresh = next((r["sha"] for r in results
                      if r["name"] == "github-raw" and r["sha"]), None)
        if not fresh:
            shas = [r["sha"] for r in results if r["sha"]]
            fresh = max(set(shas), key=shas.count) if shas else None
        print(f"\n== {target} ({repo}/{path}) ==")
        for r in sorted(results, key=lambda r: r["secs"]):
            if r["sha"]:
                state = "最新" if r["sha"] == fresh else "⚠️ 缓存滞后（旧内容）"
                print(f"  {r['name']:16s} {r['status']} {r['secs']:5.2f}s "
                      f"{r['size']:7d}B sha={r['sha'][:10]} {state}")
            else:
                print(f"  {r['name']:16s} {r['status']} {r['secs']:5.2f}s "
                      f"不可用: {r.get('error', '')[:80]}")
        good = [r for r in results if r["sha"] == fresh]
        if good:
            best = min(good, key=lambda r: r["secs"])
            print(f"  → 推荐源: {best['name']}（{best['secs']:.2f}s，内容最新）")
            print(f"    {best['url']}")
        else:
            all_ok = False
            print("  → ❌ 全部镜像不可用或内容不一致，稍后重试或换网络")
    return 0 if all_ok else 1


def cmd_fetch(args):
    repo, path = ALIASES.get(args.target, (REPO, args.target))
    urls = mirror_urls(repo, path)
    # 对冲竞速：全部并发，先返回且校验通过者胜（小文件并发成本可忽略；
    # 慢源在胜出后被放弃，不阻塞）。JSON 文件须能解析才算有效，
    # 防运营商劫持/门户页冒充。
    def valid(r):
        if not r["sha"]:
            return False
        if path.endswith(".json"):
            try:
                json.loads(r["body"])
            except Exception:
                return False
        return True
    with concurrent.futures.ThreadPoolExecutor(len(urls)) as ex:
        futs = {ex.submit(probe, n, u, args.timeout): n for n, u in urls}
        winner = None
        for fut in concurrent.futures.as_completed(futs):
            r = fut.result()
            print(f"  {r['name']:16s} {r['status']} {r['secs']:5.2f}s "
                  f"{r['size']}B", file=sys.stderr)
            if valid(r):
                winner = r
                break
    if not winner:
        print("❌ 全部镜像源失败：换网络/稍后重试，或用 check 看各源状态",
              file=sys.stderr)
        return 1
    print(f"→ 采用 {winner['name']}（{winner['secs']:.2f}s）{winner['url']}",
          file=sys.stderr)
    if args.output:
        with open(args.output, "wb") as f:
            f.write(winner["body"])
        print(f"已写入 {args.output}（{winner['size']}B，"
              f"sha256={winner['sha'][:16]}…）", file=sys.stderr)
    else:
        sys.stdout.buffer.write(winner["body"])
    return 0


def parse_sha256sums(text):
    out = {}
    for line in text.splitlines():
        parts = line.split()
        if len(parts) >= 2 and len(parts[0]) == 64:
            out[parts[1].lstrip("*")] = parts[0].lower()
    return out


def download_one(urls, dest, expect_sha, expect_size, retries, stall_timeout):
    """多源断点续传：.part 文件跨源/跨次运行续传，Range 续拉剩余部分；
    服务器不支持 Range（返回 200）则从头重下。返回 (ok, 说明)。"""
    part = dest + ".part"
    attempt = 0
    while attempt <= retries:
        have = os.path.getsize(part) if os.path.exists(part) else 0
        if expect_size and have > expect_size:
            os.remove(part)
            have = 0
        if expect_size and have == expect_size:
            break
        url = urls[attempt % len(urls)]
        headers = {"Range": f"bytes={have}-"} if have else {}
        try:
            req = urllib.request.Request(url, headers={**UA, **headers})
            with urllib.request.urlopen(req, timeout=stall_timeout) as r:
                if have and r.status == 200:
                    have = 0  # 服务器忽略 Range：从头来
                mode = "ab" if have else "wb"
                total = expect_size or (
                    have + int(r.headers.get("content-length") or 0) or None)
                done, t0, last = have, time.time(), 0
                with open(part, mode) as f:
                    while True:
                        chunk = r.read(256 * 1024)
                        if not chunk:
                            break
                        f.write(chunk)
                        done += len(chunk)
                        if done - last >= 4 * 1024 * 1024:
                            last = done
                            pct = f"{done * 100 // total}%" if total else "?"
                            rate = (done - have) / max(time.time() - t0, 0.1)
                            print(f"\r  {pct} {done // 1048576}MB "
                                  f"{rate / 1048576:.1f}MB/s", end="",
                                  file=sys.stderr)
                print("", file=sys.stderr)
            have = os.path.getsize(part)
            if expect_size and have < expect_size:
                raise IOError(f"连接中断：已下 {have}/{expect_size}B")
            break
        except Exception as e:
            attempt += 1
            have = os.path.getsize(part) if os.path.exists(part) else 0
            if attempt > retries:
                return False, (f"重试 {retries} 次仍失败（{e}）；已保留 "
                               f"{part}（{have}B），重跑同一命令即可续传")
            wait = min(2 ** attempt, 30)
            print(f"  ⚠️ 第 {attempt} 次失败（{e}），已下 {have}B，"
                  f"{wait}s 后换源续传…", file=sys.stderr)
            time.sleep(wait)
    if expect_sha:
        h = hashlib.sha256()
        with open(part, "rb") as f:
            for chunk in iter(lambda: f.read(1024 * 1024), b""):
                h.update(chunk)
        if h.hexdigest() != expect_sha:
            return False, (f"❌ SHA256 不符（期望 {expect_sha[:16]}…，实际 "
                           f"{h.hexdigest()[:16]}…）：文件已损坏或被篡改，"
                           f"不要使用；删除 {part} 后重下")
    os.replace(part, dest)
    return True, f"✅ {dest}（{os.path.getsize(dest)}B" + \
        ("，SHA256 校验通过）" if expect_sha else "，未校验哈希）")


def cmd_download(args):
    # 解析目标：资产名（配 --tag，默认最新版）或完整 URL。
    if args.target.startswith("https://"):
        urls, name = [args.target], args.target.rstrip("/").rsplit("/", 1)[-1]
        tag = None
    else:
        name = args.target
        tag = args.tag
        if not tag:  # 经镜像竞速读 version.json 拿最新 tag，不依赖 GitHub API
            repo, path = ALIASES["version"]
            for _, u in mirror_urls(repo, path):
                try:
                    _, _, body = http_get(u, timeout=10)
                    tag = json.loads(body)["tag"]
                    break
                except Exception:
                    continue
            if not tag:
                print("❌ 镜像与源站都拿不到 version.json，无法确定最新版；"
                      "可用 --tag vX.Y.Z 指定版本", file=sys.stderr)
                return 1
        urls = [f"https://github.com/{REPO}/releases/download/{tag}/{name}"]
    # 用户自备的加速前缀（不内置任何第三方代理：来路不明的代理可能篡改
    # 安装包；即便使用也必须过下面的 SHA256 校验）。
    for prefix in args.mirror_prefix or []:
        urls.append(prefix.rstrip("/") + "/" + urls[0])
    expect_sha, expect_size = args.sha256, args.size
    if tag and not expect_sha and name != "SHA256SUMS":
        try:  # 自动取同 Release 的 SHA256SUMS 核对（小文件，直连失败不阻塞）
            _, _, body = http_get(
                f"https://github.com/{REPO}/releases/download/{tag}/SHA256SUMS",
                timeout=15)
            expect_sha = parse_sha256sums(body.decode()).get(name)
        except Exception:
            print("  ⚠️ 取不到 SHA256SUMS，将无法自动校验哈希；"
                  "下完请到 Release 页人工核对", file=sys.stderr)
    dest = os.path.join(args.output_dir, name)
    print(f"下载 {name}" + (f"（{tag}）" if tag else "") +
          f"，共 {len(urls)} 个源，断点续传已开", file=sys.stderr)
    ok, msg = download_one(urls, dest, expect_sha, expect_size,
                           args.retries, args.stall_timeout)
    print(msg, file=sys.stderr)
    return 0 if ok else 1


def cmd_purge(args):
    """刷新 jsDelivr 对关键文件的分支缓存。发版流程：push 后立刻跑本命令，
    否则 @main 缓存可能让用户数小时内仍看到旧 version/apps/catalog。"""
    files = [(REPO, "version.json"), (REPO, "apps.json"),
             (GAMES, "catalog.json"), (GAMES, "marks.json")]
    ok = True
    for repo, path in files:
        url = f"https://purge.jsdelivr.net/gh/{repo}@main/{path}"
        r = probe("purge", url, args.timeout)
        for _ in range(2):  # purge 接口偶发失败，重试两次
            if r["sha"]:
                break
            time.sleep(1)
            r = probe("purge", url, args.timeout)
        print(f"  {repo}/{path}: {r['status']} {r['secs']:.2f}s")
        ok = ok and bool(r["sha"])
    print("✅ jsDelivr 缓存已刷新" if ok else
          "⚠️ 部分刷新失败，稍后重跑；或等缓存自然过期")
    return 0 if ok else 1


def cmd_manifest(args):
    tag = args.tag
    if not tag:
        repo, path = ALIASES["version"]
        for _, u in mirror_urls(repo, path):
            try:
                tag = json.loads(http_get(u, timeout=10)[2])["tag"]
                break
            except Exception:
                continue
    if not tag:
        print("❌ 拿不到最新版本号，可用 --tag 指定", file=sys.stderr)
        return 1
    sums = {}
    try:
        sums = parse_sha256sums(http_get(
            f"https://github.com/{REPO}/releases/download/{tag}/SHA256SUMS",
            timeout=15)[2].decode())
    except Exception:
        print("⚠️ 取不到 SHA256SUMS，清单将缺哈希", file=sys.stderr)
    assets = sorted(sums) or ["（未知：SHA256SUMS 不可达）"]
    if args.json:
        print(json.dumps({
            "tag": tag, "repo": REPO,
            "releaseUrl": f"https://github.com/{REPO}/releases/tag/{tag}",
            "assets": [{"name": a, "sha256": sums.get(a),
                        "url": f"https://github.com/{REPO}/releases/"
                               f"download/{tag}/{a}"} for a in assets],
            "mirrors": {k: [u for _, u in mirror_urls(r, p)]
                        for k, (r, p) in ALIASES.items()},
        }, ensure_ascii=False, indent=2))
    else:
        print(f"# 星坞离线包清单 {tag}\n")
        print(f"Release 页：https://github.com/{REPO}/releases/tag/{tag}\n")
        print("| 资产 | SHA256（前16位） | 直链 |")
        print("| --- | --- | --- |")
        for a in assets:
            print(f"| {a} | {(sums.get(a) or '?')[:16]}… | "
                  f"https://github.com/{REPO}/releases/download/{tag}/{a} |")
        print("\n仓库文件镜像（任选其一，内容一致）：")
        for k, (r, p) in ALIASES.items():
            print(f"- {k}: " + " / ".join(u for _, u in mirror_urls(r, p)[:3]))
        print("\n下载慢/中断：python3 tools/mirror-fetch.py download <资产名>"
              "（断点续传+自动校验哈希）")
    return 0


def cmd_self_test(args):
    """离线自测：本地 HTTP 服务器模拟断连+Range，验证续传与哈希校验。"""
    import http.server, tempfile, threading
    payload = os.urandom(300_000)
    sha = hashlib.sha256(payload).hexdigest()
    state = {"hits": 0}

    class H(http.server.BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def do_GET(self):
            state["hits"] += 1
            rng = self.headers.get("Range")
            start = int(rng.split("=")[1].split("-")[0]) if rng else 0
            body = payload[start:]
            self.send_response(206 if start else 200)
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            if state["hits"] == 1:  # 第一次连接中途断开
                self.wfile.write(body[:100_000])
                self.connection.close()
                return
            self.wfile.write(body)

    srv = http.server.HTTPServer(("127.0.0.1", 0), H)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    url = f"http://127.0.0.1:{srv.server_port}/pkg.bin"
    with tempfile.TemporaryDirectory() as d:
        dest = os.path.join(d, "pkg.bin")
        ok, msg = download_one([url], dest, sha, len(payload), 3, 5)
        assert ok, msg
        assert open(dest, "rb").read() == payload
        assert state["hits"] >= 2, "应发生断点续传"
        # 哈希不符必须拦截
        ok2, _ = download_one([url], dest + "2", "0" * 64, len(payload), 0, 5)
        assert not ok2
    srv.shutdown()
    print("self-test OK：断连续传、Range 续拉、SHA256 拦截均通过")
    return 0


def main():
    ap = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    sub = ap.add_subparsers(dest="cmd", required=True)
    p = sub.add_parser("check", help="竞速检查全部镜像源")
    p.add_argument("targets", nargs="*", help="version/apps/catalog/仓库内路径")
    p.add_argument("--timeout", type=float, default=15)
    p.set_defaults(fn=cmd_check)
    p = sub.add_parser("fetch", help="多源竞速拉取仓库文件")
    p.add_argument("target", help="version/apps/catalog/仓库内路径")
    p.add_argument("-o", "--output")
    p.add_argument("--timeout", type=float, default=20)
    p.set_defaults(fn=cmd_fetch)
    p = sub.add_parser("download", help="断点续传下载 Release 资产")
    p.add_argument("target", help="资产名（如 StarDock-3.23.0-unsigned.ipa）或完整 URL")
    p.add_argument("--tag", help="Release 标签，默认经镜像读最新版")
    p.add_argument("-d", "--output-dir", default=".")
    p.add_argument("--sha256", help="期望哈希（默认自动取 SHA256SUMS）")
    p.add_argument("--size", type=int, help="期望大小（字节）")
    p.add_argument("--retries", type=int, default=5)
    p.add_argument("--stall-timeout", type=float, default=30,
                   help="无数据超时秒数，超时换源续传")
    p.add_argument("--mirror-prefix", action="append",
                   help="自备加速前缀（可重复）；不内置第三方代理")
    p.set_defaults(fn=cmd_download)
    p = sub.add_parser("purge", help="刷新 jsDelivr 缓存（发版 push 后跑）")
    p.add_argument("--timeout", type=float, default=15)
    p.set_defaults(fn=cmd_purge)
    p = sub.add_parser("manifest", help="打印离线包清单")
    p.add_argument("--tag")
    p.add_argument("--json", action="store_true")
    p.set_defaults(fn=cmd_manifest)
    p = sub.add_parser("self-test", help="离线自测断点续传与哈希校验")
    p.set_defaults(fn=cmd_self_test)
    args = ap.parse_args()
    return args.fn(args)


if __name__ == "__main__":
    sys.exit(main())
