#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""Skill/MCP 一致性自检：代码 ↔ 标准文档自动对表（防漂移门禁）。

真相源是代码（tools/stardock-mcp 的 TOOLS/RESOURCES/PROMPTS 与
tools/stardock-cli 的能力地图/交接组装），文档必须与之同集：
- docs/skill-mcp-standard.md §3 工具表（名称/只读/必填/全部参数）
  与 MCP TOOLS 逐项一致；§2.1 交接字段表与 build_handoff 顶层
  字段同集；Resources/Prompts 名在文中出现；
- docs/mcp.md 工具表名称集与 TOOLS 一致，只读标注一致；
- CLI MCP_TOOL_NAMES == TOOLS 名称集；能力地图覆盖 CLI 全部
  子命令（argparse 注册表），地图里 MCP 工具集 == TOOLS 名称集，
  CLI-only 能力（mcp=null）与标准文档声明一致；
- 交接 nextActions 的 MCP 工具都真实存在，preview 动作带
  requiresConfirmation；交接不含 preview 深链/token；
- 现行文档（标准/mcp/ai-loop/两份 Skill）里「当前工具数量」
  表述与实际工具数一致（版本历史段的旧数字不在检查形态内）；
- 兼容测试集项数在标准文档 §5 的表述与 compat-lab 注册表一致
  （注册表↔规范矩阵由 tools/check-compat-lab.py 守）。

