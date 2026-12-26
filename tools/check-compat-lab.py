#!/usr/bin/env python3
"""兼容测试集一致性检查：examples/compat-lab 注册表 ↔ docs/compat-testset.md。

防漂移门禁（无聊地可靠）：
- 自测页 REGISTRY 的每个 id 必须在规范矩阵出现，反之亦然；
- 12 类目齐全，任务类目（ESM/Worker/WASM/WebGL/WebGPU/存储隔离/fetch/
  上传下载/媒体/相机麦克风定位/构建产物/大包/低内存/断网/后台/崩溃恢复）
  各有对应 id；
- 自动项有 runner、手工项有规程条目；
- 夹具文件齐全、tiny.wasm 魔数正确、manifest 权限在枚举内；
- 项数表述同集：规范/README/manifest 里的总项数与核心/可选/手工
  分项数必须等于注册表实际计数（防扩项后文档项数漂移）；
- 自测页无外部资源引用（断网可跑；手工断网探测的 example.com 除外）。

用法：python3 tools/check-compat-lab.py [--json]
"""
import json
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
LAB = ROOT / "examples" / "compat-lab"
DOC = ROOT / "docs" / "compat-testset.md"

# 任务类目 -> 必须存在的代表 id（覆盖下限，新增项不删旧 id）
REQUIRED = {
    "ESM": ["ESM-01", "ESM-02"],
    "Worker": ["WRK-01", "WRK-02"],
    "WASM": ["WASM-01", "WASM-02"],
    "WebGL": ["GFX-02", "GFX-03"],
    "WebGPU": ["GFX-04"],
    "IndexedDB": ["STO-04"],
    "OPFS": ["STO-05"],
    "localStorage": ["STO-01", "STO-02"],
    "Cookie隔离": ["STO-06", "STO-09"],
    "fetch": ["NET-01", "NET-02"],
    "上传下载": ["NET-06", "NET-07"],
    "媒体": ["MED-01", "MED-02", "MED-03"],
    "相机麦克风定位": ["DEV-01", "DEV-02", "DEV-03"],
    "Vite/React/Vue/Three构建产物": ["BLD-01", "BLD-03", "BLD-04", "BLD-05", "BLD-06"],
    "大包": ["PERF-05"],
    "低内存": ["PERF-03", "PERF-04"],
    "断网": ["NET-09", "LIFE-03"],
    "后台": ["LIFE-01", "LIFE-02"],
    "崩溃恢复": ["LIFE-04", "LIFE-05", "HOST-08"],
    "顶层await": ["ESM-05"],
    "WebGPU-device": ["GFX-07"],
    "IndexedDB升级": ["STO-10"],
    "流式fetch": ["NET-10"],
    "并发规模": ["PERF-06"],
    "现代构建产物": ["BLD-11", "BLD-12", "BLD-14", "BLD-15", "BLD-17"],
    "存储进阶": ["STO-13", "STO-14", "STO-15", "STO-17"],
    "媒体进阶": ["MED-08", "MED-09", "MED-11"],
    "离线": ["NET-12", "NET-13", "NET-09"],
    "现代运行时": ["RUN-04", "RUN-05", "BLD-13"],
}
PERMISSION_ENUM = {"network", "lan", "storage", "camera", "microphone",
                   "location", "clipboard", "downloads", "notifications"}
AUX_FILES = ["index.html", "data.json", "module.js", "chunk-lazy.js",
             "module-tla.js", "module-url.js", "worker.js",
             "worker-module.js", "worker-fetch.js", "tiny.wasm",
             "manifest.json", "assets/app-a1b2c3d4.js",
             "assets/app-a1b2c3d4.js.map", "assets/app-a1b2c3d4.css",
             "assets/css-import.css", "assets/css-base.css",
             "assets/pixel.png", "assets/icon.svg", "中文 资源.json"]


