"""Rehearse device setup and end-of-job cleanup with fake ADB."""
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import unittest


class RehearseSetup(unittest.TestCase):
    def test_existing_services_reused_and_partial_install_cleaned_up(self):
        for failures in ("xiaomi", "all"):
            with self.subTest(failures=failures), tempfile.TemporaryDirectory() as tmp:
                root = Path(tmp)
                fake_adb = root / "adb"
                fake_adb.write_text(f"#!{sys.executable}\n" + r'''import os
import sys
serial, *args = sys.argv[2:]
with open(os.environ["ADB_CALL_LOG"], "a") as out:
    print(serial, *args, file=out)
if args == ["shell", "pm", "list", "packages"]:
    for package in ("com.wire", "com.wire.old", "com.wire.old.extra"):
        print("package:" + package, end="\r\n")
    if serial == "samsung" and os.environ["SIM_FAIL"] != "all":
        print("package:androidx.test.services", end="\r\n")
    for number in range(6000):
        print(f"package:fixture.package{number}", end="\r\n")
elif args == ["shell", "getprop", "ro.product.manufacturer"]:
    print(serial)
elif args == ["shell", "getprop", "ro.product.model"]:
    print(serial.capitalize())
elif args == ["install", "-r", "-t", "services.apk"]:
    if serial == "xiaomi" or os.environ["SIM_FAIL"] == "all":
        print("INSTALL_FAILED_USER_RESTRICTED", file=sys.stderr)
        sys.exit(1)
''')
                fake_adb.chmod(0o755)
                env = {
                    **os.environ,
                    "PATH": f"{root}:{os.environ['PATH']}",
                    "ADB_CALL_LOG": str(root / "calls"),
                    "GITHUB_ENV": str(root / "env"),
                    "SIM_FAIL": failures,
                    "DEVICE_LIST": "samsung pixel xiaomi",
                    "APP_ID": "com.wire",
                    "TEST_APP_ID": "com.wire.android.tests.testsCore.test",
                    "PACKAGES_TO_UNINSTALL": "com.wire.old",
                    "IS_UPGRADE": "true",
                    "NEW_APK_PATH": "new.apk",
                    "OLD_APK_PATH": "old.apk",
                    "TEST_APK_PATH": "test.apk",
                    "TEST_SERVICES_APK_PATH": "services.apk",
                    "ORCHESTRATOR_APK_PATH": "",
                }
                setup = subprocess.run(
                    ["bash", "scripts/qa/android-ui/execution_setup.sh", "install-apks-on-devices"],
                    env=env, capture_output=True, text=True, timeout=30,
                )
                self.assertEqual(setup.returncode, int(failures == "all"), setup.stdout + setup.stderr)
                outcome = dict(line.split("=", 1) for line in (root / "env").read_text().splitlines())
                self.assertEqual(outcome["DEVICE_LIST"], "" if failures == "all" else "samsung pixel")
                self.assertEqual(outcome["DEVICE_SETUP_ALL"], "samsung pixel xiaomi")
                self.assertEqual(outcome["DEVICE_SETUP_FAILURES"], "3" if failures == "all" else "1")
                calls = (root / "calls").read_text()
                if failures == "xiaomi":
                    self.assertNotIn("samsung install -r -t services.apk", calls)
                self.assertIn("pixel install -r -t services.apk", calls)
                self.assertIn("xiaomi install -r -t test.apk", calls)
                self.assertIn("xiaomi install -r -t services.apk", calls)
                for serial in ("samsung", "pixel", "xiaomi"):
                    self.assertIn(f"{serial} uninstall com.wire.old\n", calls)
                    self.assertIn(f"{serial} push old.apk /data/local/tmp/Wire.old.apk", calls)
                    self.assertIn(f"{serial} push new.apk /data/local/tmp/Wire.new.apk", calls)
                subprocess.run(
                    ["bash", "scripts/qa/android-ui/reporting.sh", "cleanup-devices"],
                    env={**env, **outcome}, check=True, capture_output=True, text=True, timeout=30,
                )
                cleanup = (root / "calls").read_text()[len(calls):]
                for serial in ("samsung", "pixel", "xiaomi"):
                    self.assertIn(f"{serial} uninstall {env['TEST_APP_ID']}\n", cleanup)
                    self.assertIn(f"{serial} uninstall com.wire\n", cleanup)
                    self.assertIn(f"{serial} shell rm -f /data/local/tmp/Wire.old.apk /data/local/tmp/Wire.new.apk",
                                  cleanup)
                self.assertNotIn("uninstall androidx.test.services", cleanup)


if __name__ == "__main__":
    unittest.main()
