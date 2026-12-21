# 22. Test at the lowest level that catches the failure

Date: 2026-12-02

## Status

Proposed

## Context

No tracked document says at which level a test belongs. `CONTRIBUTING.md` asks contributors to "add the necessary tests", and the PR template has one checkbox for automated tests. As a result, Compose UI tests go to `app/src/androidTest` by default, and that folder runs on emulators in every PR.

On develop at `baeab4d678` (2026-12-09) the app repository had these tests:

| Level | Location | Tests |
|---|---|---|
| JVM unit | `src/test` and `commonTest` in each module | 3,326 `@Test` methods, parameterized tests not expanded. 162 of them run on Robolectric. |
| Screenshot | `app/src/screenshotTest` | 1 preview. It does not run on PRs. |
| Emulator UI | `app/src/androidTest` | 228 by our count, from 138 `@Test` methods in 29 classes. The CI run at this commit reported 229 and skipped 5: the 4 `DateTimeUtilTest` benchmarks, which run only with an opt-in argument, and 1 in `WireActivityTest`. |
| End to end | `tests/testsCore` | 350 `@Test` methods, run in QA workflows. 9 of them have the `criticalFlow` category, and 335 have the `regression` category that the nightly QA run selects. |

The emulator suite grew from 65 executed tests on 2026-10-09 to 224 on 2026-11-30, counted like the 228 above, without the ignored test. The CI log reports 71 and 230 for the same two runs, and we do not know the cause of the difference. The test phase grew from 3.1 min to 12.0 min. ADR 0021 split the suite across three emulators, and the median job time on develop is now about 14.5 min (26 runs, 2026-12-02 to 2026-12-09). Sharding makes the suite finish sooner. It does not reduce the number of tests that need an emulator.

We read the 29 emulator test classes and sorted the 228 tests by what they call:

| Verdict | Tests | Needs an emulator |
|---|---|---|
| Uses only Compose test APIs | 67 | No |
| Needs a small change, such as `ApplicationProvider` in place of `InstrumentationRegistry` | 26 | No |
| The device-free cases of three classes that also have device cases | 111 | No |
| Input sent through `Instrumentation`, `UiAutomation`, or `UiDevice` | 16 | Yes |
| Android Keystore, the real `WireActivity`, activity tasks, or an ART benchmark | 8 | Yes |

A prototype then ran the device-free tests on Robolectric at `35fd57cd00`, with only the setup changes listed under Consequences. That commit does not have `MessageWritingDelayLayoutTest`, so 200 tests ran. 17 of them failed:

- `ReplyHighlightComposeTest`, 8 tests. Drawn values differ, for example an alpha of `0.0` where the test expects `0.6`. Native graphics mode does not change the result.
- `MessageComposerMentionUndoTest`, 1 test. Ctrl+Z sent through `performKeyInput` types a `z`.
- `MessageOptionsKeyboardTest`, 8 tests. The recreation and cancel scenarios time out.

In `PendingConnectionsUiTest`, 4 tests also fail on Robolectric, where they save a screenshot to `cacheDir`. No check reads that file, so deleting the block keeps every check. The other focus and dialog tests passed.

The prototype changed no test bodies. Of the 26 tests sorted as needing a small change, only these 4 failed. The other 22 passed, including the classes that read the context through `InstrumentationRegistry`, so the swap to `ApplicationProvider` is optional. In total, 179 tests passed with only the setup changes, 21 need a fix, and the 4 `MessageWritingDelayLayoutTest` tests have no run.

`MessageOptionsKeyboardTest` alone runs 104 tests. Its parameters, `bubbles` and `own`, run each of its 26 cases four times. `bubbles` switches the message layout. `own` switches the message sender in every case and changes the assertions in one. Three cases send key events through `sendKeyDownUpSync`, so 12 of the 104 tests need the emulator. In the prototype, 84 passed on Robolectric in 21 s. On the emulator, the 104 tests take 188 s of test-body time.

An emulator test costs about 4.2 s, and about 2.8 s of that is outside the test body. Most of the overhead is the AndroidX Test Orchestrator, which restarts the app process and clears the package data for every test. The figures come from the CI run at `baeab4d678`: the three shards took 952 s for 229 tests, and the test bodies took 307 s.

Compose tests can run on the JVM. `createComposeRule()` starts a `ComponentActivity`, and Robolectric provides the Android framework for it. Robolectric 4.16.1 is already in `testImplementation` and runs through the JUnit Vintage engine. The Compose test library, `compose-ui-test-junit4`, is only in `androidTestImplementation` (`app/build.gradle.kts`).

