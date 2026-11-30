#!/usr/bin/env python3
"""Checks the criterion 4 rule and the exit code of summarize.py (design item 26)."""
import json
import os
import subprocess
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import summarize  # noqa: E402


class SizeRule(unittest.TestCase):
    def test_pass_under_limit(self):
        self.assertEqual(summarize.size_result(20_000_000, None), "PASS")

    def test_known_mitigation_when_icu_brings_it_under(self):
        self.assertEqual(summarize.size_result(30_000_000, 8_000_000), "FAIL, known mitigation (drop ICU)")

    def test_fail_when_icu_is_not_enough(self):
        self.assertEqual(summarize.size_result(30_000_000, 2_000_000), "FAIL")


class ExitCode(unittest.TestCase):
    def run_script(self, metrics):
        with tempfile.TemporaryDirectory() as d:
            m = os.path.join(d, "metrics.json")
            json.dump(metrics, open(m, "w"))
            libs = os.path.join(d, "libs.txt")
            open(libs, "w").write("libRoadPrintBridge.so\t30000000\t20000000\n")
            return subprocess.run([sys.executable, os.path.join(HERE, "summarize.py"), m,
                                   os.path.join(d, "none.csv"), libs, os.path.join(d, "none.txt"), d],
                                  cwd=d, capture_output=True, env={**os.environ, "GITHUB_STEP_SUMMARY": ""}).returncode

    def test_ok_false_exits_1(self):
        self.assertEqual(self.run_script({"ok": False, "error": "boom"}), 1)

    def test_ok_true_exits_0(self):
        self.assertEqual(self.run_script({"ok": True, "tripMatchesGolden": True}), 0)


if __name__ == "__main__":
    unittest.main()
