#!/usr/bin/env python3
"""Exercise the Android QA runner and report scripts offline from the checkout root."""

import json
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


REPO = Path.cwd()
SCRIPTS = REPO / "scripts/qa/android-ui"
RECOVERS = "simulation.UpgradeTests#recovers"
PERSISTS = "simulation.UpgradeTests#persists"
NORMAL = "simulation.NormalTests#passes"
ADB = r'''
import json
import os
from pathlib import Path
import sys

root = Path(os.environ["REHEARSAL_FIXTURE"])
config = json.loads((root / "config.json").read_text())
_, serial, *args = sys.argv[1:]
with (root / "adb.log").open("a") as log:
    log.write(json.dumps([serial, args]) + "\n")

def option(name, default=None):
    return args[args.index(name) + 1] if name in args else default

if args == ["wait-for-device"]:
    sys.exit(0)
if args[:2] == ["shell", "getprop"]:
    if args[2] == "ro.build.version.sdk":
        sdk = config["sdks"].get(serial, 35)
        if sdk is None:
            sys.exit(1)
        print(sdk)
    elif args[2] == "ro.product.model":
        print("Simulated Android")
    elif args[2] == "ro.build.version.release":
        print("15")
    else:
        sys.exit("Unexpected property: " + repr(args))
    sys.exit(0)
if args == ["shell", "pm", "list", "instrumentation"]:
    print("instrumentation:simulation.test/simulation.TaggedTestRunner (target=simulation.test)")
    sys.exit(0)
if len(args) == 2 and args[0] == "shell" and args[1].startswith("rm -rf '/sdcard/"):
    sys.exit(0)
if args[:3] == ["shell", "am", "instrument"]:
    if option("ciListDeviceRequirements") == "true":
        discovery = config["discovery"].get(serial, "selected")
        if discovery == "error":
            print("INSTRUMENTATION_FAILED: simulated discovery error")
            print("OK (0 tests)")
        elif discovery == "empty":
            print("OK (0 tests)")
        elif discovery == "selected":
            print("INSTRUMENTATION_STATUS: test=example")
            for test, sdk in config["requirements"].items():
                print(f"INSTRUMENTATION_STATUS: stream=CI_TEST_MIN_SDK:{test}\t{sdk}")
            print("OK (1 test)")
        else:
            sys.exit("Unknown simulation mode: " + repr(discovery))
        print("INSTRUMENTATION_CODE: -1")
        sys.exit(0)
    attempt = option("rerunAttempt", "0")
    phase = os.environ["REHEARSAL_PHASE"]
    case = config["attempts"].get(f"{phase}:{attempt}:{serial}")
    if case is None:
        sys.exit(f"Unexpected execution on {serial} for {phase} attempt {attempt}")
    (root / f"pull-{serial}.json").write_text(json.dumps(case))
    if case.get("zero"):
        print("INSTRUMENTATION_STATUS: numtests=0")
        print("OK (0 tests)")
    elif case.get("failure"):
        print("FAILURES!!!")
        sys.exit(1)
    else:
        print("OK (1 test)")
    sys.exit(0)
if args[:2] == ["pull", "/sdcard/googletest/test_outputfiles/allure-results"]:
    case = json.loads((root / f"pull-{serial}.json").read_text())
    target = Path(args[2]) / "allure-results"
    target.mkdir(parents=True, exist_ok=True)
    for index, result in enumerate(case.get("results", [])):
        (target / f"{index}-result.json").write_text(json.dumps(result))
    sys.exit(int(case.get("pull_error", False)))
sys.exit("Unexpected fake adb invocation: " + repr(args))
'''


def result(test, status=None):
    class_name, method = test.split("#")
    data = {
        "fullName": f"{class_name}.{method}",
        "name": method,
        "labels": [
            {"name": "testClass", "value": class_name},
            {"name": "testMethod", "value": method},
        ],
    }
    if status is not None:
        data["status"] = status
    return data


def properties(path):
    return dict(line.split("=", 1) for line in path.read_text().splitlines())


