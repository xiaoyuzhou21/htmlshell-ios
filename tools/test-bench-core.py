#!/usr/bin/env python3
# Copyright © 2026 xiaoyuzhou21 / 星坞 StarDock
# PolyForm Noncommercial License 1.0.0 — personal use free,
# commercial use requires the author's written permission.
"""bench-core 自测（零依赖，unittest）。

运行: python3 tools/test-bench-core.py [-v]
覆盖: 语料确定性 / quick 档端到端 JSON 结构 / 内容哈希跨运行一致 /
--compare 涨跌与回归退出码 / 语料指纹不一致拒绝对比。
"""
import importlib.machinery
import importlib.util
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.realpath(__file__))


def load_bench():
    loader = importlib.machinery.SourceFileLoader(
        "bench_core", os.path.join(HERE, "bench-core"))
    spec = importlib.util.spec_from_loader("bench_core", loader)
    mod = importlib.util.module_from_spec(spec)
    loader.exec_module(mod)
    return mod


bench = load_bench()


class CorpusTest(unittest.TestCase):
    def test_corpus_deterministic(self):
        with tempfile.TemporaryDirectory() as a, \
                tempfile.TemporaryDirectory() as b:
            meta_a = bench.build_corpus(a, "quick")
            meta_b = bench.build_corpus(b, "quick")
        self.assertEqual(meta_a, meta_b)
        for kind in ("text", "media", "small"):
            self.assertEqual(len(meta_a[kind]["sha256"]), 64)


class CompareTest(unittest.TestCase):
    def _report(self, median):
        return {"corpus": {"text": {"sha256": "x" * 64}},
                "results": [{"name": "pack-stardock/text",
                             "medianMs": median}]}

    def test_improvement_and_regression(self):
        rows, regressed = bench.compare(
            self._report(100.0), self._report(50.0), 0.10)
        self.assertFalse(regressed)
        self.assertEqual(rows[0][4], "改善")
        rows, regressed = bench.compare(
            self._report(100.0), self._report(120.0), 0.10)
        self.assertTrue(regressed)
        self.assertEqual(rows[0][4], "回归")
        # 阈值内波动不算回归
        _, regressed = bench.compare(
            self._report(100.0), self._report(105.0), 0.10)
        self.assertFalse(regressed)

    def test_corpus_mismatch_refused(self):
        other = self._report(100.0)
        other["corpus"]["text"]["sha256"] = "y" * 64
        with self.assertRaises(ValueError):
            bench.compare(self._report(100.0), other, 0.10)

    def test_missing_result_is_regression(self):
        new = self._report(100.0)
        new["results"] = []
        _, regressed = bench.compare(self._report(100.0), new, 0.10)
        self.assertTrue(regressed)


class EndToEndTest(unittest.TestCase):
    def test_quick_run_json(self):
        with tempfile.TemporaryDirectory() as work:
            out = os.path.join(work, "bench.json")
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "bench-core"),
                 "--quick", "--runs", "1", "--workdir", work, "-o", out],
                capture_output=True, text=True)
            self.assertEqual(proc.returncode, 0, proc.stderr)
            with open(out, encoding="utf-8") as f:
                report = json.load(f)
            self.assertEqual(report["schema"], bench.SCHEMA)
            names = [r["name"] for r in report["results"]]
            self.assertEqual(len(names), 12)  # 3 语料 × 4 项
            for r in report["results"]:
                self.assertGreater(r["medianMs"], 0)
                self.assertGreater(r["peakRssMB"], 0)
            for r in report["results"]:
                if r["name"].startswith("pack-stardock/"):
                    self.assertEqual(len(r["contentSha256"]), 64)
                    self.assertGreater(r["outputBytes"], 0)
            # 自比自: 无回归，退出 0
            proc = subprocess.run(
                [sys.executable, os.path.join(HERE, "bench-core"),
                 "--compare", out, out],
                capture_output=True, text=True)
            self.assertEqual(proc.returncode, 0, proc.stdout + proc.stderr)


if __name__ == "__main__":
    unittest.main()
