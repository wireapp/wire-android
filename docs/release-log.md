# Android release log

The release log lists each Android build and regression run for a release on one Confluence page. QA and the release captain read the page instead of collecting run links by hand. The log shows results. It never blocks a build, test, signing step, or deployment.

[ADR 0020](adr/0020-android-release-log.md) records the design.

## How it works

1. The Beta release and Production workflows each export two small files, `evidence.json`, as artifacts. One holds the release context. The other holds the digest of each signed APK. Both are kept for 90 days. A separate job exports the context, so a failed build still leaves it.
2. When the workflow ends, even if it failed or was cancelled, the `Release log` workflow starts. It runs `develop` code only.
3. It reads the run metadata and the two files from GitHub, and checks them against each other.
4. It sends one HTTPS POST with flat text fields to a Confluence automation webhook.
5. A Confluence automation rule appends the entry to the page for that release version, and creates the page for the first entry.

Production runs are logged the same way. The report lists only the Prod pipeline: `validate-release`, the Prod build, and one row for each deployment target (`s3`, `google-play`, `github-release`). It leaves out the F-Droid pipeline and the `deployment-summary` job, because a summary is not proof of any one target. F-Droid and other flavors export no evidence and get no entry. A rerun that only deploys reports its own attempt and jobs, and says the build evidence belongs to an earlier attempt.

The Production workflow starts the production regression itself. After `build-production` succeeds, the job `start-prod-regression` reads the APK file name from the `release-log-build-Prod-<run id>-<attempt>` artifact of the latest attempt and dispatches `qa-android-prod-tests.yml` from the default branch with that file name as `appBuildNumber`. The regression tests the APK this run deployed, even when another build lands first. The job never fails the Production run. If the dispatch fails, the job shows a failed step and an error annotation, and the entry stays green. Start the regression by hand then. A manual run joins the log the same way, through the `QA Android Prod Regression RC` trigger.

## What an entry holds

