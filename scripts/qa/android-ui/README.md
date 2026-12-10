# Android UI Test CI

The workflows below share the execution, retry, deflake and reporting pipeline in
[qa-android-regression-tests.yml](../../../.github/workflows/qa-android-regression-tests.yml).

## Workflows and defaults

Schedules use `Europe/Berlin`, including daylight-saving changes. F-Droid
currently runs manually only; its schedule is commented out. Prod starts when
the Production workflow has built a release.

| Workflow | Default flavor / selector | Schedule (Berlin) | Device group | Additional retries |
| --- | --- | --- | --- | --- |
| [QA Android Alpha Regression](../../../.github/workflows/qa-android-regression-tests.yml) | `alpha release candidate` / `@regression` | Daily, 00:00 | `e2eTests` | 2 |
| [QA Android Beta Regression RC](../../../.github/workflows/qa-android-beta-tests.yml) | `alpha beta` / `@RC` | Daily, 04:00 | `e2eTests` | 2 |
| [QA Android Prod Regression RC](../../../.github/workflows/qa-android-prod-tests.yml) | `production` / `@RC` | After each Production release build | `e2eTests` | 2 |
| [QA Android Emulator Critical Flow Tests](../../../.github/workflows/qa-android-emulator-critical-flow-tests.yml) | `alpha release candidate` / `@criticalFlow` | Daily, 07:00 | `criticalFlow` | 1 |
| [QA Android F-Droid Prod Regression](../../../.github/workflows/qa-android-fdroid-tests.yml) | `fdroid` / `@fdroid` | Manual only | `GrapheneOS` | 1 |

All workflows support **Normal tests** and **Deflake failed tests**. The table
shows normal-run defaults; deflake defaults to **0 additional retries**.
Latest APK is the default build selection.

## Start a manual run

1. In GitHub **Actions**, select the workflow and click **Run workflow**.
2. Use the repository's default branch (currently `develop`).
3. Keep **Normal tests** selected and leave `sourceRunId` empty.
4. Adjust the inputs you need, then start the run.

Common inputs:

- `appBuildNumber`: `latest` or a specific build number.
- `TAGS`: one category, such as `@RC` or `@regression`, or one test ID,
  such as `@TC-8603`. Only the first nonempty comma-separated selector is
  used; `@key:value` selectors are not supported.
- `androidDeviceGroup`: the configured group to run on.
- `androidDeviceId`: optional serial to target one online device in that group.
- `testServiceUrl`: optional override for an existing test-service instance.
  Leave empty to use the configured default.
- `rerunFailedCount`: `0`–`3` additional attempts, or blank for the
  workflow's default above.

For normal Alpha, Beta, Prod and F-Droid runs, leaving `TAGS` empty selects
all tests, not the workflow's default category. Upgrade tests are handled
according to the `isUpgrade` setting. Keep or enter a tag to run only that
category, or enter a test ID to run one case.

For Emulator Critical Flow, leaving `TAGS` empty uses `@criticalFlow`; it does
not select all tests.

### Upgrade tests

Alpha, Beta and Prod include upgrade tests by default. F-Droid defaults to
upgrade mode off. The Emulator Critical Flow workflow does not offer an upgrade
toggle; its default managed-pool runs exclude upgrade tests.

- Turn off `isUpgrade` to skip upgrade-tagged tests in a category run.
- Leave `oldBuildNumber` empty to automatically select the previous APK,
  or supply a specific old build number.
- For a category run with upgrades enabled, non-upgrade tests run first on
  the new APK. The matching upgrade subset runs afterward across the ready
  devices. Upgrade retries and Deflake can use any ready device in the pool.
- Each upgrade-tagged test starts from the old APK and upgrades to the new APK;
  it must not inherit the upgraded installation from the previous test.
- When targeting an upgrade test directly by ID, enable `isUpgrade` so both
  APKs are available. Selecting `@upgrade` also enables upgrade mode outside
  managed-emulator runs.

### Testiny reporting

Prod runs always prepare one shared Testiny run before parallel device execution. With
`testinyRunName` left empty, its title is generated from the resolved APK
version, Berlin date and GitHub run number, for example:

```text
v4.37.0-47150-prod-regression-28/10/2026-run-25
```

Enter a name to override it. An existing open run with that title is reused;
otherwise a run is created.

Manual deflake and automatic retries update the original Testiny run. A different
`testinyRunName` entered for manual deflake is ignored.

Wire notifications include the Testiny run link when available. If a non-Prod or
manual deflake link lookup fails, CI warns and continues without the link.
Prod run preparation must still succeed before tests start.

## Retry failed tests or run manual deflake