def main() -> int:
    errors = []
    html = (LAB / "index.html").read_text(encoding="utf-8") if (LAB / "index.html").exists() else ""
    if not html:
        print("❌ examples/compat-lab/index.html 缺失")
        return 1
    registry = re.findall(
        r"\['([A-Z]+-\d+)','([A-L])','([^']+)','(core|opt|manual)'", html)
    ids = [r[0] for r in registry]
    if len(ids) != len(set(ids)):
        errors.append("REGISTRY id 重复")
    cats = {r[1] for r in registry}
    if cats != set("ABCDEFGHIJKL"):
        errors.append(f"类目不齐：{sorted(cats)}（应 A–L 共 12 类）")
    for topic, need in REQUIRED.items():
        for nid in need:
            if nid not in ids:
                errors.append(f"类目「{topic}」缺代表项 {nid}")

    runners = set(re.findall(r"'([A-Z]+-\d+)':function", html))
    auto = {r[0] for r in registry if r[3] != "manual"}
    manual = {r[0] for r in registry if r[3] == "manual"}
    # MANUAL 条目同样是 'ID':{hint 形式，与 runner 区分
    manual_entries = set(re.findall(r"'([A-Z]+-\d+)':\{hint", html))
    if auto - runners:
        errors.append(f"自动项缺 runner：{sorted(auto - runners)}")
    if runners - auto:
        errors.append(f"runner 不在注册表：{sorted(runners - auto)}")
    if manual - manual_entries:
        errors.append(f"手工项缺规程条目：{sorted(manual - manual_entries)}")

    for rel in AUX_FILES:
        if not (LAB / rel).exists():
            errors.append(f"夹具缺失：examples/compat-lab/{rel}")
    png = LAB / "assets/pixel.png"
    if png.exists() and png.read_bytes()[:8] != b"\x89PNG\r\n\x1a\n":
        errors.append("assets/pixel.png 魔数不正确")
    wasm = LAB / "tiny.wasm"
    if wasm.exists() and wasm.read_bytes()[:4] != b"\x00asm":
        errors.append("tiny.wasm 魔数不正确")
    try:
        json.loads((LAB / "data.json").read_text(encoding="utf-8"))
        manifest = json.loads((LAB / "manifest.json").read_text(encoding="utf-8"))
        bad = set(manifest.get("permissions", [])) - PERMISSION_ENUM
        if bad:
            errors.append(f"manifest 权限不在枚举内：{sorted(bad)}")
        if not (LAB / manifest.get("entry", "index.html")).exists():
            errors.append("manifest entry 指向不存在的文件")
    except Exception as e:  # noqa: BLE001 - 门禁需报全
        errors.append(f"JSON 解析失败：{e}")

    # 断网可跑：不得引用外部 src/href 资源
    for m in re.finditer(r'(?:src|href)\s*=\s*"(https?:)?//[^"]+"', html):
        errors.append(f"自测页引用外部资源：{m.group(0)}")

    doc = DOC.read_text(encoding="utf-8") if DOC.exists() else ""
    if not doc:
        errors.append("docs/compat-testset.md 缺失")
    else:
        doc_ids = set(re.findall(r"^\| `([A-Z]+-\d+)` \|", doc, re.M))
        if doc_ids != set(ids):
            errors.append(
                f"规范矩阵与注册表不一致：规范多 {sorted(doc_ids - set(ids))}，"
                f"规范缺 {sorted(set(ids) - doc_ids)}")

    counts = {
        "total": len(ids),
        "core": sum(1 for r in registry if r[3] == "core"),
        "opt": sum(1 for r in registry if r[3] == "opt"),
        "manual": sum(1 for r in registry if r[3] == "manual"),
        "categories": len(cats),
        "topics": len(REQUIRED),
    }
    # 项数表述同集：扩项后三处文档数字必须同步，旧数字残留即失败。
    readme = (LAB / "README.md").read_text(encoding="utf-8") \
        if (LAB / "README.md").exists() else ""
    manifest_desc = ""
    try:
        manifest_desc = json.loads(
            (LAB / "manifest.json").read_text(encoding="utf-8")
        ).get("description", "")
    except Exception:  # noqa: BLE001 - 上面已报 JSON 错误
        pass
    auto = counts["core"] + counts["opt"]
    count_needles = [
        ("docs/compat-testset.md", doc,
         f"{counts['total']} 项："),
        ("docs/compat-testset.md", doc,
         f"核心 {counts['core']} / 可选 {counts['opt']} / "
         f"手工 {counts['manual']}"),
        ("docs/compat-testset.md", doc,
         f"{counts['total']} cases in {counts['categories']} categories "
         f"({counts['core']} core / {counts['opt']} optional / "
         f"{counts['manual']} manual)"),
        ("examples/compat-lab/README.md", readme,
         f"{counts['total']} 项 / {counts['categories']} 类目"),
        ("examples/compat-lab/README.md", readme,
         f"核心 {counts['core']} · 可选 {counts['opt']} · "
         f"手工 {counts['manual']}"),
        ("examples/compat-lab/manifest.json description", manifest_desc,
         f"{counts['total']} 项（{auto} 自动真运行 + "
         f"{counts['manual']} 手工规程）"),
        ("examples/compat-lab/index.html", html,
         f"{counts['total']} cases / {counts['categories']} categories"),
    ]
    for where, text, needle in count_needles:
        if needle not in text:
            errors.append(f"{where} 项数表述漂移：缺 {needle!r}"
                          "（与注册表计数不一致）")

    if "--json" in sys.argv:
        print(json.dumps({"counts": counts, "errors": errors},
                         ensure_ascii=False, indent=2))
    if errors:
        print("❌ 兼容测试集一致性检查失败：")
        for e in errors:
            print(" -", e)
        return 1
    if "--json" not in sys.argv:
        print(f"✅ 兼容测试集一致：{counts['total']} 项"
              f"（核心 {counts['core']} / 可选 {counts['opt']} / "
              f"手工 {counts['manual']}），{counts['categories']} 类目，"
              f"{counts['topics']} 任务类目全覆盖，规范矩阵与注册表同集。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