| Field | Content |
| --- | --- |
| `releaseVersion` | Bare version, for example `4.38.0`. |
| `kind` | `Beta N`, `Production`, `Regression`, or `Deflake`. |
| `result` | A mark and a word: `✅ passed`, `❌ failed`, `⚠️ partial`, or `⏹️ cancelled`. The mark shows at a glance whether the build can ship. |
| `runUrl` | The run and attempt on GitHub. |
| `commit` | Short application SHA of the run. For a regression, the commit of the matched production build, empty when none matches. |
| `apkName`, `apkSha256` | The final signed APK, after signing lineage. |
| `buildRunUrl` | The matched build run, for a regression only. |
| `deploy` | Build events only. Each delivery target and its result: Production reads `google-play production 10% inProgress ✅ · s3 ✅ · github-release ✅`, Beta reads `s3 ✅ · google-play Wire Employees completed ✅ · Publish beta prerelease ✅`. Any other release job shows only when it did not succeed, for example `Build Prod-Compatrelease ❌`. Marks: ✅ success, ❌ failure, timed out, or startup failure, ⏹️ cancelled, ⏭️ skipped, ❔ anything else or unknown. Empty when every job succeeded and none was a delivery target. |
| `tests` | Test counts, selector, and report link, for a regression only. Full and deflake runs add `testiny https://app.testiny.io/AN/testruns/tr/<id>` when the Testiny run ID is available, so QA does not copy the link by hand. Entries without an ID, including older records or deflake runs whose lookup failed, omit the Testiny link. The report link appears only when it is this run's report, see [How the reporter attributes a regression](#how-the-reporter-attributes-a-regression). A test that failed first and passed on a rerun shows as `N passed on rerun`. |
| `gaps` | `none`, or the items from [Gaps](#gaps) that apply, separated by `; `. |
| `eventId` | The event identity, `<kind>:<repository>:<run id>:<attempt>`. A replay carries the same value. |
| `jiraUrl` | Every ticket of `Android <version>` in Jira. Empty on the unmatched page. |
| `date` | When the run attempt finished, in UTC to the minute, for example `2026-12-04 14:03 UTC`. Each entry shows when its build or regression happened. A replay prints the same value. |

`eventId` is the twelfth field. Add it to the webhook rule's field list and show it in the entry, so a replay is easy to spot on the page. The rule needs this change before the reporter sends the field.

`jiraUrl` is the thirteenth field. The rule shows it as the Markdown link `[tickets](<jiraUrl>)`, typed as plain text, because the rule cannot build a URL from a smart value itself.

`date` is the fourteenth field. Add it to the webhook rule's field list and print it in the entry as plain text. The reporter reads it from `updated_at` of the requested run attempt. On every run we checked, GitHub kept that value once the attempt completed, also after later reruns, so a replay with `workflow_dispatch` writes the same date. The rule does not use `{{now}}`, which would stamp the replay time. A run attempt without a valid `updated_at` is not reported. Until the rule prints the field, the page shows no date.

A missing result is never a pass. A run with no executed test, or with more selected tests than counted tests, is never a pass either. A run whose evidence file is missing still gets an entry that says so.

## Gaps

The `gaps` field has a closed set of five items. The page never shows anything else.

| Item | Meaning | Result |
| --- | --- | --- |
| `Evidence missing` | An export is missing, expired, or invalid. | `partial` |
| `Tests incomplete` | The results are missing or empty, no test ran, or selected tests have no result. | `partial` |
| `Deflake not verified` | A deflake run does not trace back to a full run. | `partial` |
| `Not attached to a build` | The regression matches no single production build. | Unchanged |
| `Earlier attempt` | The evidence belongs to an earlier attempt of the run. | Unchanged |

A cancelled run stays `cancelled`, and a failed run or a failed test stays `failed`. A run whose conclusion is not success is `partial`. The other gaps never lower a pass: a passing regression that matches no build reads `passed` with `Not attached to a build`.

Each gap also has a detail, and some gaps are notes with no item, such as a dropped report link or a failed build that produced no APK. The page does not show details. They are in the job summary of the `Release log` run, under `Details`.

## Manual and branch runs of a release workflow are skipped

Only a run that a tag push started (Beta) or a `release` event started (Production) is a release run. The reporter checks the event and the run's `head_branch`. A manual run, or a run from a branch, is not reported, even if the branch is named like a tag. This stops a user with write access from forging an entry with a modified workflow. A build from a branch that has no export steps is skipped too. Its run has no `Export release log context` job and uploaded no `release-log-*` artifact in any attempt. A run whose export job ran and left no evidence is not skipped, and it shows the gap. A skipped run writes no payload, logs `Release log: run <id> has nothing to report`, and ends green.

A regression run of `qa-android-prod-tests.yml` is a release run only when it was dispatched (`workflow_dispatch`), by a person or by the Production workflow, from the default branch or from a `release/*` branch. A scheduled run, a push, or a dispatch from any other branch is skipped the same way, before the reporter reads any artifact. The reporter reads the default branch from one repository call. A deflake source run must pass the same check. A production build record counts only when its own run was a `release` event on a version tag.

## Production regression evidence

Only a dispatched run of `qa-android-prod-tests.yml` with the `production` flavor writes a regression record. Scheduled runs, the other QA workflows, and runs of other flavors write none, including a deflake of a run of another flavor. The `TAGS` value does not identify a production regression, because scheduled runs use `@RC` too. A deflake run of a production regression writes a record as well.

The QA execution job adds two steps after the test summary and before cleanup: `Export release log QA record` and `Upload release log QA record`. Both continue on error and run after failed tests. A cancelled run writes nothing, and the page shows the evidence as unavailable. The normal job has exactly these two steps for the release log. The deflake job adds a third, `Upload release log skip marker`, described below. The artifact is `release-log-qa-<run id>-<attempt>`, kept for 90 days. For a manual run, `<run id>` is the run of `qa-android-prod-tests.yml`, because it calls the shared regression workflow.

The record holds:

- The SHA-256 of the downloaded APK files, under the APK names from the download step. A run that cannot read an APK records no digest and appears as unmatched.
- The suite, the `TAGS` selector, the mode (`full` or `deflake`), the retry count, the report link, the Testiny run ID, and the test counts. Both jobs take the Testiny run ID from `prepare_testiny_run.py`; deflake looks up the source run's Testiny run and omits the ID if lookup fails. Records from an older exporter have no Testiny run ID and read as none.
- The tests commit. For a deflake run, this is the restored test revision.
- A fingerprint of the deflake bundle this run wrote, and for a deflake run, the fingerprint of the bundle it used.

Test counts follow `total = passed + failed + skipped + missing`. A deflake run also needs `selected = total`. Counts that contradict each other are dropped and the entry shows no results. The recovered count, `passed on rerun`, comes from the merged results and not from the Allure summary. It counts only a test that failed in the first attempt and has a `passed` result in the last, as the merge step marks it. A test that was skipped or missing on the retry does not count. When the merged results are missing or unreadable, the count is unavailable and the entry omits it. A missing result, a run that executed no test, and an empty full run are gaps and never a pass.

Normal runs of the production workflow use two retries. A deflake run uses no retries unless the dispatch sets a count from 0 to 3. A test pins both defaults.

To write the record by hand from the QA step environment, run `make release-log/qa-export output=evidence.json`.

## How the reporter attributes a regression

The reporter reads the QA record of the run and checks it against the GitHub run: repository, run ID, attempt, and workflow. It does not require the tests commit to equal the run commit. It ignores artifacts of other attempts. It treats the record as data. It keeps the report link only when it equals `<RELEASE_LOG_REPORT_PAGES_URL>/runs/<run id>-<attempt>/`, with the run ID and attempt of the regression record itself. A link to another run, another host, or another path is dropped, and so is every link when the variable is unset or not an https URL. The entry then reads `report unavailable`, and the job summary has a note that says which case applied.

It then looks for the production build that made the tested APK. It lists the production runs from the 90 days before the regression and reads each attempt's build record. It needs exactly one build with the same APK file name and SHA-256. The digest proves the bytes are the same, so the version label never refuses a match; the label can differ from the release tag and its build number is not the version code. The word `latest` and the tests commit never identify the APK.

- One match attaches, even when the reporter could not read other production builds. The details say which builds it could not check.
- Zero matches, or several, read `Not attached to a build`. The reporter never picks one of several.
- A production build with no record counts as a problem only when its run had the context export job. Runs from before the exporter existed have no records and are ignored.

A regression that matches no build is still reported. It goes to the page for the APK's version label. When the APK has no readable label, it goes to one shared page for unmatched regressions. The entry has no `buildRunUrl` and no `commit`.

A deflake entry must trace back to a full run. The reporter reads the source run's record and compares two fingerprints: the one in the deflake record, and the one the source run wrote for its bundle. It also checks the tests commit, the suite, and the selector. It follows the chain of source runs until it reaches a full run. A fingerprint that differs, a bundle with no fingerprint, a source with no record, and a chain that repeats all fail the attribution. The entry then appears with `Deflake not verified` and without a build link. The deflake entry keeps its own results and retry count, and the `tests` field says `not a full regression`.

A manual run of another flavor writes no record. A separate job in `qa-android-prod-tests.yml`, `release-log-skip-marker`, handles a normal run. The job has no `needs`, runs when the run mode is not a deflake and the `flavor` input is not `production`, continues on error, and has read-only repository access. It runs `make release-log/qa-skip` and uploads a small marker artifact, `release-log-qa-skip-<run id>-<attempt>`, kept for 90 days. The marker holds only the repository, run ID, and attempt. Because the job starts first and needs nothing, a run that is cancelled or fails before the export step still has its marker. A deflake reuses the flavor of its source run, so the `flavor` input says nothing about it. The deflake job decides instead. Its export step reads the flavor from the source bundle, and when that flavor is not `production` it writes the same marker (`RELEASE_LOG_SKIP_OUTPUT`). A step after it uploads the marker under the same name. The job `release-log-skip-marker` never runs for a deflake, and the normal job never uploads a marker, so only one upload uses that name in a run. A test checks this for a normal and a deflake run, with a production and a non-production flavor. When the record of the collected attempt is missing and a marker is present, the reporter ends with no entry and no red run, and the collect step logs that the run is not a release run. The marker may come from any attempt up to the collected one, because "Re-run failed jobs" does not run the marker job again and the run's inputs do not change. Each marker must match its own attempt and come from an unexpired artifact. A marker of a later attempt does not count. A record always wins over a marker. A missing record with no marker is still missing evidence. The job condition also skips scheduled QA runs, and the reporter skips them again.

## The Confluence side

The rule lives in the Confluence automation settings. This repository documents none of it. The field table above is the contract between the reporter and the rule, so a change to a field name needs the same change in the rule. The rule's owner keeps the setup notes.

People edit the QA assessment and release captain sections of a page. The rule only appends below them. Do not rename or move a release page, because the rule finds it by its title and location.

## Set it up

Create the environment before the first run. If the workflow names an environment that does not exist, GitHub creates it with no branch limit.

1. Create the environment `release-log` and limit its deployment branches to `develop`.
2. Add two environment secrets from the webhook trigger card in the rule:
   - `RELEASE_LOG_WEBHOOK_URL`
   - `RELEASE_LOG_WEBHOOK_TOKEN`, sent as the `X-Automation-Webhook-Token` header.
3. Add the repository variable `RELEASE_LOG_PUBLICATION_ENABLED`. Set it to `false`.
4. Add the environment variable `RELEASE_LOG_REPORT_PAGES_URL` to `release-log`. Set it to the `html_url` of the GitHub Pages site of the repository that holds the QA reports, with no trailing path. Without it, no report link reaches the page.

The job runs only on the default branch, so a manual run from another branch does nothing.

The Confluence rule needs no change for the mark or the shorter `deploy` text. Change it only if it branches on the exact `result` word, because the field now starts with a mark.

Publication stays off until the variable is exactly `true`. While it is off, the workflow still builds each entry and shows it in the job summary. It sends nothing. Never paste the URL or token in a ticket, chat, or log.

## Run it by hand

Open the `Release log` workflow, choose `workflow_dispatch` on `develop`, and enter the run ID and attempt of a completed run. Tick `dry_run` to see the entry without sending it. The job summary shows the fields and the gap details.

To see the fields for a payload file on your machine, with no network call:

```sh
make release-log/publish payload=payload.json summary=/dev/stdout dry_run=1
```

The summary holds the fields, then the gap details.

## When something goes wrong

| Symptom | Meaning and action |
| --- | --- |
| The reporter run fails and the summary shows a `partial` entry | A successful build had no export. The entry was sent with the gap stated. Read the collect step. |
| The reporter run fails with "version cannot be established" | The run came from a tag push or a release, but it has no valid release context and its tag no longer points at the run's commit. Nothing was sent, and a rerun repeats the result. Add the entry to the page by hand. |
| The reporter run fails with an HTTP status | Confluence did not accept the request. Check the rule's audit log, then run the workflow again by hand. A replay can add a duplicate entry. |
| The reporter succeeds and the page has no entry | HTTP success means Confluence accepted the request. Read the rule's audit log. |
| A regression sits on the shared page for unmatched regressions | The tested APK matched no production build and had no readable version label. Read the details in the job summary. Move the entry by hand if the release is known. |
| A regression shows `Deflake not verified` | The deflake source did not verify. Read the details in the job summary. The deflake tests still ran. |
| A page starts with a later build | The first entry never arrived, so the rule created the page for the first event it received. A hand run of the earlier build appends below it. |
| A release has a second page with a number in its title | The rule did not find the existing page. Someone renamed or moved it, or another page has the same title. Move the entries to one page, restore the title, and tell the rule's owner. |

## Limits

- Two first entries for one new version within seconds can create a second page with a numbered title. Releases produce entries minutes or days apart.
- A branch cut before this change has no export steps. The reporter skips its runs and logs that there is nothing to report.