Automatic retries happen within the current run and execute only tests that
remain unsuccessful. A count of `2` means one initial execution and up to two
additional attempts. Allure `failed`, `broken` and `unknown` results are
included in the failed-test list.

Testiny reporting uses **Wire-Prism (project 17)**. Test selectors use the
Prism TC IDs from the test annotations. The runtime `TESTINY_API_KEY_ANDROID`
1Password entry must contain a key authorized for Wire-Prism. New normal runs
and their manual deflake reruns report to this same project.

## Manual deflake

Rerun the remaining failures from a previous run:

1. Open **Run workflow** in the **same workflow** as the source run.
2. Choose **Deflake failed tests**.
3. Enter the source run's `manual deflake id`, found in its summary, or leave
   `sourceRunId` empty for that workflow's latest completed run on `develop`.
4. Select the device group used by the source run.
5. Leave `rerunFailedCount` blank for no additional retries, or enter
   `0`–`3`.
6. Start the run.

The manual deflake ID is the GitHub Actions run ID. It appears when the source
run prepares its private deflake input bundle.

Deflake reuses the source APKs, flavor, selector, upgrade settings, device
selection and test-source revision. It runs only the remaining failures and
publishes a separate report. The current hardened CI harness is retained;
the saved source revision supplies `testsCore` and `testsSupport` sources.

A normal or earlier deflake run can be the source, provided it belongs to the
same workflow on the repository's default branch and completed with success
or failure. If its private bundle is unavailable or there are no remaining failures,
the workflow stops; it does not silently select an older run. Cancelled and
timed-out source runs are rejected.

GitHub shows the same input form in both modes. Normal-only settings are
ignored during deflake. The retry count belongs to the current deflake run,
not the source run.

## Web environment for calling tests

Set the repository Actions variable `CALLING_SERVICE_ENV` under
**Settings → Secrets and variables → Actions → Variables**:

- `master` — use `https://wire-webapp-master.zinfra.io/`.
- `custom` (default when unset or empty) — use the test's configured Web client;
  staging currently uses `https://wire-webapp-dev.zinfra.io/`.

This controls remote call participants in scheduled and manual CI runs,
including automatic retries, without code changes.

