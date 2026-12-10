#!/usr/bin/env python3
"""Rehearse the Android regression workflow offline from the repository root."""

import json
import os
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import unittest


REPO = Path.cwd()
WORKFLOW = (REPO / ".github/workflows/qa-android-regression-tests.yml").read_text()
NORMAL = "run-android-ui-tests"
DEFLAKE = "run-manual-deflake"
DEVICES = ["pixel-one", "pixel-two", "pixel-three", "pixel-four", "pixel-five", "pixel-six", "xiaomi"]
NORMAL_TEST = "sample.ConversationTests#givenParticipant_whenSending_thenMessageAppears"
BACKUP_CONTROL = "sample.BackupTest#givenBackup_whenExporting_thenArchiveIsWritten"
UPGRADE_TEST = "sample.UpgradeVersion#givenOldBuild_whenUpdating_thenDataPersists"
UPGRADE_BACKUP = (
    "sample.BackupTest#givenIWantToImportABackupCreatedOnPreviousVersion"
    "_whenIImportIt_thenMessagesAreRestored"
)


def job_text(job):
    return re.split(r"(?m)^  [\w-]+:\s*$", WORKFLOW.split(f"\n  {job}:\n", 1)[1], maxsplit=1)[0]


def step_text(job, name):
    return job_text(job).split(f"      - name: {name}\n", 1)[1].split("\n      - name:", 1)[0]


def shell_step(job, name):
    lines = step_text(job, name).splitlines()
    for index, line in enumerate(lines):
        if line == "        run: |":
            body = []
            for part in lines[index + 1:]:
                if part.strip() and not part.startswith("          "):
                    break
                body.append(part[10:])
            return "\n".join(body)
        if line.startswith("        run: "):
            return line.removeprefix("        run: ")
    raise ValueError(f"No shell step found for {job}/{name}")


def expression(body):
    return "$" + "{{ " + body + " }}"


MAKE_STUB = r"""
import json
import os
from pathlib import Path
import sys

target, *args = sys.argv[1:]
keys = ("ALLURE_RESULTS_ROOT", "DEVICE_LIST", "DEVICE_COUNT", "EXCLUDE_CATEGORY",
        "INITIAL_FAILED_TESTS_FILE", "IS_UPGRADE", "REQUIRED_CATEGORY", "RESOLVED_CATEGORY",
        "RESOLVED_TESTCASE_ID", "RETRY_STATE_DIR", "RETRY_STATE_DIRS", "TESTINY_RUN_NAME")
record = {key: os.environ.get(key, "") for key in keys}
record["target"] = " ".join(sys.argv[1:])
if record["INITIAL_FAILED_TESTS_FILE"]:
    record["selected"] = Path(record["INITIAL_FAILED_TESTS_FILE"]).read_text().splitlines()
with open(os.environ["MAKE_CALLS"], "a") as log:
    log.write(json.dumps(record) + "\n")
if target == "qa-ui-setup" and args in (
    ["cmd=detect-target-devices"], ["cmd=install-apks-on-devices"]
):
    os.execvp("bash", ["bash", "scripts/qa/android-ui/execution_setup.sh", args[0][4:]])
if target == "qa-ui-report" and args in (
    ["cmd=combine-retry-state"], ["cmd=prepare-deflake-bundle"]
):
    os.execvp("bash", ["bash", "scripts/qa/android-ui/reporting.sh", args[0][4:]])
if target == "qa-ui-run" and not args:
    retry = Path(record["RETRY_STATE_DIR"] or Path(os.environ["RUNNER_TEMP"]) / "retry-state")
    failed = json.loads(os.environ["PHASE_FAILURES"]).get(retry.name, [])
    retry.mkdir(exist_ok=True)
    (retry / "first-attempt-failed.txt").write_text("".join(test + "\n" for test in failed))
    (retry / "attempt-0-failed.txt").write_text("".join(test + "\n" for test in failed))
    status = json.loads(os.environ["PHASE_STATUS"]).get(retry.name, 0)
    sys.exit(status)
sys.exit("Unexpected make invocation: " + repr(sys.argv[1:]))
"""

