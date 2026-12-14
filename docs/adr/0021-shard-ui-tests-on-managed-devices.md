# 21. Shard UI tests on Gradle Managed Devices

Date: 2026-12-01

## Status

Accepted

## Context

The `UI Tests / ui-tests (31)` job runs `app/src/androidTest` on every PR, merge-queue run, develop push, and release build. It runs on a `warp-ubuntu-2404-x64-8x` runner with nested virtualization. It is the longest job in the PR checks.

The job time grew with the suite. The runner did not get slower:

| Run | Tests | Test phase |
|---|---|---|
| 2026-10-09 | 71 | 3.1 min |
| 2026-11-30 | 230 | 12.0 min |

The median job time went from 13.3 min to 22.9 min. #5605 moved the APK build out of the emulator step, but the job total did not change.

The job ran one emulator with 2 cores, on a runner with 8 vCPUs, so the tests ran one at a time. Each test already runs in its own process through AndroidX Test Orchestrator with `clearPackageData=true`, so tests do not share app state.

We looked at three other ways to run tests in parallel:

- Start several emulators with `reactivecircus/android-emulator-runner`. `connectedDevDebugAndroidTest` runs the full suite on each connected device. A split needs one Gradle run per device, and concurrent runs in one project directory compete for Gradle locks. Calling `adb shell am instrument` directly loses the JUnit XML and HTML reports.
- Run one shard per runner in a job matrix. Each shard repeats about 9 min of checkout, cache restore, and build, so the total Warp minutes go up.
- Use Marathon or Flank. Both add a tool and a config file. Gradle Managed Devices does the same job inside the Android Gradle Plugin.

The Firebase Test Lab plugin for managed devices (`com.google.firebase.testlab`) runs tests on remote devices. It uploads the APKs to Google, so we did not consider it.

## Decision

Run the UI tests on a local Gradle Managed Device with three shards, on the same runner.

- `app/build.gradle.kts` declares one managed device, `pixel6Api31`. It is a Pixel 6 on API 31 with the `aosp-atd` image. Gradle starts one emulator per device per shard, so one device with three shards starts three emulators.
- `make ui-tests` runs `:app:pixel6Api31DevDebugAndroidTest`. CI passes `-Pandroid.experimental.androidTest.numManagedDeviceShards` and `-Pandroid.testoptions.manageddevices.emulator.gpu=swiftshader_indirect`.
- `gradle-run-ui-tests.yml` takes a `shards` input. The default is 3. A `workflow_dispatch` trigger lets us try other shard counts.
- The emulator stays pinned to build `16428233`, because 37.2.13 disconnects during instrumentation tests. The job installs the emulator with `sdkmanager` and then unzips the pinned build over it. Gradle Managed Devices needs the `emulator/package.xml` that `sdkmanager` writes. The job fails if a different emulator build is installed.
- The job caches `~/.android/avd/gradle-managed` and the API 31 `aosp_atd` system image. The cache key includes the emulator build and the Android Gradle Plugin version.
- `runAcceptanceTests` still runs `:app:connectedDevDebugAndroidTest`, because the Jenkins scripts `AR-builder.groovy` and `docker-agent/builder.sh` call it. `make ui-tests/connected` runs it.
- Results go to `app/build/outputs/androidTest-results/managedDevice/debug/flavors/dev/pixel6Api31/`, with one JUnit XML file per shard. The artifact names `ui-test-diagnostics-31-<suffix>` and `integration-tests-android_<sha>-<suffix>` do not change.

The change meets its goal when the median UI test job time is 14 min or less over 20 develop push runs, with no more failures than in the 20 runs before.

## Consequences

- A local three-shard run passed all 225 testcases, with the same names as the CI run on develop at 2026-11-30. The shards took 195 s, 157 s, and 220 s.
- More tests add less job time, because each shard runs about a third of the suite.
- Three emulators use more memory than one. The 8x runner has 32 GB. If memory runs out, lower the shard count.
- The shard property has `experimental` in its name. An Android Gradle Plugin upgrade can change or drop it. Check it at each upgrade.
- Sharding splits by test, not by class. `MessageOptionsKeyboardTest` has 104 parameterized tests, and the shards share them.
- The test reports moved. The zip now holds `acceptanceTests/flavors/dev/pixel6Api31/` and `acceptanceTests/flavors/dev/allDevices/`. A code search of the wireapp organization found nothing that reads the old layout.
- Local runs need no connected device. `make ui-tests` starts its own emulator. On Apple silicon it uses the `arm64-v8a` image.
- The per-test Orchestrator restart still adds about 1.8 s per test. Reducing it is separate work.
