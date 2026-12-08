#!/usr/bin/env python3
"""Exercise device filtering without connecting to real phones."""
import json
import os
import sys
import subprocess
import tempfile
import unittest
from pathlib import Path


SCRIPT = Path(__file__).with_name("execution_setup.sh").resolve()


class DeviceSetupTest(unittest.TestCase):
    def setup_devices(self, failure="", apk="Wire.apk", upgrade=False, run_tests=False):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            adb = root / "adb"
            adb.write_text(f"#!{sys.executable}\n" + r'''import json, os, shutil, sys
from pathlib import Path
serial = sys.argv[2]
args = sys.argv[3:]
with open(os.environ["ADB_CALLS"], "a") as calls:
    calls.write(" ".join(sys.argv[1:]) + "\n")
if serial in (os.environ["FAIL_DEVICE"],) or os.environ["FAIL_DEVICE"] == "all":
    if os.environ["FAIL_APK"] in args:
        print("INSTALL_FAILED_USER_RESTRICTED", file=sys.stderr)
        sys.exit(1)
if args == ["shell", "pm", "list", "packages"]:
    print("package:com.wire\r")
elif args == ["shell", "getprop", "ro.build.version.sdk"]:
    print("35")
elif args == ["shell", "pm", "list", "instrumentation"]:
    print("instrumentation:com.wire.android.tests.testsCore.test/com.wire.android.tests.support.suite.TaggedTestRunner "
          "(target=com.wire.android.tests.testsCore.test)")
elif args[:3] == ["shell", "am", "instrument"]:
    if "ciListDeviceRequirements" not in args:
        shards = int(args[args.index("numShards") + 1])
        index = int(args[args.index("shardIndex") + 1])
        target = Path(os.environ["SIM_RESULTS"]) / serial
        target.mkdir(parents=True, exist_ok=True)
        for test in range(index, 12, shards):
            (target / f"{test}-result.json").write_text(json.dumps({
                "fullName": f"simulation.Example#test{test}", "status": "passed"}))
        print("OK (simulated tests)")
    print("INSTRUMENTATION_CODE: -1")
elif args[:2] == ["pull", "/sdcard/googletest/test_outputfiles/allure-results"]:
    shutil.copytree(Path(os.environ["SIM_RESULTS"]) / serial,
                    Path(args[2]) / "allure-results", dirs_exist_ok=True)
''')
            adb.chmod(0o755)
            env = {**os.environ, "PATH": f"{root}:{os.environ['PATH']}",
                   "ADB_CALLS": str(root / "calls"), "FAIL_DEVICE": failure, "FAIL_APK": apk,
                   "GITHUB_ENV": str(root / "env"), "DEVICE_LIST": "one two three",
                   "APP_ID": "com.wire", "NEW_APK_PATH": "Wire.apk", "PACKAGES_TO_UNINSTALL": "",
                   "TEST_APP_ID": "com.wire.android.tests.testsCore.test", "TEST_APK_PATH": "test.apk",
                   "TEST_SERVICES_APK_PATH": "services.apk", "ORCHESTRATOR_APK_PATH": "",
                   "IS_UPGRADE": str(upgrade).lower(), "OLD_APK_PATH": "old.apk",
                   "SIM_RESULTS": str(root / "results")}
            if run_tests:
                env["DEVICE_LIST"] = "one two three four five six seven"
            result = subprocess.run(["bash", str(SCRIPT), "install-apks-on-devices"],
                                    env=env, cwd=SCRIPT.parents[3], capture_output=True, text=True)
            if run_tests:
                self.assertEqual(0, result.returncode, result.stderr)
                # GitHub exports GITHUB_ENV values into the following workflow step.
                env.update(line.split("=", 1) for line in (root / "env").read_text().splitlines())
                env.update(RUNNER_TEMP=str(root), RERUN_FAILED_ENABLED="false", TESTINY_RUN_NAME="",
                           RESOLVED_CATEGORY="simulation", RESOLVED_TESTCASE_ID="",
                           INITIAL_FAILED_TESTS_FILE="", APP_APK_BEFORE_ATTEMPT="",
                           GITHUB_STEP_SUMMARY=str(root / "summary"))
                result = subprocess.run(["bash", str(SCRIPT.with_name("run_ui_tests.sh"))],
                                        env=env, cwd=SCRIPT.parents[3], capture_output=True, text=True)
                executed = (root / "retry-state/attempt-0-executed.txt").read_text()
                self.assertEqual({f"simulation.Example#test{i}" for i in range(12)}, set(executed.splitlines()))
            return result, (root / "env").read_text(), (root / "calls").read_text()

    def test_shards_use_only_six_ready_devices_after_one_of_seven_fails(self):
        result, output, calls = self.setup_devices("seven", run_tests=True)
        self.assertIn("DEVICE_COUNT=6\nDEVICE_SETUP_FAILURES=1\n", output)
        self.assertEqual(0, result.returncode, result.stdout + result.stderr)
        self.assertIn("Attempt 0 results: executed=12, failed=0", result.stdout)
        instrumentation = [line for line in calls.splitlines() if "shell am instrument" in line]
        self.assertFalse(any(line.startswith("-s seven ") for line in instrumentation))
        shards = [line for line in instrumentation if "ciListDeviceRequirements" not in line]
        self.assertEqual(6, len(shards))
        for index, device in enumerate(("one", "two", "three", "four", "five", "six")):
            self.assertTrue(any(line.startswith(f"-s {device} ") and
                                f"-e numShards 6 -e shardIndex {index}" in line for line in shards))

    def test_failed_first_middle_or_last_device_is_excluded(self):
        for failure in ("one", "two", "three"):
            with self.subTest(failure=failure):
                result, output, calls = self.setup_devices(failure)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertIn(f"DEVICE_LIST={' '.join(s for s in ('one', 'two', 'three') if s != failure)}\n", output)
                self.assertIn("DEVICE_COUNT=2\nDEVICE_SETUP_FAILURES=1\n", output)
                self.assertIn("INSTALL_FAILED_USER_RESTRICTED", result.stderr)
                self.assertNotIn(f"-s {failure} install -r -t test.apk", calls)

    def test_required_test_apk_and_services_failures_are_excluded(self):
        for apk in ("test.apk", "services.apk"):
            with self.subTest(apk=apk):
                result, output, _ = self.setup_devices("two", apk)
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertIn("DEVICE_LIST=one three\nDEVICE_COUNT=2\nDEVICE_SETUP_FAILURES=1\n", output)

    def test_all_ready_devices_remain_selected(self):
        result, output, _ = self.setup_devices(upgrade=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("DEVICE_LIST=one two three\nDEVICE_COUNT=3\nDEVICE_SETUP_FAILURES=0\n", output)

    def test_upgrade_transfer_failure_is_excluded(self):
        result, output, _ = self.setup_devices("two", "old.apk", upgrade=True)
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertIn("DEVICE_LIST=one three\nDEVICE_COUNT=2\n", output)

    def test_no_ready_devices_stops_setup(self):
        result, output, _ = self.setup_devices("all")
        self.assertNotEqual(0, result.returncode)
        self.assertIn("DEVICE_LIST=\nDEVICE_COUNT=0\nDEVICE_SETUP_FAILURES=3\n", output)
        self.assertIn("No devices completed installation", result.stdout)


if __name__ == "__main__":
    unittest.main()