ADB_STUB = r"""
import json
import os
import sys

args = sys.argv[1:]
with open(os.environ["ADB_CALLS"], "a") as log:
    log.write(json.dumps(args) + "\n")
devices = json.loads(os.environ["DEVICE_GROUPS_JSON"])["e2eTests"]
if args == ["devices"]:
    print("List of devices attached")
    for device in devices:
        print(f"{device}\tdevice")
    sys.exit()
if len(args) < 3 or args[0] != "-s" or args[1] not in devices:
    sys.exit(f"Unexpected adb invocation: {args}")
serial, command = args[1], args[2:]
if command == ["shell", "getprop", "ro.build.version.sdk"]:
    print(36 if serial == "pixel-six" else 35)
elif command == ["shell", "getprop", "ro.product.manufacturer"]:
    print("Xiaomi" if serial == "xiaomi" else "Google")
elif command == ["shell", "pm", "list", "packages"]:
    print("package:com.wire")
elif command == ["wait-for-device"] or command[0] in ("install", "push"):
    pass
elif command[:2] in (
    ["shell", "rm"], ["shell", "uiautomator"], ["shell", "cmd"]
):
    pass
else:
    sys.exit(f"Unexpected adb invocation: {args}")
"""

PYTHON_STUB = r"""
import json
import os
import sys

args = sys.argv[1:]
if args[0] == "scripts/qa/android-ui/prepare_testiny_run.py":
    with open(os.environ["TESTINY_CALLS"], "a") as log:
        log.write(json.dumps([args[1:], os.environ.get("TESTINY_RUN_NAME_INPUT", "")]) + "\n")
    if os.environ.get("FAKE_TESTINY_FAILURE") == "true":
        sys.exit(17)
    with open(os.environ["GITHUB_OUTPUT"], "a") as outputs:
        outputs.write("testinyRunName=" + os.environ["FAKE_PREPARED_RUN"] + "\n")
elif args[0] in (
    "scripts/qa/android-ui/resolve_device_group.py",
    "scripts/qa/android-ui/install_apk_xiaomi.py",
    "scripts/qa/android-ui/prepare_deflake_bundle.py",
):
    os.execv(sys.executable, [sys.executable, "-B", *args])
else:
    sys.exit(f"Unexpected python3 invocation: {args}")
"""