用法：python3 tools/check-skill-mcp.py [--json]
自测：python3 tools/test-skill-mcp.py
"""
import importlib.machinery
import importlib.util
import json
import os
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
TOOLS_DIR = ROOT / "tools"
STANDARD = ROOT / "docs" / "skill-mcp-standard.md"
MCP_DOC = ROOT / "docs" / "mcp.md"
# 现行口径文档：其中的「当前工具数量」必须等于实际工具数。
CURRENT_DOCS = [
    "docs/skill-mcp-standard.md",
    "docs/mcp.md",
    "docs/ai-loop.md",
    "skills/stardock-desktop/SKILL.md",
    "skills/stardock-mobile/SKILL.md",
]
# 只匹配「当前数量」形态，不匹配版本历史（如「MCP 17 工具：新增…」）。
COUNT_PATTERNS = [
    r"(\d+)\s*个\s*`?stardock_\*`?\s*工具",
    r"工具清单（(\d+)\s*个）",
    r"MCP server（(\d+)\s*工具）",
    r"exposing (\d+) tools",
    r"\((\d+) tools\)",
    r"JSON-RPC, (\d+) tools",
    r"当前共 (\d+) 个工具",
]


def load_module(name, path):
    loader = importlib.machinery.SourceFileLoader(name, str(path))
    spec = importlib.util.spec_from_loader(name, loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


def parse_marked_table(text, marker):
    """取 <!-- skill-mcp:<marker>:start/end --> 之间的表格行，
    返回每行单元格列表（去掉首尾空单元格与分隔行）。"""
    m = re.search(
        r"<!-- skill-mcp:" + re.escape(marker) + r":start -->(.*?)"
        r"<!-- skill-mcp:" + re.escape(marker) + r":end -->",
        text, re.S)
    if not m:
        return None
    rows = []
    for line in m.group(1).splitlines():
        line = line.strip()
        if not line.startswith("|"):
            continue
        cells = [c.strip() for c in line.strip("|").split("|")]
        if all(re.fullmatch(r":?-{3,}:?", c) for c in cells):
            continue
        rows.append(cells)
    return rows


def code_spans(cell):
    return re.findall(r"`([^`]+)`", cell)


def check_tool_table(rows, tools):
    """标准文档工具表 vs MCP TOOLS。rows 含表头行。"""
    errors = []
    if rows is None:
        return ["docs/skill-mcp-standard.md 缺 skill-mcp:tools 标记表"]
    body = rows[1:]  # 表头
    doc = {}
    for cells in body:
        if len(cells) != 4:
            errors.append(f"工具表行列数异常（应 4 列）: {cells}")
            continue
        names = code_spans(cells[0])
        if len(names) != 1:
            errors.append(f"工具表行工具名异常: {cells[0]}")
            continue
        name = names[0]
        if name in doc:
            errors.append(f"工具表重复行: {name}")
        doc[name] = {
            "readOnly": cells[1] == "✅",
            "required": code_spans(cells[2]),
            "params": code_spans(cells[3]),
        }
    code = {}
    for tool in tools:
        schema = tool["inputSchema"]
        code[tool["name"]] = {
            "readOnly": bool(tool.get("annotations", {})
                             .get("readOnlyHint")),
            "required": list(schema.get("required", [])),
            "params": list(schema.get("properties", {})),
        }
    for name in sorted(set(code) - set(doc)):
        errors.append(f"工具表缺行: {name}（代码有、文档无）")
    for name in sorted(set(doc) - set(code)):
        errors.append(f"工具表多行: {name}（文档有、代码无）")
    for name in sorted(set(code) & set(doc)):
        for field in ("readOnly", "required", "params"):
            if doc[name][field] != code[name][field]:
                errors.append(
                    f"{name} {field} 不一致：文档 {doc[name][field]}"
                    f" != 代码 {code[name][field]}")
    return errors


def check_handoff_fields(rows, handoff):
    errors = []
    if rows is None:
        return ["docs/skill-mcp-standard.md 缺 "
                "skill-mcp:handoff-fields 标记表"]
    doc_fields = []
    for cells in rows[1:]:
        spans = code_spans(cells[0])
        if len(spans) != 1:
            errors.append(f"交接字段表行异常: {cells}")
            continue
        doc_fields.append(spans[0])
    code_fields = list(handoff.keys())
    if doc_fields != code_fields:
        errors.append(
            f"交接字段表与 build_handoff 不一致：文档 {doc_fields}"
            f" != 代码 {code_fields}")
    return errors


def check_mcp_doc_table(text, tools):
    """docs/mcp.md 工具清单表：名称集 + 只读标注。"""
    errors = []
    doc = {}
    for m in re.finditer(
            r"^\| `(stardock_[a-z_]+)` \| [^|]*\| (✅|—) \|", text, re.M):
        doc[m.group(1)] = m.group(2) == "✅"
    code = {t["name"]: bool(t.get("annotations", {})
                            .get("readOnlyHint")) for t in tools}
    if set(doc) != set(code):
        errors.append(
            f"docs/mcp.md 工具表与代码不一致：文档多 "
            f"{sorted(set(doc) - set(code))}，文档缺 "
            f"{sorted(set(code) - set(doc))}")
    for name in sorted(set(doc) & set(code)):
        if doc[name] != code[name]:
            errors.append(
                f"docs/mcp.md {name} 只读标注不一致：文档 "
                f"{'✅' if doc[name] else '—'} != 代码 readOnlyHint="
                f"{code[name]}")
    return errors


def check_counts(texts, tool_count):
    """texts: {路径: 内容}，当前工具数量表述必须等于 tool_count。"""
    errors = []
    for path, text in texts.items():
        for pattern in COUNT_PATTERNS:
            for m in re.finditer(pattern, text):
                if int(m.group(1)) != tool_count:
                    line = text[:m.start()].count("\n") + 1
                    errors.append(
                        f"{path}:{line} 工具数量表述 {m.group(0)!r}"
                        f" != 实际 {tool_count} 个")
    return errors


def cli_subcommands(cli_path):
    text = pathlib.Path(cli_path).read_text(encoding="utf-8")
    return re.findall(r'add_parser\("([a-z-]+)"', text)


def main():
    errors = []
    # MCP 模块以 cwd 为默认允许根，检查时不调用工具，无副作用。
    mcp = load_module("stardock_mcp_check", TOOLS_DIR / "stardock-mcp")
    cli = mcp.cli
    tools = mcp.TOOLS
    tool_names = [t["name"] for t in tools]
    if len(tool_names) != len(set(tool_names)):
        errors.append("MCP TOOLS 工具名重复")

    standard = STANDARD.read_text(encoding="utf-8") \
        if STANDARD.exists() else ""
    if not standard:
        errors.append("docs/skill-mcp-standard.md 缺失")
    else:
        errors += check_tool_table(
            parse_marked_table(standard, "tools"), tools)
        sample = cli.build_handoff(
            "packed", True, source="/tmp/app",
            package={"path": "/tmp/app.stardock", "bytes": 1},
            preview={"previewId": "x", "expiresInSec": 600,
                     "deepLink": "stardock://import?token=SECRET"})
        errors += check_handoff_fields(
            parse_marked_table(standard, "handoff-fields"), sample)
        if "SECRET" in json.dumps(sample) or \
                "deepLink" in json.dumps(sample.get("preview") or {}):
            errors.append("交接 preview 泄漏深链/token（必须只留状态）")
        for uri in mcp.RESOURCES:
            if uri not in standard:
                errors.append(f"标准文档缺 Resource: {uri}")
        for prompt in mcp.PROMPTS:
            if prompt["name"] not in standard:
                errors.append(f"标准文档缺 Prompt: {prompt['name']}")
        for schema in (cli.HANDOFF_SCHEMA, "stardock.capabilities/1"):
            if schema not in standard:
                errors.append(f"标准文档缺协议标识: {schema}")

    if MCP_DOC.exists():
        errors += check_mcp_doc_table(
            MCP_DOC.read_text(encoding="utf-8"), tools)
    else:
        errors.append("docs/mcp.md 缺失")

    if list(cli.MCP_TOOL_NAMES) != tool_names and \
            set(cli.MCP_TOOL_NAMES) != set(tool_names):
        errors.append(
            f"CLI MCP_TOOL_NAMES 与 MCP TOOLS 不一致："
            f"{sorted(set(cli.MCP_TOOL_NAMES) ^ set(tool_names))}")

    caps = cli.capability_map()
    if caps.get("schema") != "stardock.capabilities/1":
        errors.append("capability_map schema 不是 stardock.capabilities/1")
    if caps.get("handoffSchema") != cli.HANDOFF_SCHEMA:
        errors.append("capability_map handoffSchema 与 HANDOFF_SCHEMA 不一致")
    if set(caps["mcp"]["tools"]) != set(tool_names):
        errors.append("capability_map mcp.tools 与 MCP TOOLS 不一致")
    cap_ids = [c["id"] for c in caps["capabilities"]]
    subs = cli_subcommands(TOOLS_DIR / "stardock-cli")
    cap_cli_ids = {c["id"] for c in caps["capabilities"] if c.get("cli")}
    if cap_cli_ids != set(subs):
        errors.append(
            f"能力地图未覆盖全部 CLI 子命令：地图多 "
            f"{sorted(cap_cli_ids - set(subs))}，地图缺 "
            f"{sorted(set(subs) - cap_cli_ids)}")
    for cap in caps["capabilities"]:
        if not cap.get("cli") and not cap.get("mcp"):
            errors.append(f"能力地图条目两端皆空: {cap['id']}")
    if len(cap_ids) != len(set(cap_ids)):
        errors.append("能力地图 id 重复")
    cap_mcp_tools = {c["mcp"]["tool"] for c in caps["capabilities"]
                     if c.get("mcp")}
    if cap_mcp_tools != set(tool_names):
        errors.append(
            f"能力地图 MCP 工具集与 TOOLS 不一致："
            f"{sorted(cap_mcp_tools ^ set(tool_names))}")
    cli_only = sorted(c["id"] for c in caps["capabilities"]
                      if not c.get("mcp"))
    mcp_only = sorted(c["id"] for c in caps["capabilities"]
                      if not c.get("cli"))
    for cid in cli_only + mcp_only:
        if f"`{cid}`" not in standard:
            errors.append(f"标准文档未声明单端能力: {cid}")

    # nextActions：工具真实存在；preview 动作必须 requiresConfirmation。
    for state in ("scaffolded", "failed-check", "packed", "inspected"):
        handoff = cli.build_handoff(state, state != "failed-check",
                                    source="/tmp/app",
                                    package="/tmp/app.stardock")
        for action in handoff["nextActions"]:
            tool = (action.get("mcp") or {}).get("tool")
            if tool and tool not in tool_names:
                errors.append(
                    f"nextActions[{state}] 引用不存在的 MCP 工具: {tool}")
            if action["id"] == "preview" and \
                    not action.get("requiresConfirmation"):
                errors.append(
                    f"nextActions[{state}] preview 未标 "
                    "requiresConfirmation")

    texts = {}
    for rel in CURRENT_DOCS:
        path = ROOT / rel
        if not path.exists():
            errors.append(f"现行文档缺失: {rel}")
        else:
            texts[rel] = path.read_text(encoding="utf-8")
    errors += check_counts(texts, len(tool_names))

    # 兼容测试集项数：标准文档 §5 表述 vs compat-lab 注册表。
    lab = ROOT / "examples" / "compat-lab" / "index.html"
    if lab.exists() and standard:
        registry = re.findall(
            r"\['([A-Z]+-\d+)','([A-L])','([^']+)','(core|opt|manual)'",
            lab.read_text(encoding="utf-8"))
        counts = {
            "total": len(registry),
            "core": sum(1 for r in registry if r[3] == "core"),
            "opt": sum(1 for r in registry if r[3] == "opt"),
            "manual": sum(1 for r in registry if r[3] == "manual"),
            "cats": len({r[1] for r in registry}),
        }
        want = (f"{counts['total']} 项 / {counts['cats']} 类目"
                f"\n（核心 {counts['core']} / 可选 {counts['opt']} / "
                f"手工 {counts['manual']}）")
        want_en = (f"{counts['total']} cases in {counts['cats']} "
                   f"categories\n({counts['core']} core / "
                   f"{counts['opt']} optional / "
                   f"{counts['manual']} manual)")
        if want not in standard:
            errors.append(
                f"标准文档 §5 兼容项数与注册表不一致（应含 {want!r}）")
        if want_en not in standard:
            errors.append(
                f"标准文档英文摘要兼容项数与注册表不一致"
                f"（应含 {want_en!r}）")

    summary = {"tools": len(tool_names),
               "resources": len(mcp.RESOURCES),
               "prompts": len(mcp.PROMPTS),
               "cliSubcommands": len(subs),
               "cliOnly": cli_only,
               "mcpOnly": mcp_only,
               "errors": errors}
    if "--json" in sys.argv:
        print(json.dumps(summary, ensure_ascii=False, indent=2))
    if errors:
        print("❌ Skill/MCP 一致性检查失败：")
        for e in errors:
            print(" -", e)
        return 1
    if "--json" not in sys.argv:
        print(f"✅ Skill/MCP 一致：MCP {len(tool_names)} 工具 / "
              f"Resources {len(mcp.RESOURCES)} / "
              f"Prompts {len(mcp.PROMPTS)}，CLI {len(subs)} 子命令"
              f"全进能力地图（CLI-only: {', '.join(cli_only)}；"
              f"MCP-only: {', '.join(mcp_only)}），"
              "标准文档工具表/交接字段表与代码同集。")
    return 0


if __name__ == "__main__":
    sys.exit(main())