Android's [Testing strategies](https://developer.android.com/training/testing/fundamentals/strategies) page says to "consider the lowest layer of the pyramid that can give the team the right level of feedback". The page also says that teams do not need to follow its guidelines strictly. [What to test](https://developer.android.com/training/testing/fundamentals/what-to-test) lists what each level is for.

## Decision

Put each test at the lowest level that can fail for the reason the test exists.

| What you test | Level | Location |
|---|---|---|
| Logic, ViewModels, mappers, and use cases | JVM unit test with fakes | `src/test` |
| A composable or screen: state, text, clicks, and semantics | Compose test on Robolectric | `src/test` |
| How a composable looks across themes, font scales, or locales | Compose Preview Screenshot Testing | `src/screenshotTest` |
| Behavior that needs a real device | Emulator test | `src/androidTest` |
| Critical flows against a backend, as the smoke set | End-to-end test, `criticalFlow` category | `tests/testsCore` |

Write an emulator test only when the test needs one of these:

- System UI, windowing, notifications, or runtime permissions
- `WebView`, media playback, the camera, or other hardware
- A real input method, or input sent through `Instrumentation`, `UiAutomation`, or `UiDevice`. Compose `performKeyInput` does not count.
- Window focus across windows
- An accessibility service
- The Android Keystore
- The real `WireActivity`, navigation across screens with it, or activity tasks and processes
- Exact pixels, sizes, or font metrics, because Robolectric renders with host graphics. Prefer a screenshot test when one fits.
- A benchmark that measures the Android runtime on a device

A PR that adds a test to `src/androidTest` says which item applies.

An existing test moves to Robolectric unchanged where it can. If it fails there, fix it without changing what it checks, or keep it on the emulator with its reason.

Parameterize an emulator test only on a parameter that changes the behavior under test. Cover other combinations with a JVM test.

This ADR amends ADR 0003 for Compose tests on Robolectric. They use JUnit 4 runners: `RobolectricTestRunner`, or `ParameterizedRobolectricTestRunner` for a parameterized class. JUnit 4 `Parameterized` does not start Robolectric, so the test fails with `Build.FINGERPRINT` set to null. ADR 0003 still applies to other JVM tests.

## Consequences

- `app/build.gradle.kts` adds `compose-ui-test-junit4` to `testImplementation`. Each Compose test class on Robolectric sets one of the two runners above and `@Config(application = Application::class)`, so the test does not start `WireApplication`. Tests that stay in `src/androidTest` also use `WireTestTheme`, and `src/androidTest` cannot read `src/test`. So `WireTestTheme`, `OtherUserStubs`, and `waitUntilExists` move to a location both source sets can read, such as a shared test source folder or test fixtures.
- `createComposeRule()` needs the `ComponentActivity` entry from `ui-test-manifest`, which is a `debugImplementation` dependency. The prototype showed that the `devDebug` unit tests include it.
- The existing emulator tests move in steps. A pilot moves `HeadingSemanticsTest`, which passes unchanged, and `ReplyHighlightComposeTest`, which fails unchanged, and compares run times on Robolectric and on the emulator. The second class shows what a fix costs. `MessageOptionsKeyboardTest` moves last, because it has most of the focus and dialog assertions.
- Up to 204 tests leave the emulator, and 24 stay. CI skips 4 of the 24. At about 4.2 s per test, 204 tests are about 14 min of emulator time. The job ends when its slowest shard ends, so the job gets about 4.8 min shorter only if the moved tests leave the three shards evenly. Both numbers are estimates. The unit-test job runs in parallel with the UI job, and the pilot measures its added Robolectric time.
- Robolectric renders with host graphics, so pixels and font metrics can differ from a device. A test that checks exact sizes or rendering stays on the emulator or becomes a screenshot test.
- Screenshot tests do not run on PRs today. `generate-screenshots.yml` runs only on manual dispatch. The standalone `com.android.compose.screenshot` plugin that the app uses is no longer maintained, and Google recommends AGP test suites from AGP 9.5. The screenshot level needs both changes before it can hold more than a few tests.
- Reviewers check the level of each new test. The PR template gets one line that links this ADR.
- The end-to-end suite stays outside PR checks, and this ADR does not change it. Its 9 `criticalFlow` tests are the top level of the pyramid. The nightly QA run selects the 335 tests with the `regression` category.
- Two other ways to cut emulator time stay open as separate work. One reduces the per-test overhead, about 2.8 s for each test, or about 10.8 min per run. The other runs `MessageOptionsKeyboardTest` with fewer parameter combinations.