class WorkflowSimulation(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory()
        self.addCleanup(self.temp.cleanup)
        self.root = Path(self.temp.name)
        for name, script in (("make", MAKE_STUB), ("adb", ADB_STUB), ("python3", PYTHON_STUB)):
            executable = self.root / name
            executable.write_text(f"#!{sys.executable}\n" + script)
            executable.chmod(0o755)
        self.env = {
            "PATH": f"{self.root}{os.pathsep}{os.defpath}",
            "RUNNER_TEMP": str(self.root),
            "GITHUB_ENV": str(self.root / "env"),
            "GITHUB_OUTPUT": str(self.root / "output"),
            "MAKE_CALLS": str(self.root / "make.log"),
            "ADB_CALLS": str(self.root / "adb.log"),
            "TESTINY_CALLS": str(self.root / "testiny.log"),
            "TARGET_DEVICE_GROUP": "e2eTests",
            "DEVICE_GROUPS_JSON": json.dumps({"e2eTests": DEVICES}),
            "APP_ID": "com.wire",
            "TEST_APP_ID": "com.wire.android.tests.testsCore.test",
            "NEW_APK_PATH": "new.apk",
            "OLD_APK_PATH": "old.apk",
            "TEST_APK_PATH": "test.apk",
            "TEST_SERVICES_APK_PATH": "services.apk",
            "IS_UPGRADE": "false",
            "RESOLVED_CATEGORY": "",
            "RESOLVED_TESTCASE_ID": "",
            "ALLURE_RESULTS_ROOT": str(self.root / "allure-results"),
            "TESTINY_RUN_NAME": "",
            "UPGRADE_TESTINY_RUN_NAME": "",
            "FAKE_PREPARED_RUN": "Prepared Testiny run",
            "PHASE_FAILURES": "{}",
            "PHASE_STATUS": "{}",
        }

    def run_step(self, job, name, status=0):
        result = subprocess.run(
            ["bash", "--noprofile", "--norc", "-eo", "pipefail", "-c", shell_step(job, name)],
            cwd=REPO, env=self.env, check=False, capture_output=True, text=True, timeout=30,
        )
        self.assertEqual(status, result.returncode, result.stdout + result.stderr)
        env_file = Path(self.env["GITHUB_ENV"])
        if env_file.exists():
            self.env.update(line.split("=", 1) for line in env_file.read_text().splitlines())
            env_file.unlink()
        return result.stdout

    def records(self, name):
        return [json.loads(line) for line in (self.root / name).read_text().splitlines()]

    def calls(self, target):
        return [call for call in self.records("make.log") if call["target"] == target]

    def test_expression_bindings_for_defaults_prepared_names_and_deflake(self):
        run_inputs = WORKFLOW.split("      isUpgrade:\n", 1)[1].split("      oldBuildNumber:", 1)[0]
        self.assertIn("default: true", run_inputs)
        tag_inputs = WORKFLOW.split("      TAGS:\n", 1)[1].split("      testinyRunName:", 1)[0]
        self.assertIn('default: "@regression"', tag_inputs)
        self.assertIn(
            "resolvedIsUpgrade: " + expression(
                "!inputs.emulatorPool && (steps.resolve_run_inputs.outputs.isUpgrade == 'true' "
                "|| steps.resolve_selector.outputs.category == 'upgrade')"
            ), job_text("validate-and-resolve-inputs"),
        )
        prepared = "steps.prepare_testiny.outputs.testinyRunName"
        resolved = "needs.validate-and-resolve-inputs.outputs."
        source = "steps.validate_deflake_input.outputs."
        bindings = (
            (NORMAL, "Prepare Testiny run", {
                "AUTO_TESTINY_RUN": "inputs.autoTestinyRun",
                "TESTINY_RUN_NAME_INPUT": resolved + "resolvedTestinyRunName",
            }),
            (NORMAL, "Detect target device(s)", {"RESOLVED_TESTCASE_ID": resolved + "resolvedTestCaseId"}),
            (NORMAL, "Install APK(s) on device(s)", {"IS_UPGRADE": resolved + "resolvedIsUpgrade"}),
            (NORMAL, "Run UI tests (auto-rerun failed tests)", {
                "RESOLVED_CATEGORY": resolved + "resolvedCategory",
                "RESOLVED_TESTCASE_ID": resolved + "resolvedTestCaseId",
                "IS_UPGRADE": resolved + "resolvedIsUpgrade",
                "TESTINY_RUN_NAME": prepared + " || " + resolved + "resolvedTestinyRunName",
                "UPGRADE_TESTINY_RUN_NAME": prepared,
            }),
            (DEFLAKE, "Resolve source Testiny run", {"TESTINY_RUN_NAME_INPUT": source + "effectiveTestinyRunName"}),
            (DEFLAKE, "Install APK(s) on device(s)", {"IS_UPGRADE": source + "isUpgrade"}),
            (DEFLAKE, "Run failed tests from private deflake bundle", {
                "INITIAL_FAILED_TESTS_FILE": source + "failedTestsFile",
                "IS_UPGRADE": source + "isUpgrade",
                "TESTINY_RUN_NAME": source + "effectiveTestinyRunName",
                "UPGRADE_TESTINY_RUN_NAME": prepared,
            }),
        )
        for job, step, expected in bindings:
            for name, value in expected.items():
                with self.subTest(job=job, step=step, binding=name):
                    self.assertIn(f"\n          {name}: {expression(value)}\n", "\n" + step_text(job, step))
        self.assertIn(
            f"if: inputs.autoTestinyRun || {resolved}resolvedTestinyRunName != ''",
            step_text(NORMAL, "Prepare Testiny run"),
        )
        self.assertIn(
            f"if: {source}effectiveTestinyRunName != ''", step_text(DEFLAKE, "Resolve source Testiny run"),
        )
        self.assertIn("if: always()", step_text(DEFLAKE, "Prepare private deflake input bundle"))

    def test_normal_regression_without_upgrade_excludes_upgrade(self):
        self.env.update(RESOLVED_CATEGORY="regression", TESTINY_RUN_NAME="Manual run")
        self.run_step(NORMAL, "Run UI tests (auto-rerun failed tests)")
        [call] = self.calls("qa-ui-run")
        self.assertEqual(("regression", "upgrade", "", "Manual run"),
                         tuple(call[key] for key in ("RESOLVED_CATEGORY", "EXCLUDE_CATEGORY",
                                                    "REQUIRED_CATEGORY", "TESTINY_RUN_NAME")))
        self.assertEqual([], self.calls("qa-ui-report cmd=combine-retry-state"))

    def test_default_broad_upgrade_runs_both_phases_on_seven_prepared_devices(self):
        self.env.update(IS_UPGRADE="true", RESOLVED_CATEGORY="regression",
                        TESTINY_RUN_NAME="Prepared Testiny run", UPGRADE_TESTINY_RUN_NAME="Prepared Testiny run")
        self.run_step(NORMAL, "Detect target device(s)")
        self.run_step(NORMAL, "Install APK(s) on device(s)")
        self.assertEqual(("7", "0", "7"), tuple(self.env[key] for key in (
            "DEVICE_COUNT", "DEVICE_SETUP_FAILURES", "DEVICE_SETUP_TOTAL",
        )))
        for serial in DEVICES:
            for apk in ("old", "new"):
                self.assertIn(["-s", serial, "push", f"{apk}.apk", f"/data/local/tmp/Wire.{apk}.apk"],
                              self.records("adb.log"))
        self.assertIn(["-s", "xiaomi", "shell", "cmd", "appops", "set", self.env["TEST_APP_ID"],
                       "10021", "allow"], self.records("adb.log"))
        self.run_step(NORMAL, "Run UI tests (auto-rerun failed tests)")
        normal, upgrade = self.calls("qa-ui-run")
        self.assertEqual(["regression", "regression"], [call["RESOLVED_CATEGORY"] for call in (normal, upgrade)])
        self.assertEqual(("upgrade", ""), (normal["EXCLUDE_CATEGORY"], normal["REQUIRED_CATEGORY"]))
        self.assertEqual(("", "upgrade"), (upgrade["EXCLUDE_CATEGORY"], upgrade["REQUIRED_CATEGORY"]))
        for phase, call in (("normal", normal), ("upgrade", upgrade)):
            self.assertEqual(DEVICES, call["DEVICE_LIST"].split())
            self.assertEqual("7", call["DEVICE_COUNT"])
            self.assertEqual("Prepared Testiny run", call["TESTINY_RUN_NAME"])
            self.assertEqual(self.root / f"retry-state-{phase}", Path(call["RETRY_STATE_DIR"]))
            self.assertEqual(self.root / "allure-results" / phase, Path(call["ALLURE_RESULTS_ROOT"]))
        self.assertEqual(self.root / "retry-state-combined", Path(self.env["RETRY_STATE_DIR"]))

    def test_upgrade_category_runs_once_and_requires_a_prepared_testiny_name(self):
        self.env.update(IS_UPGRADE="true", RESOLVED_CATEGORY="upgrade",
                        TESTINY_RUN_NAME="Unresolved manual run")
        self.run_step(NORMAL, "Run UI tests (auto-rerun failed tests)")
        [call] = self.calls("qa-ui-run")
        self.assertEqual(("upgrade", ""), (call["RESOLVED_CATEGORY"], call["TESTINY_RUN_NAME"]))
        self.assertEqual(self.root / "retry-state-upgrade", Path(call["RETRY_STATE_DIR"]))
        self.assertEqual([], self.calls("qa-ui-report cmd=combine-retry-state"))

    def test_single_id_runs_once_on_the_newest_device(self):
        self.env.update(IS_UPGRADE="true", RESOLVED_TESTCASE_ID="TC-1",
                        TESTINY_RUN_NAME="Prepared Testiny run", UPGRADE_TESTINY_RUN_NAME="Prepared Testiny run")
        self.run_step(NORMAL, "Detect target device(s)")
        self.run_step(NORMAL, "Install APK(s) on device(s)")
        self.run_step(NORMAL, "Run UI tests (auto-rerun failed tests)")
        [call] = self.calls("qa-ui-run")
        self.assertEqual(("TC-1", "pixel-six", "1", "Prepared Testiny run"), tuple(
            call[key] for key in ("RESOLVED_TESTCASE_ID", "DEVICE_LIST", "DEVICE_COUNT", "TESTINY_RUN_NAME")
        ))
        self.assertEqual(self.root / "retry-state-upgrade", Path(call["RETRY_STATE_DIR"]))
        self.assertEqual([], self.calls("qa-ui-report cmd=combine-retry-state"))

    def test_broad_upgrade_combines_after_either_phase_fails(self):
        for failed_phase, test in (("normal", NORMAL_TEST), ("upgrade", UPGRADE_TEST)):
            with self.subTest(phase=failed_phase):
                (self.root / "make.log").unlink(missing_ok=True)
                directory = f"retry-state-{failed_phase}"
                self.env.update(IS_UPGRADE="true", RESOLVED_CATEGORY="regression",
                                TESTINY_RUN_NAME="Manual run", UPGRADE_TESTINY_RUN_NAME="",
                                PHASE_FAILURES=json.dumps({directory: [test]}),
                                PHASE_STATUS=json.dumps({directory: 23}))
                self.run_step(NORMAL, "Run UI tests (auto-rerun failed tests)", status=23)
                normal, upgrade = self.calls("qa-ui-run")
                self.assertEqual(("Manual run", ""), (normal["TESTINY_RUN_NAME"], upgrade["TESTINY_RUN_NAME"]))
                self.assertEqual(
                    ["qa-ui-run", "qa-ui-run", "qa-ui-report cmd=combine-retry-state"],
                    [call["target"] for call in self.records("make.log")],
                )
                self.assertEqual([test], Path(self.env["FINAL_FAILED_TESTS_FILE"]).read_text().splitlines())

    def test_manual_deflake_splits_and_retains_failures_for_the_next_run(self):
        selected = self.root / "source-failed-tests"
        selected.write_text("\n".join([UPGRADE_BACKUP, NORMAL_TEST, BACKUP_CONTROL, UPGRADE_TEST]) + "\n")
        bundle = self.root / "deflake-input-next"
        self.env.update(
            IS_UPGRADE="true", INITIAL_FAILED_TESTS_FILE=str(selected), DEFLAKE_BUNDLE_DIR=str(bundle),
            TESTINY_RUN_NAME="Original Testiny run", UPGRADE_TESTINY_RUN_NAME="Resolved original run",
            PHASE_FAILURES=json.dumps({
                "retry-state-normal-deflake": [NORMAL_TEST],
                "retry-state-upgrade-deflake": [UPGRADE_TEST],
            }),
            PHASE_STATUS=json.dumps({"retry-state-normal-deflake": 4, "retry-state-upgrade-deflake": 5}),
        )
        self.run_step(DEFLAKE, "Run failed tests from private deflake bundle", status=4)
        normal, upgrade = self.calls("qa-ui-run")
        self.assertEqual([NORMAL_TEST, BACKUP_CONTROL], normal["selected"])
        self.assertEqual([UPGRADE_BACKUP, UPGRADE_TEST], upgrade["selected"])
        self.assertEqual(("Original Testiny run", "Resolved original run"),
                         (normal["TESTINY_RUN_NAME"], upgrade["TESTINY_RUN_NAME"]))
        for phase, call in (("normal", normal), ("upgrade", upgrade)):
            self.assertEqual(self.root / f"retry-state-{phase}-deflake", Path(call["RETRY_STATE_DIR"]))
            self.assertEqual(self.root / "allure-results" / phase, Path(call["ALLURE_RESULTS_ROOT"]))
        self.run_step(DEFLAKE, "Prepare private deflake input bundle")
        self.assertEqual(sorted([NORMAL_TEST, UPGRADE_TEST]), (bundle / "failed-tests.txt").read_text().splitlines())
        self.assertEqual("Original Testiny run", json.loads((bundle / "metadata.json").read_text())["testiny_run_name"])

    def test_normal_deflake_uses_the_original_list_without_splitting(self):
        selected = self.root / "source-failed-tests"
        selected.write_text(NORMAL_TEST + "\n")
        self.env.update(INITIAL_FAILED_TESTS_FILE=str(selected), TESTINY_RUN_NAME="Original Testiny run")
        self.run_step(DEFLAKE, "Run failed tests from private deflake bundle")
        [call] = self.calls("qa-ui-run")
        self.assertEqual(str(selected), call["INITIAL_FAILED_TESTS_FILE"])
        self.assertEqual([NORMAL_TEST], call["selected"])
        self.assertEqual("Original Testiny run", call["TESTINY_RUN_NAME"])
        self.assertEqual([], self.calls("qa-ui-report cmd=combine-retry-state"))

    def test_optional_testiny_lookup_failure_continues_normal_and_deflake(self):
        self.env.update(AUTO_TESTINY_RUN="false", FAKE_TESTINY_FAILURE="true",
                        TESTINY_RUN_NAME_INPUT="Source run")
        for job, name in ((NORMAL, "Prepare Testiny run"), (DEFLAKE, "Resolve source Testiny run")):
            with self.subTest(job=job):
                self.assertIn("upgrade Testiny sync disabled", self.run_step(job, name))
        self.assertEqual([[["--existing-only"], "Source run"]] * 2, self.records("testiny.log"))
        self.assertFalse(Path(self.env["GITHUB_OUTPUT"]).exists())

    def test_mandatory_testiny_preparation_exposes_success_and_failure(self):
        self.env.update(AUTO_TESTINY_RUN="true", TESTINY_RUN_NAME_INPUT="")
        self.run_step(NORMAL, "Prepare Testiny run")
        outputs = Path(self.env["GITHUB_OUTPUT"])
        self.assertEqual("testinyRunName=Prepared Testiny run\n", outputs.read_text())
        outputs.unlink()
        self.env["FAKE_TESTINY_FAILURE"] = "true"
        self.run_step(NORMAL, "Prepare Testiny run", status=17)
        self.assertFalse(outputs.exists())
        self.assertEqual([[[], ""]] * 2, self.records("testiny.log"))


if __name__ == "__main__":
    unittest.main()