For direct runner commands, set `CALLING_SERVICE_ENV=master` before
`make qa-ui-run`. For local Gradle and Android Studio arguments, see the
[local guide](../../../tests/testsCore/README.md#web-environment-for-calling-tests).
No calling-service deployment or backend-secret changes are required.

## Test-service configuration

The selected URL is compiled into the instrumentation APK, not the Wire app.
The devices must be able to reach it.

- Normal CI runs use the GitHub Actions variable `TEST_SERVICE_URL`, unless
  `testServiceUrl` is supplied.
- Deflake uses the source bundle's URL, unless explicitly overridden.
  Legacy bundles without a URL require an explicit override.
- The URL is recorded in the private deflake bundle. It must be an
  HTTP(S) origin with an optional port; credentials, path prefixes, queries
  and fragments are rejected.
- Selecting a URL does not deploy or update the test service.

For local runs, use the ignored root `local.properties`:

```properties
testServiceUrl=http://192.168.2.18:8082
```

Local precedence is `TEST_SERVICE_URL` environment variable, then
`-PtestServiceUrl=...`, then `local.properties`. See the
[local test guide](../../../tests/testsCore/README.md) for instrumentation
commands and local Allure reports.

## Devices and runner setup

Device groups are configured in the Actions secret
`ANDROID_DEVICE_GROUPS_JSON`. Group names must match its keys exactly,
and a serial cannot belong to multiple groups.

For existing-device groups, CI uses the online devices in the selected group.
It warns if some are offline and fails if none are online. A specific serial
must be online and belong to that group. A single test ID uses one device;
broader selections are sharded across the selected online devices.

The Emulator Critical Flow workflow manages four pre-provisioned emulators
when `androidDeviceGroup=criticalFlow`:

- AVDs: `critical-flow-1` through `critical-flow-4`.
- Serials: `emulator-5554`, `emulator-5556`, `emulator-5558`, `emulator-5560`.
- These four serials must be the `criticalFlow` entries in the group secret.
- CI validates, starts, checks, collects diagnostics from and stops the pool.
  Required runner resources and AVD settings are checked by
  [emulator_pool.py](emulator_pool.py); the workflow does not provision AVDs.

Entering another configured group in the Emulator Critical Flow workflow uses
that group's existing devices without starting the managed pool. F-Droid also
allows another configured group instead of its `GrapheneOS` default.

Group-level locks prevent overlapping runs for the same group. A shared office
runner lock also serializes execution jobs across suites, so physical-device
tests and the managed emulator pool do not compete for runner resources.

Flavor-to-APK-folder and package mappings come from
`/etc/android-qa/flavors.json` on the runner. Secret-bearing execution jobs use
the protected `android-e2e` GitHub environment. Configure required reviewers
and default-branch restrictions there; workflow validation alone is not the
security boundary.

## Reports and failure visibility

Each suite transfers original Allure results, screenshots, instrumentation logs,
emulator diagnostics and deflake inputs to the internal
[`wireapp/android-e2etest-reports`](https://github.com/wireapp/android-e2etest-reports)
repository. Its reporting workflow generates the full Allure site through Private
GitHub Pages. The public Android run and existing Wire notification contain the
private report link and counts. Instrumentation output is saved to files instead
of streamed to the public console; diagnostic and deflake artifacts are no longer
uploaded to the public repository.

Report generation and publication now belong to the internal reporting repository.
The old `generate-allure-report` and `publish-allure-report` commands have been
removed from `reporting.sh`, including the public `gh-pages` publishing path.

Automatic retries remain grouped by logical test. The private report retains all
attempts and attachments; the existing sanitized local merge is used only for the
public counts and notification. Raw device serials are retained in the private
report. Logs are downloadable from its **Execution logs and device information**
link, compressed as `.gz` files.

The private site contains only the most recently published run across all suites.
Each successful publication replaces the site, so previous report URLs stop
working. The original private input branches remain available for deflake.

Manual deflake reads its validated source run's `reports/<run-id>-<attempt>` branch
in the reporting repository. Only runs that successfully transferred a private
bundle can be used with this path. Older public deflake artifacts are not copied
or republished by this change; run a new normal suite after rollout to establish
a private deflake source. Previous public reports, logs and artifacts are not
removed or rewritten automatically.

The handoff step is non-blocking (`continue-on-error: true`). If the receiver
workflow fails, the step fails with an error and a summary line, but the job keeps
the test result. The Wire notification and release log record omit the report link.

### Rollout configuration

1. Merge the reporting repository's publishing workflow first.
2. In that repository, keep Pages visibility **Private**, and change the Pages
   publishing source to **GitHub Actions**. Keep the `github-pages` environment
   restricted to `main`.
3. Keep `ANDROID_BOB_GH_TOKEN` available to the Android execution jobs. The
   existing `BOT_LOGIN` and `BOT_ID` repository variables identify Git commits.
   Reporting checkouts disable credential persistence. The handoff supplies
   `GH_TOKEN` to Git through a command-scoped GitHub CLI credential helper for
   the push, without saving it in Git configuration.
4. Copy the current `ANDROID_DEVICE_GROUPS_JSON` variable value into an Actions
   secret of the same name, preferably in the existing `android-e2e` environment.
   The workflow now reads the secret so the full device list is masked in step
   headers, then registers each selected device ID for subsequent log masking.
5. Ensure the office runner has `git` and GitHub CLI (`gh`). Setup checks these
   before running tests. Then merge the Android integration and run one suite.

Publication fails rather than sending evidence to a public Pages site. A failed
receiver leaves its incoming evidence on the private reporting branch and exposes
only the receiver's private Actions link in the public run. No runtime
`secrets.json`, APKs or runner workspace are included in the handoff.

## Maintainer references

- [validation.sh](validation.sh): input, retry and selector validation.
- [execution_setup.sh](execution_setup.sh): runner, APK, device and secret setup.
- [run_ui_tests.sh](run_ui_tests.sh): sharding, instrumentation and retries.
- [reporting.sh](reporting.sh): sanitized summaries, deflake bundles and cleanup.
- [handoff_private_report.sh](handoff_private_report.sh) and
  [prepare_private_report.py](prepare_private_report.py): private evidence transfer.
- [prepare_testiny_run.py](prepare_testiny_run.py): prepare Prod's shared Testiny run.
- [validate_source_run.py](validate_source_run.py) and
  [inspect_deflake_bundle.py](inspect_deflake_bundle.py): validate a deflake source.
- [resolve_test_service_url.py](resolve_test_service_url.py): validate service URLs.

Run the existing script tests locally without contacting Testiny or starting
instrumentation:

```bash
python3 -B -m unittest discover -s scripts/qa/android-ui -p 'test_*.py'
```

### Device installation failures

Before sharding, setup installs Wire, the test APK and required Test Services on each
selected device. Devices whose setup fails are excluded from `DEVICE_LIST` and
`DEVICE_COUNT`; tests are distributed across the remaining devices. No ready devices
stops execution. If the remaining tests pass, the job succeeds and the Wire notification
warns how many devices ran and which models were excluded. Test failures still fail the job. Installation
errors remain in the setup step logs. Optional Orchestrator behavior is unchanged.
