#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""check-skill-mcp 自测：门禁必须真能抓漂移，不是摆设。

运行: python3 tools/test-skill-mcp.py [-v]
覆盖: 工具表缺行/多行/只读翻转/参数漂移、交接字段漂移、
mcp.md 表漂移、现行文档工具数量漂移（且不误报版本历史数字）、
真实仓库全量检查通过。
"""
import importlib.machinery
import importlib.util
import os
import subprocess
import sys
import unittest

HERE = os.path.dirname(os.path.realpath(__file__))
ROOT = os.path.dirname(HERE)


def load_checker():
    loader = importlib.machinery.SourceFileLoader(
        "check_skill_mcp", os.path.join(HERE, "check-skill-mcp.py"))
    spec = importlib.util.spec_from_loader("check_skill_mcp", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


chk = load_checker()

TOOLS = [
    {"name": "stardock_check",
     "inputSchema": {"required": ["path"],
                     "properties": {"path": {"type": "string"}}},
     "annotations": {"readOnlyHint": True}},
    {"name": "stardock_pack",
     "inputSchema": {"required": ["path"],
                     "properties": {"path": {}, "out": {},
                                    "force": {}}},
     "annotations": {"readOnlyHint": False}},
]
HEADER = ["工具", "只读", "必填", "全部参数"]
GOOD_ROWS = [HEADER,
             ["`stardock_check`", "✅", "`path`", "`path`"],
             ["`stardock_pack`", "—", "`path`",
              "`path`, `out`, `force`"]]


class ToolTableTest(unittest.TestCase):
    def test_good_table_passes(self):
        self.assertEqual(chk.check_tool_table(GOOD_ROWS, TOOLS), [])

    def test_missing_row_caught(self):
        errors = chk.check_tool_table(GOOD_ROWS[:2], TOOLS)
        self.assertTrue(any("缺行" in e and "stardock_pack" in e
                            for e in errors), errors)

    def test_extra_row_caught(self):
        rows = GOOD_ROWS + [["`stardock_nope`", "✅", "—", "—"]]
        errors = chk.check_tool_table(rows, TOOLS)
        self.assertTrue(any("多行" in e for e in errors), errors)

    def test_readonly_flip_caught(self):
        rows = [HEADER,
                ["`stardock_check`", "—", "`path`", "`path`"],
                GOOD_ROWS[2]]
        errors = chk.check_tool_table(rows, TOOLS)
        self.assertTrue(any("readOnly" in e for e in errors), errors)

    def test_param_drift_caught(self):
        rows = [HEADER, GOOD_ROWS[1],
                ["`stardock_pack`", "—", "`path`", "`path`, `out`"]]
        errors = chk.check_tool_table(rows, TOOLS)
        self.assertTrue(any("params" in e for e in errors), errors)

    def test_missing_marker_caught(self):
        self.assertTrue(chk.check_tool_table(None, TOOLS))


class HandoffFieldsTest(unittest.TestCase):
    def test_good_fields_pass(self):
        rows = [["字段", "含义"], ["`schema`", "x"], ["`state`", "y"]]
        self.assertEqual(
            chk.check_handoff_fields(rows, {"schema": 1, "state": 2}),
            [])

    def test_field_drift_caught(self):
        rows = [["字段", "含义"], ["`schema`", "x"]]
        errors = chk.check_handoff_fields(
            rows, {"schema": 1, "state": 2})
        self.assertTrue(errors)


class McpDocTableTest(unittest.TestCase):
    GOOD = ("| `stardock_check` | 检查 | ✅ | `path` |\n"
            "| `stardock_pack` | 打包 | — | `path` |\n")

    def test_good_passes(self):
        self.assertEqual(chk.check_mcp_doc_table(self.GOOD, TOOLS), [])

    def test_readonly_drift_caught(self):
        bad = self.GOOD.replace("| ✅ |", "| — |")
        self.assertTrue(chk.check_mcp_doc_table(bad, TOOLS))

    def test_missing_tool_caught(self):
        bad = self.GOOD.splitlines()[0] + "\n"
        self.assertTrue(chk.check_mcp_doc_table(bad, TOOLS))


class CountsTest(unittest.TestCase):
    def test_current_count_drift_caught(self):
        errors = chk.check_counts(
            {"a.md": "重启后应能看到 17 个 `stardock_*` 工具"}, 20)
        self.assertTrue(errors)

    def test_correct_count_passes(self):
        self.assertEqual(chk.check_counts(
            {"a.md": "应出现 20 个 `stardock_*` 工具，"
                     "exposing 20 tools"}, 20), [])

    def test_version_history_not_flagged(self):
        # 版本历史段的旧数字形态不在检查范围内，不得误报。
        self.assertEqual(chk.check_counts(
            {"a.md": "- **MCP 17 工具**：新增 inspect/diff"}, 20),
            [])


class RepoGateTest(unittest.TestCase):
    def test_real_repo_passes(self):
        proc = subprocess.run(
            [sys.executable, os.path.join(HERE, "check-skill-mcp.py")],
            capture_output=True, text=True, cwd=ROOT)
        self.assertEqual(proc.returncode, 0,
                         proc.stdout + proc.stderr)


if __name__ == "__main__":
    unittest.main()
