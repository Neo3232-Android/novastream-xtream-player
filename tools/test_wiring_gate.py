#!/usr/bin/env python3
"""Self-tests for tools/wiring_proof_gate.py.

Each test builds a minimal temp repo whose single claim is
fully wired, then breaks exactly one hardening rule and
asserts the gate FAILS for that reason. A valid fixture must
PASS. Run: python3 tools/test_wiring_gate.py
"""
import copy
import json
import pathlib
import subprocess
import sys
import tempfile
import unittest

GATE = pathlib.Path(__file__).with_name("wiring_proof_gate.py")
MAIN = "app/src/main/java/com/example"
TEST = "app/src/test/java/com/example"

FOO = """package com.example
object Foo {
    fun bar(): Int = 1
}
"""
CALLER = """package com.example
object Caller {
    fun go(): Int = Foo.bar()
}
"""
TEST_KT = """package com.example
class FooTest {
    fun barWorks() {
        check(Foo.bar() == 1)
    }
}
"""
CLAIM = {
    "id": "fixture-bar",
    "user_action": "Tap",
    "screen_path": "Home",
    "code_entry": "Foo.bar",
    "data_source": "fixture",
    "visible_result": "bar shown",
    "failure_result": "bar missing",
    "behaviour_test": "barWorks",
    "test_file": f"{TEST}/FooTest.kt",
    "test_must_reference": ["Foo.bar"],
    "files": [f"{MAIN}/Foo.kt", f"{MAIN}/Caller.kt"],
}


def build(root, claim=None, caller=CALLER, test_kt=TEST_KT,
          allowlist=None, exempt=None):
    (root / MAIN).mkdir(parents=True)
    (root / TEST).mkdir(parents=True)
    (root / "tools").mkdir()
    (root / MAIN / "Foo.kt").write_text(FOO)
    (root / MAIN / "Caller.kt").write_text(caller)
    (root / TEST / "FooTest.kt").write_text(test_kt)
    data = {"claims": [claim or copy.deepcopy(CLAIM)],
            "bypass_allowlist": allowlist or [],
            "coverage_exempt": exempt or []}
    (root / "tools/wiring-claims.json").write_text(json.dumps(data))
    return data


def run_gate(root, *extra):
    proc = subprocess.run(
        [sys.executable, str(GATE), str(root),
         "--today", "2027-01-02", *extra],
        capture_output=True, text=True)
    return proc.returncode, proc.stdout + proc.stderr


class WiringGateSelfTest(unittest.TestCase):
    def fixture(self, **kw):
        tmp = tempfile.TemporaryDirectory()
        self.addCleanup(tmp.cleanup)
        root = pathlib.Path(tmp.name)
        build(root, **kw)
        return root

    def test_valid_fixture_passes(self):
        code, out = run_gate(self.fixture())
        self.assertEqual(code, 0, out)
        self.assertIn("WIRING GATE PASS", out)

    def test_unlisted_changed_main_file_fails(self):
        root = self.fixture()
        git = ["git", "-C", str(root), "-c", "user.email=t@t",
               "-c", "user.name=t"]
        subprocess.run(git + ["init", "-q"], check=True)
        subprocess.run(git + ["add", "-A"], check=True)
        subprocess.run(git + ["commit", "-qm", "base"], check=True)
        # New main file covered by no claim and no exemption.
        (root / MAIN / "Extra.kt").write_text(
            "package com.example\nobject Extra { fun x() = 2 }\n")
        code, out = run_gate(root, "--base", "HEAD")
        self.assertEqual(code, 1, out)
        self.assertIn("coverage: changed main file not covered", out)
        self.assertIn("Extra.kt", out)

    def test_expired_coverage_exempt_fails(self):
        root = self.fixture(exempt=[{
            "file": f"{MAIN}/Extra.kt", "reason": "fixture",
            "expiry": "2026-01-01"}])
        code, out = run_gate(root)
        self.assertEqual(code, 1, out)
        self.assertIn("coverage_exempt", out)
        self.assertIn("expired", out)

    def test_mismatched_test_token_fails(self):
        claim = copy.deepcopy(CLAIM)
        claim["test_must_reference"] = ["Foo.baz"]
        code, out = run_gate(self.fixture(claim=claim))
        self.assertEqual(code, 1, out)
        self.assertIn("claim/test mismatch", out)

    def test_name_only_callsite_fails(self):
        caller = """package com.example
object Caller {
    fun go(): Int = Other.bar()
    // Foo.bar() in a comment must not count either.
    fun label(): String = "Foo.bar()"
}
"""
        code, out = run_gate(self.fixture(caller=caller))
        self.assertEqual(code, 1, out)
        self.assertIn("no verified call site for Foo.bar", out)

    def test_receiverless_code_entry_fails(self):
        claim = copy.deepcopy(CLAIM)
        claim["code_entry"] = "bar"
        code, out = run_gate(self.fixture(claim=claim))
        self.assertEqual(code, 1, out)
        self.assertIn("is not Receiver.symbol", out)

    def test_viewmodelscope_launch_bypass_fails(self):
        caller = """package com.example
object Caller {
    fun go(): Int = Foo.bar()
    fun bg(viewModelScope: Scope) {
        viewModelScope.launch { Foo.bar() }
    }
}
"""
        code, out = run_gate(self.fixture(caller=caller))
        self.assertEqual(code, 1, out)
        self.assertIn("unrouted background entry", out)
        self.assertIn("viewModelScope.launch", out)

    def test_whole_file_allowlist_rejected(self):
        root = self.fixture(allowlist=[{
            "file": f"{MAIN}/Caller.kt", "reason": "user-tapped: x",
            "expiry": "2027-04-01", "reviewed": True}])
        code, out = run_gate(root)
        self.assertEqual(code, 1, out)
        self.assertIn("whole-file entry rejected", out)

    def test_expired_allowlist_fails(self):
        root = self.fixture(allowlist=[{
            "file": f"{MAIN}/Caller.kt",
            "line_pattern": r"Foo\.bar\(\)",
            "reason": "user-tapped: fixture",
            "expiry": "2026-01-01", "reviewed": True}])
        code, out = run_gate(root)
        self.assertEqual(code, 1, out)
        self.assertIn("bypass_allowlist", out)
        self.assertIn("expired", out)

    def test_source_text_in_helper_fails(self):
        test_kt = """package com.example
import java.io.File
class FooTest {
    fun barWorks() {
        check(Foo.bar() == 1)
        checkSource()
    }
    private fun checkSource(): Boolean =
        File("app/src/main/java/com/example/Foo.kt")
            .readText().contains("bar")
}
"""
        code, out = run_gate(self.fixture(test_kt=test_kt))
        self.assertEqual(code, 1, out)
        self.assertIn("reads source text", out)


if __name__ == "__main__":
    unittest.main(verbosity=2)
