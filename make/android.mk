# Get user id for sample work profile
WORK_PROFILE = $(shell adb shell pm list users | grep "Managed Profile")
WORK_PROFILE_ID = $(shell echo "$(WORK_PROFILE)" | awk -F'[:{}]' '{print $$2}')

.PHONY: lint style unit-tests unit-tests/build-logic unit-tests/source ui-tests ui-tests/connected
.PHONY: build-dev build-prod-apk build-prod-bundle build-prod
.PHONY: compose-stability screenshots-verify screenshots-update baseline-profile

lint:
	$(GRADLE) lint --no-daemon --no-configuration-cache -Pskip.aboutlibraries=true

# After a rule changes in detekt-rules/ or kalium/detekt-rules/ (including a Kalium bump),
# run ./gradlew --stop first. A running Gradle daemon keeps the rule classes it already loaded.
style:
	$(GRADLE) detektAll

unit-tests: unit-tests/build-logic unit-tests/source

unit-tests/build-logic:
	$(GRADLE) -p buildSrc test
	$(GRADLE) -p build-logic :plugins:test

unit-tests/source:
	$(GRADLE) testCoverage

# Runs on a Gradle Managed Device. Extra Gradle arguments go in UI_TEST_GRADLE_ARGS,
# for example -Pandroid.experimental.androidTest.numManagedDeviceShards=3.
ui-tests:
	$(GRADLE) :app:pixel6Api31DevDebugAndroidTest $(UI_TEST_GRADLE_ARGS)

# Runs on the connected device or emulator instead.
ui-tests/connected:
	$(GRADLE) runAcceptanceTests

build-dev:
	$(GRADLE) assembleDevDebug

build-prod-apk:
	$(GRADLE) assembleProdRelease

build-prod-bundle:
	$(GRADLE) bundleProdRelease

build-prod: build-prod-apk build-prod-bundle

compose-stability:
	$(GRADLE) compileApp :app:devDebugStabilityCheck debugStabilityCheck --no-daemon --no-configuration-cache -Pskip.aboutlibraries=true

screenshots-verify:
	$(GRADLE) validateAlphaDebugScreenshotTest

screenshots-update:
	$(GRADLE) updateAlphaDebugScreenshotTest

baseline-profile:
	$(GRADLE) :app:generateProdCompatreleaseBaselineProfile \
		-Pandroid.testInstrumentationRunnerArguments.class=com.wire.benchmark.BaselineGenerator \
		-Pandroid.testInstrumentationRunnerArguments.BACKEND_NAME="$${BACKEND_NAME:-STAGING}" \
		-Pandroid.testInstrumentationRunnerArguments.TARGET_PACKAGE="$${TARGET_PACKAGE:-com.wire}" \
		--no-daemon \
		--no-configuration-cache
