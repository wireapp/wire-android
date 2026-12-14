#!/usr/bin/env python3
"""Build the Wire notification body for Critical Flow and F-Droid runs."""

from __future__ import annotations

import json
import os
from pathlib import Path
from urllib.parse import quote, urlsplit, urlunsplit


def env(name: str) -> str:
    return os.environ.get(name, "").strip()


def env_int(name: str) -> int | None:
    value = env(name)
    if not value:
        return None
    try:
        return int(value)
    except ValueError:
        return None


def resolve_status_icon() -> str:
    job_status = env("JOB_STATUS")
    if job_status == "cancelled":
        return "⚪"
    if job_status == "failure":
        return "❌"
    if env("REPORT_PUBLICATION_OUTCOME") == "failure":
        return "❌"
    if env("EMULATOR_CHECK_FAILED") == "true":
        return "❌"

    tests_failed = env_int("TESTS_FAILED")
    tests_total = env_int("TESTS_TOTAL")
    if (env_int("TESTS_MISSING") or 0) > 0:
        return "❌"
    if tests_failed is not None and tests_total is not None and tests_total > 0:
        return "❌" if tests_failed > 0 else ("⚠️" if (env_int("DEVICE_SETUP_FAILURES") or 0) > 0 else "✅")

    return "❌" if job_status == "failure" else "✅"


def resolve_trigger_label(event_name: str) -> str:
    return {
        "merge_group": "merge queue",
        "schedule": "scheduled",
        "workflow_dispatch": "dispatch",
    }.get(event_name, event_name.replace("_", " "))


def resolve_pr_number() -> str:
    event_path = env("GITHUB_EVENT_PATH")
    if not event_path:
        return ""

    try:
        payload = json.loads(Path(event_path).read_text(encoding="utf-8"))
    except Exception:
        return ""

    pull_request = payload.get("pull_request") or {}
    if isinstance(pull_request, dict):
        pr_number = str(pull_request.get("number") or "").strip()
        if pr_number:
            return pr_number

    merge_group = payload.get("merge_group")
    if not isinstance(merge_group, dict):
        merge_group = {}

    prs = payload.get("pull_requests") or merge_group.get("pull_requests") or []
    if isinstance(prs, list) and prs:
        first = prs[0]
        if isinstance(first, dict):
            return str(first.get("number") or "").strip()

    return ""


def escape_url_for_markdown(raw_url: str) -> str:
    parts = urlsplit(raw_url)
    escaped_path = quote(parts.path, safe="/-._~")
    escaped_query = quote(parts.query, safe="=&-._~")
    escaped_fragment = quote(parts.fragment, safe="-._~")
    return urlunsplit(
        (parts.scheme, parts.netloc, escaped_path, escaped_query, escaped_fragment)
    )


def build_body() -> str:
    icon = resolve_status_icon()
    event_name = env("EVENT_NAME")

    title = env("REPORT_TITLE")
    if not title:
        raise RuntimeError("REPORT_TITLE is required for Wire notifications")
    header = f"{icon} {title} #{env('RUN_NUMBER')}"
    pr_number = resolve_pr_number()
    if pr_number:
        header = f"{header} (PR #{pr_number})"

    lines = [header]
    if env("JOB_STATUS") == "failure":
        lines.append("Run failed. See the GitHub job logs.")
    if env("EMULATOR_CHECK_FAILED") == "true":
        lines.append("Emulator diagnostics failed. See the GitHub job logs.")

    if (env_int("DEVICE_SETUP_FAILURES") or 0) > 0:
        ready = env_int("DEVICE_COUNT") or 0
        total = env_int("DEVICE_SETUP_TOTAL") or ready + (env_int("DEVICE_SETUP_FAILURES") or 0)
        outcome = "Tests passed" if icon == "⚠️" else "Tests ran"
        excluded = env("DEVICE_SETUP_EXCLUDED") or "Some devices"
        verb = "was" if (env_int("DEVICE_SETUP_FAILURES") or 0) == 1 else "were"
        lines.append(f"⚠️ {outcome} on {ready} of {total} devices. {excluded} {verb} excluded because installation failed.")

    tags = env("RESOLVED_TAGS")
    if tags:
        lines.append(tags)

    apk_name = env("APK_NAME")
    if apk_name:
        lines.append(apk_name)

    lines.append(f"triggered by: {resolve_trigger_label(event_name)}")

    branch_name = env("BRANCH_NAME")
    if branch_name and event_name in {"schedule", "workflow_dispatch"}:
        lines.append(f"branch: {branch_name}")

    allure_report_url = env("ALLURE_REPORT_URL")
    if allure_report_url:
        safe_allure_report_url = escape_url_for_markdown(allure_report_url).replace(
            "_", "%5F"
        )
        lines.append(
            f"See Allure Reports: [open report]({safe_allure_report_url})"
        )

    elif env("REPORT_PUBLICATION_OUTCOME") == "failure":
        lines.append("Allure report publication failed. See the GitHub run summary for publisher details.")

    if env("PRIVATE_EVIDENCE_URL"):
        evidence_url = escape_url_for_markdown(env("PRIVATE_EVIDENCE_URL"))
        lines.append(f"Private evidence: [open repository]({evidence_url})")

    if env("TESTINY_RUN_ID").isdigit() and int(env("TESTINY_RUN_ID")) > 0:
        lines.append(f"Testiny run: [open run](https://app.testiny.io/AN/testruns/tr/{env('TESTINY_RUN_ID')})")

    if env("RUN_MODE") == "deflake":
        result = (f"Tests selected: {env('TESTS_SELECTED') or '0'}, "
                  f"Passed: {env('TESTS_PASSED') or '0'}, "
                  f"Still unsuccessful: {env('TESTS_FAILED') or '0'}")
        for name in ("SKIPPED", "MISSING"):
            if (env_int(f"TESTS_{name}") or 0) > 0:
                result += f", {name.capitalize()}: {env(f'TESTS_{name}')}"
        lines.append(result)
    else:
        lines.append(
            "Tests passed: "
            f"{env('TESTS_PASSED') or '0'}, "
            f"Failed: {env('TESTS_FAILED') or '0'}, "
            f"Skipped: {env('TESTS_SKIPPED') or '0'}, "
            f"Total: {env('TESTS_TOTAL') or '0'} "
            f"({env('TESTS_SUCCESS_PERCENT') or '0'}%)"
        )

    return "\n".join(lines)


def main() -> None:
    output_path = env("GITHUB_OUTPUT")
    if not output_path:
        raise RuntimeError("GITHUB_OUTPUT is not set")

    body = build_body()
    with open(output_path, "a", encoding="utf-8") as output_file:
        output_file.write("body<<EOF\n")
        output_file.write(body)
        output_file.write("\nEOF\n")


if __name__ == "__main__":
    main()
