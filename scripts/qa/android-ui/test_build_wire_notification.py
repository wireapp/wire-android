#!/usr/bin/env python3
"""Unit tests for Wire notification body generation."""

from __future__ import annotations

import os
import sys
import unittest
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))

from build_wire_notification import build_body, resolve_status_icon


class BuildWireNotificationTest(unittest.TestCase):
    def test_partial_device_setup_reports_warning_when_tests_pass(self) -> None:
        with patch.dict(os.environ, {
            "REPORT_TITLE": "android tests", "DEVICE_SETUP_FAILURES": "1",
            "TESTS_FAILED": "0", "TESTS_TOTAL": "25",
            "DEVICE_COUNT": "6", "DEVICE_SETUP_TOTAL": "7", "DEVICE_SETUP_EXCLUDED": "Xiaomi",
        }, clear=True):
            body = build_body()
        self.assertTrue(body.startswith("⚠️"))
        self.assertIn("Tests passed on 6 of 7 devices. Xiaomi was excluded because installation failed.", body)

    def test_infrastructure_failure_overrides_partial_device_warning(self) -> None:
        with patch.dict(os.environ, {
            "REPORT_TITLE": "android tests", "DEVICE_SETUP_FAILURES": "1",
            "TESTS_FAILED": "0", "TESTS_TOTAL": "25", "JOB_STATUS": "failure",
            "DEVICE_COUNT": "6", "DEVICE_SETUP_TOTAL": "7", "DEVICE_SETUP_EXCLUDED": "Xiaomi",
        }, clear=True):
            body = build_body()
        self.assertTrue(body.startswith("❌"))
        self.assertIn("Run failed.", body)
        self.assertNotIn("Tests passed on", body)

    def test_testiny_link_in_normal_and_deflake_notifications(self) -> None:
        for mode in ("", "deflake"):
            with self.subTest(mode=mode), patch.dict(os.environ, {
                "REPORT_TITLE": "android tests", "TESTINY_RUN_ID": "4711", "RUN_MODE": mode,
            }, clear=True):
                self.assertIn("Testiny run: [open run](https://app.testiny.io/AN/testruns/tr/4711)", build_body())
        with patch.dict(os.environ, {"REPORT_TITLE": "android tests"}, clear=True):
            self.assertNotIn("Testiny run:", build_body())

    def test_labels_fdroid_without_changing_result_reporting(self) -> None:
        with patch.dict(os.environ, {
            "REPORT_TITLE": "android fdroid tests",
            "RUN_NUMBER": "123",
            "EVENT_NAME": "schedule",
            "RESOLVED_TAGS": "@fdroid",
            "TESTS_FAILED": "0",
            "TESTS_TOTAL": "13",
            "PASSED_ON_RERUN_COUNT": "1",
        }, clear=True):
            body = build_body()

        self.assertTrue(body.startswith("✅ android fdroid tests #123"))
        self.assertIn("@fdroid", body)
        self.assertIn("Failed: 0,", body)

    def test_failed_job_stays_failed_even_with_passing_test_results(self) -> None:
        with patch.dict(
            os.environ,
            {
                "JOB_STATUS": "failure",
                "TESTS_FAILED": "0",
                "TESTS_TOTAL": "25",
                "RUN_NUMBER": "123",
                "EVENT_NAME": "workflow_dispatch",
                "PASSED_ON_RERUN_COUNT": "2",
                "REPORT_TITLE": "android critical flows",
            },
            clear=True,
        ):
            body = build_body()

        self.assertTrue(body.startswith("❌ android critical flows #123"))
        self.assertIn("Run failed.", body)
        self.assertIn("Failed: 0,", body)

    def test_reports_publication_failure_even_when_all_tests_pass(self) -> None:
        with patch.dict(os.environ, {
            "REPORT_TITLE": "android tests", "REPORT_PUBLICATION_OUTCOME": "failure",
            "TESTS_FAILED": "0", "TESTS_TOTAL": "14",
        }, clear=True):
            body = build_body()
        self.assertTrue(body.startswith("❌"))
        self.assertIn("Allure report publication failed", body)
        self.assertIn("Failed: 0,", body)

    def test_rejects_missing_or_blank_title(self) -> None:
        for title in (None, "", " \t\n "):
            with self.subTest(title=title):
                values = {} if title is None else {"REPORT_TITLE": title}
                with patch.dict(os.environ, values, clear=True):
                    with self.assertRaisesRegex(RuntimeError, "REPORT_TITLE is required"):
                        build_body()

    def test_uses_failure_icon_when_final_test_results_have_failures(self) -> None:
        with patch.dict(
            os.environ,
            {
                "JOB_STATUS": "success",
                "TESTS_FAILED": "1",
                "TESTS_TOTAL": "25",
            },
            clear=True,
        ):
            self.assertEqual("❌", resolve_status_icon())

    def test_uses_cancelled_icon_before_test_result_summary(self) -> None:
        with patch.dict(
            os.environ,
            {
                "JOB_STATUS": "cancelled",
                "TESTS_FAILED": "0",
                "TESTS_TOTAL": "25",
            },
            clear=True,
        ):
            self.assertEqual("⚪", resolve_status_icon())

    def test_falls_back_to_job_status_when_result_summary_is_missing(self) -> None:
        with patch.dict(os.environ, {"JOB_STATUS": "failure"}, clear=True):
            self.assertEqual("❌", resolve_status_icon())


if __name__ == "__main__":
    unittest.main()
