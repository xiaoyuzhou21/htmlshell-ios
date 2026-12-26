#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""check-stardock-conformance — .stardock 格式 / StarDock API 一致性校验。

规范: docs/stardock-package.md（格式定版）+ docs/stardock-api-standard.md（API 标准）
向量: docs/stardock-format-test-vectors.json / docs/stardock-api-test-vectors.json

用法:
  check-stardock-conformance.py check <包.stardock|文件夹> [--json]
      严格校验单个包（错误码 SD-FMT-*，见格式规范 §严格校验与错误码）。
      与 tools/pack-stardock --check 的关系：--check 是导入前基线校验
      （宽容、向前兼容）；本工具是标准一致性校验（更严：未知字段、
      旧写法、格式瑕疵以 warning 报告，结构性问题以 error 报告）。
      退出码 0 = 无 error（可有 warning），1 = 有 error，2 = 用法错误。
  check-stardock-conformance.py vectors [--json] [--report 报告.md]
      跑格式一致性测试向量集（合法/非法/带警告案例），逐条比对
      期望结论与期望错误码，输出报告。全部通过退出码 0。
  check-stardock-conformance.py api [--json]
      校验 API 向量集声明的 v2 表面（能力→权限映射、方法清单）
      与仓库 api/stardock-api.js 单一真源一致（静态比对；
      运行时行为由 tools/test-stardock-conformance.py 经 Node 实测，
      四端真机由 examples/api-conformance 自测页实测）。