class UpgradeResultsRehearsal(unittest.TestCase):
    def setUp(self):
        temporary = tempfile.TemporaryDirectory()
        self.addCleanup(temporary.cleanup)
        self.root = Path(temporary.name)
        self.config = {"attempts": {}, "discovery": {}, "requirements": {}, "sdks": {}}
        self.adb_log = self.root / "adb.log"
        adb = self.root / "adb"
        adb.write_text(f"#!{sys.executable}\n" + ADB)
        adb.chmod(0o755)
        self.merged = self.root / "merged"
        self.env = {
            "PATH": f"{self.root}{os.pathsep}{os.environ['PATH']}",
            "PYTHONDONTWRITEBYTECODE": "1",
            "REHEARSAL_FIXTURE": str(self.root),
            "RUNNER_TEMP": str(self.root),
            "DEVICE_LIST": "phone",
            "APP_ID": "simulation.app",
            "TEST_APP_ID": "simulation.test",
            "TEST_APK_PATH": "simulation-tests.apk",
            "TEST_SERVICES_APK_PATH": "simulation-services.apk",
            "RESOLVED_CATEGORY": "criticalFlow",
            "IS_UPGRADE": "true",
            "NEW_APK_DEVICE_PATH": "/data/local/tmp/Wire.new.apk",
            "ALLURE_PULL_MAX_ATTEMPTS": "1",
            "ALLURE_PULL_BASE_DELAY_SEC": "0",
            "GITHUB_ENV": str(self.root / "github.env"),
            "GITHUB_OUTPUT": str(self.root / "github.output"),
            "GITHUB_STEP_SUMMARY": str(self.root / "summary.md"),
            "OUT_DIR": str(self.root / "allure-results"),
            "MERGED_DIR": str(self.merged),
        }

    def invoke(self, executable, script, *args, **changes):
        return subprocess.run(
            [executable, str(SCRIPTS / script), *args],
            cwd=REPO,
            env={**self.env, **changes},
            text=True,
            capture_output=True,
            timeout=30,
        )

    def run_phase(self, phase="upgrade", **changes):
        (self.root / "config.json").write_text(json.dumps(self.config))
        execution_env = {
            "REHEARSAL_PHASE": phase,
            "ALLURE_RESULTS_ROOT": str(self.root / "allure-results" / phase),
            "RETRY_STATE_DIR": str(self.root / f"state-{phase}"),
            "REQUIRED_CATEGORY": "upgrade" if phase == "upgrade" else "",
            "EXCLUDE_CATEGORY": "upgrade" if phase == "normal" else "",
        }
        execution_env.update(changes)
        return self.invoke("bash", "run_ui_tests.sh", **execution_env)

    def commands(self, prefix):
        return [
            (serial, args)
            for serial, args in map(json.loads, self.adb_log.read_text().splitlines())
            if args[:len(prefix)] == prefix
        ]

    def assert_exit(self, status, process):
        self.assertEqual(status, process.returncode, process.stdout + process.stderr)

    def merge_and_summarize(self, selected="", summary_exit=0):
        self.assert_exit(0, self.invoke(sys.executable, "merge_allure_results.py",
                                        DEFLAKE_FAILED_TESTS_FILE=selected))
        summary = self.invoke(sys.executable, "summarize_allure_results.py",
                              DEFLAKE_FAILED_TESTS_FILE=selected)
        self.assert_exit(summary_exit, summary)
        return properties(Path(self.env["GITHUB_OUTPUT"]))

    def test_confirmed_empty_optional_upgrade_phase_skips_execution(self):
        self.config["discovery"]["phone"] = "empty"
        process = self.run_phase()
        self.assert_exit(0, process)
        self.assertIn("Skipping the upgrade phase", process.stdout)
        calls = self.commands(["shell", "am", "instrument"])
        self.assertEqual(1, len(calls))
        self.assertIn("ciListDeviceRequirements", calls[0][1])
        self.assertIn("requiredCategory", calls[0][1])
        self.assertEqual([], self.commands(["pull"]))
        self.assertEqual([], list((self.root / "allure-results/upgrade").glob("attempt-*")))

    def test_discovery_error_cannot_be_mistaken_for_empty_optional_upgrade(self):
        self.config["discovery"]["phone"] = "error"
        process = self.run_phase()
        self.assert_exit(1, process)
        self.assertIn("Test device requirement discovery failed", process.stdout)
        self.assertIn("Cannot discover test device requirements", process.stdout)
        self.assertNotIn("Skipping the upgrade phase", process.stdout)
        self.assertEqual(1, len(self.commands(["shell", "am", "instrument"])))
        self.assertEqual([], self.commands(["pull"]))

    def test_empty_discovery_after_device_loss_cannot_hide_infrastructure_failure(self):
        self.config["sdks"]["unavailable"] = None
        self.config["discovery"]["phone"] = "empty"
        self.config["attempts"]["upgrade:0:phone"] = {"zero": True, "pull_error": True}
        process = self.run_phase(DEVICE_LIST="unavailable phone")
        self.assert_exit(1, process)
        self.assertIn("Cannot read Android SDK for unavailable", process.stdout)
        self.assertNotIn("Skipping the upgrade phase", process.stdout)
        self.assertIn("produced no identifiable executed tests", process.stdout)
        self.assertEqual(2, len(self.commands(["shell", "am", "instrument"])))

    def test_explicit_upgrade_selector_cannot_skip_empty_execution(self):
        self.config["discovery"]["phone"] = "empty"
        self.config["attempts"]["upgrade:0:phone"] = {"zero": True, "pull_error": True}
        process = self.run_phase(RESOLVED_CATEGORY="upgrade", REQUIRED_CATEGORY="")
        self.assert_exit(1, process)
        self.assertNotIn("Skipping the upgrade phase", process.stdout)
        self.assertIn("produced no identifiable executed tests", process.stdout)
        self.assertEqual(2, len(self.commands(["shell", "am", "instrument"])))

    def test_successful_instrumentation_with_no_allure_results_fails(self):
        self.config["attempts"]["upgrade:0:phone"] = {}
        process = self.run_phase()
        self.assert_exit(1, process)
        self.assertIn("No Allure result files found after pull", process.stdout)
        self.assertIn("Infrastructure-level shard failures", process.stdout)
        self.assertEqual(1, len(self.commands(["pull"])))
        counts = self.merge_and_summarize()
        self.assertEqual(("0", "0"), (counts["selected"], counts["total"]))

    def test_unknown_status_remains_a_failure_and_a_recovery_reaches_release_export(self):
        self.config["attempts"].update({
            "normal:0:phone": {"results": [result(NORMAL, "passed")]},
            "upgrade:0:phone": {"results": [result(RECOVERS), result(PERSISTS, "invalid")]},
            "upgrade:1:phone": {"results": [result(RECOVERS, "passed"), result(PERSISTS, "invalid")]},
        })
        self.assert_exit(0, self.run_phase("normal"))
        upgrade = self.run_phase()
        self.assert_exit(1, upgrade)
        self.assertIn("Attempt 0 results: executed=2, failed=2", upgrade.stdout)
        self.assertIn("Attempt 1 results: executed=2, failed=1", upgrade.stdout)
        github_env = properties(Path(self.env["GITHUB_ENV"]))
        self.assertEqual([PERSISTS], Path(github_env["FINAL_FAILED_TESTS_FILE"]).read_text().splitlines())
        self.assertEqual([PERSISTS, RECOVERS],
                         Path(github_env["FIRST_FAILED_TESTS_FILE"]).read_text().splitlines())
        counts = self.merge_and_summarize()
        self.assertEqual(("2", "1", "3"), (counts["passed"], counts["failed"], counts["total"]))
        merged = {}
        for file in self.merged.glob("*-result.json"):
            data = json.loads(file.read_text())
            merged[data["name"]] = data
        self.assertEqual({"passes", "persists", "recovers"}, set(merged))
        self.assertEqual("unknown", merged["persists"]["status"])
        self.assertIn({"name": "passed_on_rerun", "value": "true"}, merged["recovers"]["labels"])
        self.assertNotIn("passed_on_rerun", {label["name"] for label in merged["passes"]["labels"]})
        report_counts = {f"TESTS_{key.upper()}": value for key, value in counts.items()}
        repository = "wireapp/wire-android"
        output = self.root / "release.json"
        export = self.invoke(
            sys.executable, "export_release_log.py", "--output", str(output),
            **report_counts,
            GITHUB_REPOSITORY=repository,
            GITHUB_RUN_ID="42",
            GITHUB_RUN_ATTEMPT="1",
            GITHUB_WORKFLOW_REF=f"{repository}/.github/workflows/qa-android-prod-tests.yml@refs/heads/develop",
            GITHUB_EVENT_NAME="workflow_dispatch",
            RELEASE_LOG_RUN_MODE="full",
            FLAVOR_INPUT="production",
            RERUN_FAILED_COUNT="1",
            TEST_SOURCE_SHA="a" * 40,
        )
        self.assert_exit(0, export)
        release = json.loads(output.read_text())
        self.assertEqual(1, release["results"]["passed_on_rerun"])
        self.assertEqual(1, release["results"]["failed"])

    def test_partial_deflake_pull_keeps_unseen_id_and_reports_missing_result(self):
        selected = self.root / "selected.txt"
        # Round-robin assigns the first source ID to the first phone.
        selected.write_text(f"{PERSISTS}\n{RECOVERS}\n")
        self.config["attempts"].update({
            "upgrade:1:older": {"pull_error": True},
            "upgrade:1:newer": {"results": [result(RECOVERS, "passed")]},
        })
        process = self.run_phase(
            DEVICE_LIST="older newer", INITIAL_FAILED_TESTS_FILE=str(selected), RERUN_FAILED_ENABLED="false",
        )
        self.assert_exit(1, process)
        self.assertIn("[older] Failed to pull allure-results", process.stdout)
        github_env = properties(Path(self.env["GITHUB_ENV"]))
        pending = Path(github_env["FINAL_FAILED_TESTS_FILE"]).read_text().splitlines()
        self.assertEqual([PERSISTS], pending)
        counts = self.merge_and_summarize(selected=str(selected), summary_exit=1)
        self.assertEqual(("1", "0", "1", "2"),
                         (counts["passed"], counts["failed"], counts["missing"], counts["total"]))

    def test_minimum_sdk_retry_reassigns_to_compatible_phone(self):
        self.config["sdks"].update(older=30, newer=35)
        self.config["requirements"][RECOVERS] = 35
        self.config["attempts"].update({
            "upgrade:0:older": {"zero": True, "pull_error": True},
            "upgrade:0:newer": {"failure": True, "results": [result(RECOVERS, "failed")]},
            "upgrade:1:newer": {"results": [result(RECOVERS, "passed")]},
        })
        process = self.run_phase(DEVICE_LIST="older newer")
        self.assert_exit(0, process)
        calls = self.commands(["shell", "am", "instrument"])
        selectors = [(serial, args) for serial, args in calls if "ciDeviceSdks" in args]
        self.assertEqual({"older", "newer"}, {serial for serial, _ in selectors})
        for _, args in selectors:
            self.assertEqual("30,35", args[args.index("ciDeviceSdks") + 1])
        retries = [(serial, args) for serial, args in calls if "rerunAttempt" in args]
        self.assertEqual(["newer"], [serial for serial, _ in retries])
        retry_args = retries[0][1]
        self.assertEqual(RECOVERS, retry_args[retry_args.index("rerunListInline") + 1])
        self.assertIn("/data/local/tmp/Wire.new.apk", retry_args)
        self.assertIn("/data/local/tmp/Wire.old.apk", retry_args)


if __name__ == "__main__":
    unittest.main()