"""
import importlib.machinery
import importlib.util
import io
import json
import os
import re
import stat
import sys
import zipfile

HERE = os.path.dirname(os.path.realpath(__file__))
ROOT = os.path.dirname(HERE)


def _load_pack():
    loader = importlib.machinery.SourceFileLoader(
        "pack_stardock", os.path.join(HERE, "pack-stardock"))
    spec = importlib.util.spec_from_loader("pack_stardock", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


pack = _load_pack()
sp = pack.sp

# 权限枚举定版（16 项，与 api/permission-core.js PERMISSIONS 同序同集）
PERMISSIONS = ["network", "lan", "storage", "camera", "microphone",
               "location", "clipboard", "downloads", "notifications",
               "sensors", "bluetooth", "nfc", "secureStore",
               "backgroundSync", "files", "photos"]
BASELINE = ["network", "storage"]
KNOWN_FIELDS = {"formatVersion", "id", "name", "version", "author",
                "description", "icon", "entry", "permissions",
                "networkAllowlist", "permissionReasons", "lan",
                "minAppVersion", "themeColor", "homepage", "license",
                "sha256", "signature", "provenance", "encryption"}
HEX64 = re.compile(r"^[0-9a-fA-F]{64}$")
ID_RE = re.compile(
    r"^[a-z0-9]+(?:-[a-z0-9]+)*(?:\.[a-z0-9]+(?:-[a-z0-9]+)*)+$", re.I)
VERSION_RE = re.compile(r"^\d+(?:\.\d+){0,3}(?:[-+][0-9A-Za-z.-]+)?$")
HOST_RE = re.compile(
    r"^(?:\*\.)?[a-z0-9](?:[a-z0-9-]*[a-z0-9])?"
    r"(?:\.[a-z0-9](?:[a-z0-9-]*[a-z0-9])?)+$")
LAN_PROTOCOL_RE = re.compile(r"^stardock-lan/(\d+)$")
MAX_ICON_BYTES = 1024 * 1024


class Findings:
    def __init__(self):
        self.items = []

    def error(self, code, msg):
        self.items.append({"code": code, "level": "error", "message": msg})

    def warn(self, code, msg):
        self.items.append({"code": code, "level": "warning", "message": msg})

    @property
    def errors(self):
        return [i for i in self.items if i["level"] == "error"]

    @property
    def warnings(self):
        return [i for i in self.items if i["level"] == "warning"]


def _is_int(v):
    return isinstance(v, int) and not isinstance(v, bool)


def strict_validate(manifest, names, sizes):
    """manifest 对象 + 包内文件清单的严格校验（不含容器/哈希层）。"""
    f = Findings()
    if not isinstance(manifest, dict):
        f.error("SD-FMT-110", "manifest.json 不是 JSON 对象")
        return f
    for k in manifest:
        if k not in KNOWN_FIELDS:
            f.warn("SD-FMT-190", f"未知顶层字段（向前兼容，读取方忽略）: {k}")
    fv = manifest.get("formatVersion")
    if not _is_int(fv) or fv not in (1, 2):
        f.error("SD-FMT-111",
                f"formatVersion 必须为整数 1（普通包）或 2（加密包），实际 {fv!r}")
    if "encryption" in manifest and fv != 2:
        f.error("SD-FMT-112", "带 encryption 的包 formatVersion 必须为 2")
    if fv == 2 and "encryption" not in manifest:
        f.error("SD-FMT-112", "formatVersion=2 仅用于加密包，必须带 encryption")
    if "encryption" in manifest:
        errs, warns, _ = sp.validate_encryption(manifest, names)
        for e in errs:
            f.error("SD-FMT-113", e)
        for w in warns:
            f.warn("SD-FMT-193", w)

    name = manifest.get("name")
    if not isinstance(name, str) or not name.strip():
        f.error("SD-FMT-120", "name 必填且为非空字符串")
    elif len(name) > 60:
        f.error("SD-FMT-120", "name 超过 60 字符")
    app_id = manifest.get("id")
    if app_id is not None:
        if not isinstance(app_id, str) or not app_id or len(app_id) > 128:
            f.error("SD-FMT-121", "id 必须是 ≤128 字符的非空字符串")
        elif not ID_RE.match(app_id):
            f.warn("SD-FMT-191",
                   "id 建议反域名形式（如 com.example.myapp），"
                   f"当前 {app_id!r} 仍可导入但更新匹配靠它、勿中途改名")
    version = manifest.get("version")
    if version is not None:
        if not isinstance(version, str) or len(version) > 32:
            f.error("SD-FMT-122", "version 必须是长度 ≤32 的字符串")
        elif not VERSION_RE.match(version):
            f.warn("SD-FMT-192", f"version 建议点分数字形式（如 1.0.0）: {version!r}")
    for field, cap in (("author", 80), ("description", 500),
                       ("license", 64)):
        v = manifest.get(field)
        if v is not None and (not isinstance(v, str) or len(v) > cap):
            f.error("SD-FMT-123", f"{field} 必须是长度 ≤{cap} 的字符串")
    if not manifest.get("author"):
        f.warn("SD-FMT-194", "建议填写 author（版权归属/防冒充）")

    entry = manifest.get("entry", "index.html")
    if not isinstance(entry, str) or pack.bad_path(entry):
        f.error("SD-FMT-130", f"入口路径非法: {entry!r}")
    elif entry not in names:
        f.error("SD-FMT-131", f"入口文件不存在: {entry}")
    icon = manifest.get("icon")
    if icon is not None:
        if not isinstance(icon, str) or pack.bad_path(icon):
            f.error("SD-FMT-132", f"图标路径非法: {icon!r}")
        elif icon not in names:
            f.error("SD-FMT-132", f"图标文件不存在: {icon}")
        else:
            if sizes.get(icon, 0) > MAX_ICON_BYTES:
                f.error("SD-FMT-133", "图标超过 1 MB 上限")
            if not icon.lower().endswith((".png", ".svg", ".jpg", ".jpeg",
                                           ".webp")):
                f.warn("SD-FMT-195", f"图标建议 PNG/SVG: {icon}")

    perms = manifest.get("permissions", [])
    declared = []
    if not isinstance(perms, list) or any(not isinstance(p, str)
                                          for p in perms):
        f.error("SD-FMT-140", "permissions 必须是字符串数组")
    else:
        if len(perms) > pack.MAX_PERMISSIONS:
            f.error("SD-FMT-140",
                    f"permissions 过多（>{pack.MAX_PERMISSIONS}）")
        seen = set()
        for p in perms:
            if p in seen:
                f.warn("SD-FMT-196", f"permissions 重复声明: {p}")
            seen.add(p)
            if len(p) > 48:
                f.error("SD-FMT-140", f"权限名过长: {p[:60]}")
            elif p not in PERMISSIONS:
                f.warn("SD-FMT-197",
                       f"未知权限（向前兼容，读取方忽略并在导入确认标注）: {p}")
            else:
                declared.append(p)

    allow = manifest.get("networkAllowlist")
    if allow is not None:
        if not isinstance(allow, list) or any(not isinstance(h, str)
                                              for h in allow):
            f.error("SD-FMT-141", "networkAllowlist 必须是字符串数组")
        else:
            if len(allow) > 64:
                f.error("SD-FMT-141", "networkAllowlist 超过 64 条")
            seen = set()
            for h in allow:
                if h in seen:
                    f.warn("SD-FMT-196", f"networkAllowlist 重复条目: {h}")
                seen.add(h)
                if not HOST_RE.match(h.strip().lower().rstrip(".")):
                    f.error("SD-FMT-141",
                            f"networkAllowlist 条目非法（精确域名或 "
                            f"*.单层通配）: {h!r}")
            if "network" not in declared:
                f.warn("SD-FMT-198",
                       "声明了 networkAllowlist 却未声明 network 权限，"
                       "白名单不会生效")

    reasons = manifest.get("permissionReasons")
    if reasons is not None:
        if not isinstance(reasons, dict):
            f.error("SD-FMT-142", "permissionReasons 必须是对象")
        else:
            for k, v in reasons.items():
                if k not in PERMISSIONS:
                    f.warn("SD-FMT-197", f"permissionReasons 未知权限键: {k}")
                elif k not in declared:
                    f.warn("SD-FMT-198",
                           f"permissionReasons 为未声明权限写了理由: {k}")
                if not isinstance(v, str) or len(v) > 200:
                    f.error("SD-FMT-142",
                            f"permissionReasons.{k} 必须是 ≤200 字符字符串")

    lan = manifest.get("lan")
    if lan is not None:
        if not isinstance(lan, dict):
            f.error("SD-FMT-150", "lan 必须是对象 {supported, required, protocol}")
        else:
            for k in ("supported", "required"):
                if k in lan and not isinstance(lan[k], bool):
                    f.error("SD-FMT-150", f"lan.{k} 必须是布尔值")
            if lan.get("required") and not lan.get("supported"):
                f.error("SD-FMT-151",
                        "lan.required=true 时 lan.supported 必须为 true")
            proto = lan.get("protocol")
            if proto is not None:
                if _is_int(proto) and proto >= 1:
                    f.warn("SD-FMT-199",
                           "lan.protocol 整数写法为旧式，定版写法为字符串 "
                           f"\"stardock-lan/{proto}\"（读取方两者都须接受）")
                elif isinstance(proto, str) and LAN_PROTOCOL_RE.match(proto):
                    pass
                else:
                    f.error("SD-FMT-152",
                            "lan.protocol 必须是 \"stardock-lan/<主版本>\" "
                            f"（旧式整数亦可），实际 {proto!r}")
            if lan.get("supported") and "lan" not in declared:
                f.warn("SD-FMT-198",
                       "lan.supported=true 却未声明 lan 权限，联机能力"
                       "会被权限闸拒绝")

    theme = manifest.get("themeColor")
    if theme is not None and (not isinstance(theme, str)
                              or not re.match(r"^#[0-9a-fA-F]{6}$", theme)):
        f.error("SD-FMT-160", f"themeColor 必须是 #RRGGBB: {theme!r}")
    home = manifest.get("homepage")
    if home is not None and (not isinstance(home, str)
                             or not re.match(r"^https?://", home)
                             or len(home) > 2048):
        f.error("SD-FMT-161", "homepage 必须是 http(s) URL（≤2048 字符）")
    minv = manifest.get("minAppVersion")
    if minv is not None:
        if not isinstance(minv, str):
            f.error("SD-FMT-162", "minAppVersion 必须是字符串")
        elif not VERSION_RE.match(minv):
            f.warn("SD-FMT-192",
                   f"minAppVersion 建议点分数字形式: {minv!r}；注意单值"
                   "无法表达三端不同版本号，联机包优先声明 lan.protocol")

    sha = manifest.get("sha256")
    if sha is not None:
        if not isinstance(sha, str) or not HEX64.match(sha):
            f.error("SD-FMT-170", "sha256 必须是 64 位十六进制")
        elif sha != sha.lower():
            f.warn("SD-FMT-193", "sha256 应为小写十六进制")
    sig = manifest.get("signature")
    if sig is not None:
        if not isinstance(sig, str) or len(sig) > 8192:
            f.error("SD-FMT-171", "signature 必须是 ≤8192 字符字符串")
        else:
            f.warn("SD-FMT-193",
                   "signature 为预留字段，当前规范未定义算法，"
                   "读取方不得据此显示已验证作者")
    prov = manifest.get("provenance")
    if prov is not None:
        errs, warns = pack.validate_provenance(prov)
        for e in errs:
            f.error("SD-FMT-180", e)
        for w in warns:
            f.warn("SD-FMT-193", w)
        if isinstance(prov, dict):
            off = prov.get("officialSource")
            if off is not None and (not isinstance(off, str)
                                    or len(off) > 128):
                f.error("SD-FMT-180",
                        "provenance.officialSource 必须是 ≤128 字符字符串"
                        "（预留标识，未经签名验证不得据此显示官方来源）")
            if (isinstance(sha, str) and isinstance(prov.get("packageSha256"), str)
                    and sha.lower() != prov["packageSha256"].lower()):
                f.error("SD-FMT-181",
                        "顶层 sha256 与 provenance.packageSha256 不一致")
    return f


def check_zip_bytes(data):
    """容器层 + manifest 层 + 哈希层全量严格校验，返回 Findings。"""
    f = Findings()
    try:
        z = zipfile.ZipFile(io.BytesIO(data))
        infos = z.infolist()
    except zipfile.BadZipFile as e:
        f.error("SD-FMT-100", f"不是合法 ZIP 容器: {e}")
        return f, None
    if len(infos) > pack.MAX_ENTRIES:
        f.error("SD-FMT-101", f"条目过多（>{pack.MAX_ENTRIES}）")
    names, sizes, total = [], {}, 0
    for info in infos:
        n = info.filename
        if info.is_dir():
            continue
        names.append(n)
        sizes[n] = info.file_size
        total += info.file_size
        mode = (info.external_attr >> 16) & 0xFFFF
        if stat.S_ISLNK(mode):
            f.error("SD-FMT-102", f"含符号链接条目: {pack.clean(n)}")
        if info.flag_bits & 0x1:
            f.error("SD-FMT-103", f"含 ZIP 加密条目: {pack.clean(n)}")
        if "\\" in n:
            f.error("SD-FMT-104",
                    f"条目路径须用 POSIX 分隔符 /，不得含反斜杠: {pack.clean(n)}")
        if pack.bad_path(n):
            f.error("SD-FMT-104", f"非法路径（绝对/穿越）: {pack.clean(n)}")
        if info.file_size > pack.MAX_FILE_BYTES:
            f.error("SD-FMT-105", f"单文件过大: {pack.clean(n)}")
    if total > pack.MAX_TOTAL_BYTES:
        f.error("SD-FMT-105", "解压总量过大")
    if len(names) != len(set(names)):
        f.error("SD-FMT-106", "包内有重复条目，内容哈希无法确定")
    if "manifest.json" not in names:
        f.error("SD-FMT-107",
                "根目录缺少 manifest.json（普通 ZIP 可导入，但不是 "
                ".stardock 包）")
        return f, None
    try:
        with z.open("manifest.json") as fh:
            raw = fh.read(pack.MAX_MANIFEST_BYTES + 1)
        manifest = pack.parse_manifest(raw)
    except (ValueError, RuntimeError) as e:
        f.error("SD-FMT-108", f"manifest.json 解析失败: {pack.clean(e)}")
        return f, None
    inner = strict_validate(manifest, names, sizes)
    f.items += inner.items
    # 哈希层：声明了就必须与规范化内容哈希一致（流式读，CRC 一并验）
    if isinstance(manifest, dict):
        declared = []
        prov = manifest.get("provenance")
        if isinstance(prov, dict) and isinstance(prov.get("packageSha256"), str):
            declared.append(("provenance.packageSha256", prov["packageSha256"]))
        if isinstance(manifest.get("sha256"), str):
            declared.append(("sha256", manifest["sha256"]))
        if declared and len(names) == len(set(names)):
            files = {}
            try:
                for n in names:
                    files[n] = z.read(n)
                actual = pack.content_sha256(manifest, files)
            except (RuntimeError, zipfile.BadZipFile) as e:
                f.error("SD-FMT-109", f"条目读取/CRC 校验失败: {pack.clean(e)}")
                actual = None
            if actual:
                for label, value in declared:
                    if HEX64.match(value) and value.lower() != actual:
                        f.error("SD-FMT-181",
                                f"{label} 与内容哈希不一致（声明 "
                                f"{value[:12]}…，实际 {actual[:12]}…），"
                                "内容可能已被篡改或改后未重新打包")
    return f, manifest if isinstance(manifest, dict) else None


def check_path(path):
    if os.path.isdir(path):
        names, sizes, files = [], {}, {}
        for root, dirs, fns in os.walk(path):
            dirs[:] = [d for d in dirs if not d.startswith(".")]
            for fn in fns:
                if fn.startswith("."):
                    continue
                full = os.path.join(root, fn)
                rel = os.path.relpath(full, path).replace(os.sep, "/")
                names.append(rel)
                sizes[rel] = os.path.getsize(full)
                with open(full, "rb") as fh:
                    files[rel] = fh.read()
        buf = io.BytesIO()
        with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
            for n in sorted(names):
                z.writestr(n, files[n])
        return check_zip_bytes(buf.getvalue())
    with open(path, "rb") as fh:
        return check_zip_bytes(fh.read())


def verdict(findings):
    if findings.errors:
        return "invalid"
    if findings.warnings:
        return "valid-with-warnings"
    return "valid"


# ---------------------------------------------------------------- 向量运行

def build_vector_package(spec, vector):
    manifest = json.loads(json.dumps(spec["baseManifest"]))
    files = dict(spec["baseFiles"])
    for k, v in (vector.get("manifestPatch") or {}).items():
        if v is None:
            manifest.pop(k, None)
        else:
            manifest[k] = v
    for k, v in (vector.get("filesPatch") or {}).items():
        if v is None:
            files.pop(k, None)
        else:
            files[k] = v
    if vector.get("rawManifest") is not None:
        files["manifest.json"] = vector["rawManifest"]
    else:
        files["manifest.json"] = json.dumps(manifest, ensure_ascii=False)
    # 哈希占位符：先算规范化内容哈希再回填（哈希算法排除自引用字段）
    blob = files["manifest.json"]
    if "__PACKAGE_SHA256__" in blob or "__WRONG_SHA256__" in blob:
        byte_files = {k: v.encode("utf-8") for k, v in files.items()}
        digest = pack.content_sha256(manifest, byte_files)
        blob = blob.replace("__PACKAGE_SHA256__", digest)
        blob = blob.replace("__WRONG_SHA256__", "0" * 64)
        files["manifest.json"] = blob
    buf = io.BytesIO()
    import warnings as _warnings
    with _warnings.catch_warnings():
        _warnings.simplefilter("ignore")  # 重名条目向量故意构造
        return _write_vector_zip(buf, files, vector)


def _write_vector_zip(buf, files, vector):
    with zipfile.ZipFile(buf, "w", zipfile.ZIP_DEFLATED) as z:
        if vector.get("rawEntries") is not None:
            for entry in vector["rawEntries"]:
                if isinstance(entry, dict) and entry.get("symlink"):
                    info = zipfile.ZipInfo(entry["name"])
                    info.external_attr = (stat.S_IFLNK | 0o777) << 16
                    z.writestr(info, entry.get("target", "/etc/passwd"))
                else:
                    z.writestr(entry[0], entry[1])
        else:
            for n in sorted(files):
                z.writestr(n, files[n])
    return buf.getvalue()


def run_vectors():
    path = os.path.join(ROOT, "docs", "stardock-format-test-vectors.json")
    with open(path, encoding="utf-8") as fh:
        spec = json.load(fh)
    results = []
    for vector in spec["vectors"]:
        findings, _ = check_zip_bytes(build_vector_package(spec, vector))
        got = verdict(findings)
        codes = [i["code"] for i in findings.items]
        ok = got == vector["expect"] and all(
            c in codes for c in vector.get("expectCodes", []))
        results.append({"id": vector["id"], "clause": vector.get("clause", ""),
                        "expect": vector["expect"], "got": got,
                        "expectCodes": vector.get("expectCodes", []),
                        "codes": codes, "ok": ok,
                        "findings": findings.items})
    return spec, results


# ---------------------------------------------------------------- API 表面

def check_api_surface():
    """API 向量声明 vs api/stardock-api.js 单一真源（静态比对）。"""
    f = Findings()
    vpath = os.path.join(ROOT, "docs", "stardock-api-test-vectors.json")
    with open(vpath, encoding="utf-8") as fh:
        spec = json.load(fh)
    with open(os.path.join(ROOT, "api", "stardock-api.js"),
              encoding="utf-8") as fh:
        src = fh.read()
    m = re.search(r"const API_VERSION = (\d+);", src)
    if not m or int(m.group(1)) != spec["apiVersion"]:
        f.error("SD-API-100", "apiVersion 与 stardock-api.js 不一致")
    block = re.search(r"CAPABILITY_PERMISSION = \{(.*?)\};", src, re.S)
    actual = {}
    if block:
        for cap, perm in re.findall(r"(\w+):\s*('[\w]+'|null)", block.group(1)):
            actual[cap] = None if perm == "null" else perm.strip("'")
    if actual != spec["capabilityPermission"]:
        f.error("SD-API-101",
                f"能力→权限映射与单一真源不一致: 向量={spec['capabilityPermission']} "
                f"源码={actual}")
    for method in spec["methods"]:
        name = method["name"].split(".")[0]
        if not re.search(rf"\b{re.escape(name)}\b", src):
            f.error("SD-API-102", f"方法 {method['name']} 在单一真源中不存在")
    for perm in {p for p in spec["capabilityPermission"].values() if p}:
        if perm not in PERMISSIONS:
            f.error("SD-API-103", f"能力映射引用未知权限: {perm}")
    return spec, f


# ---------------------------------------------------------------- CLI

def _print_findings(findings, as_json, extra=None):
    if as_json:
        out = {"verdict": verdict(findings), "findings": findings.items}
        if extra:
            out.update(extra)
        print(json.dumps(out, ensure_ascii=False, indent=2))
        return
    for i in findings.items:
        mark = "✗" if i["level"] == "error" else "⚠"
        print(f"{mark} [{i['code']}] {i['message']}")
    print(f"结论: {verdict(findings)}"
          f"（error={len(findings.errors)} warning={len(findings.warnings)}）")


def main(argv):
    if not argv or argv[0] in ("-h", "--help"):
        print(__doc__)
        return 0
    cmd, rest = argv[0], argv[1:]
    as_json = "--json" in rest
    rest = [a for a in rest if a != "--json"]
    if cmd == "check":
        if len(rest) != 1:
            print("✗ check 需要一个包路径或文件夹")
            return 2
        try:
            findings, manifest = check_path(rest[0])
        except OSError as e:
            print(f"✗ 读取失败: {pack.clean(e)}")
            return 2
        extra = {"name": (manifest or {}).get("name")} if manifest else None
        _print_findings(findings, as_json, extra)
        return 1 if findings.errors else 0
    if cmd == "vectors":
        report = None
        if "--report" in rest:
            i = rest.index("--report")
            if i + 1 >= len(rest):
                print("✗ --report 需要路径")
                return 2
            report = rest[i + 1]
        spec, results = run_vectors()
        passed = sum(1 for r in results if r["ok"])
        if as_json:
            print(json.dumps({"total": len(results), "passed": passed,
                              "results": results},
                             ensure_ascii=False, indent=2))
        else:
            for r in results:
                print(f"{'✓' if r['ok'] else '✗'} {r['id']} [{r['clause']}] "
                      f"期望={r['expect']} 实际={r['got']} "
                      f"码={','.join(r['codes']) or '-'}")
            print(f"向量: {passed}/{len(results)} 通过")
        if report:
            lines = ["# .stardock 格式一致性向量报告", "",
                     f"向量集版本 {spec.get('version')}，"
                     f"{passed}/{len(results)} 通过。", "",
                     "| 向量 | 条款 | 期望 | 实际 | 结果 |",
                     "|---|---|---|---|---|"]
            for r in results:
                lines.append(f"| {r['id']} | {r['clause']} | {r['expect']} "
                             f"| {r['got']} | {'✓' if r['ok'] else '✗'} |")
            with open(report, "w", encoding="utf-8") as fh:
                fh.write("\n".join(lines) + "\n")
            print(f"报告已写入 {report}")
        return 0 if passed == len(results) else 1
    if cmd == "api":
        spec, findings = check_api_surface()
        if not as_json and not findings.items:
            print(f"✓ API v{spec['apiVersion']} 表面一致："
                  f"{len(spec['capabilityPermission'])} 项能力、"
                  f"{len(spec['methods'])} 个方法与单一真源一致")
        _print_findings(findings, as_json) if findings.items or as_json else None
        return 1 if findings.errors else 0
    print(f"✗ 未知命令: {cmd}（用法见 --help）")
    return 2


if __name__ == "__main__":
    try:
        sys.exit(main(sys.argv[1:]))
    except BrokenPipeError:
        sys.exit(1)
