#!/usr/bin/env bash
set -euo pipefail

# Set up runner, device, and app prerequisites for the shared Alpha Regression jobs.

usage() {
  echo "Usage: $0 {ensure-required-tools|resolve-flavor|download-apks|detect-target-devices|clear-allure-results-on-devices|install-apks-on-devices|fetch-runtime-secrets|build-test-apk|resolve-test-apk-path|resolve-test-services-apks}" >&2
  exit 2
}

ensure_required_tools() {
  command -v git >/dev/null 2>&1 || { echo "ERROR: git is required for private reporting"; exit 1; }
  command -v gh >/dev/null 2>&1 || { echo "ERROR: GitHub CLI (gh) is required for private reporting"; exit 1; }
  command -v adb >/dev/null 2>&1 || { echo "ERROR: adb not found"; exit 1; }
  command -v python3 >/dev/null 2>&1 || { echo "ERROR: python3 not found on this runner"; exit 1; }

  # Prefer the runner's preinstalled AWS CLI, but keep a self-contained
  # fallback so new runners do not need manual AWS tooling bootstrap.
  if command -v aws >/dev/null 2>&1; then
    aws --version
    return
  fi

  command -v curl >/dev/null 2>&1 || { echo "ERROR: curl not found"; exit 1; }
  command -v unzip >/dev/null 2>&1 || { echo "ERROR: unzip not found"; exit 1; }
  : "${RUNNER_TEMP:?RUNNER_TEMP not set}"

  echo "aws CLI not found. Installing AWS CLI v2 locally..."
  local aws_cli_version="2.34.1"
  local aws_cli_url="https://awscli.amazonaws.com/awscli-exe-linux-x86_64-${aws_cli_version}.zip"
  # Update this checksum when bumping aws_cli_version.
  local aws_cli_sha256="9307175fafe63cba37299f19bb82101662cea7cfa3d41797c460dc9ed560322d"
  local aws_root="${RUNNER_TEMP}/awscli"
  local zip_path="${RUNNER_TEMP}/awscliv2.zip"

  # Remove any previous partial install so checksum verification and PATH
  # export always refer to one known-good local copy.
  rm -rf "${aws_root}" "${zip_path}" "${RUNNER_TEMP}/aws"
  mkdir -p "${aws_root}"

  curl -fsSL -o "${zip_path}" "${aws_cli_url}"

  local actual_sha256
  if command -v sha256sum >/dev/null 2>&1; then
    actual_sha256="$(sha256sum "${zip_path}" | awk '{print $1}')"
  elif command -v shasum >/dev/null 2>&1; then
    actual_sha256="$(shasum -a 256 "${zip_path}" | awk '{print $1}')"
  else
    echo "ERROR: no SHA256 tool found (need sha256sum or shasum)" >&2
    rm -f "${zip_path}"
    exit 1
  fi

  if [[ "${actual_sha256}" != "${aws_cli_sha256}" ]]; then
    echo "ERROR: AWS CLI checksum verification failed" >&2
    rm -f "${zip_path}"
    exit 1
  fi

  unzip -oq "${zip_path}" -d "${RUNNER_TEMP}"
  rm -f "${zip_path}"

  "${RUNNER_TEMP}/aws/install" -i "${aws_root}" -b "${aws_root}/bin"
  echo "${aws_root}/bin" >> "${GITHUB_PATH}"
  export PATH="${aws_root}/bin:${PATH}"

  aws --version
}

resolve_flavor() {
  # The runner-owned JSON file is the single source of truth for flavor-to-S3
  # and package mapping, so repo changes are not required for runner updates.
  python3 scripts/qa/android-ui/resolve_flavor.py
  echo "Resolved flavor from runner config: '${FLAVOR_INPUT:-}'"
}

download_apks() {
  : "${S3_BUCKET:?ERROR: Missing secret AWS_S3_BUCKET}"
  : "${S3_FOLDER:?ERROR: S3_FOLDER missing}"
  : "${RUNNER_TEMP:?RUNNER_TEMP not set}"
  : "${GITHUB_ENV:?GITHUB_ENV not set}"
  : "${GITHUB_OUTPUT:?GITHUB_OUTPUT not set}"

  aws s3api list-objects-v2 \
    --bucket "${S3_BUCKET}" \
    --prefix "${S3_FOLDER}" \
    --query "Contents[?ends_with(Key, '.apk')].Key" \
    --output json > "${RUNNER_TEMP}/apk_keys.json"

  local apk_env_file="${RUNNER_TEMP}/apk_env.txt"
  # select_apks.py is the single owner of build selection rules so the shell
  # step only exports the resolved values and downloads the chosen APK(s).
  python3 scripts/qa/android-ui/select_apks.py > "${apk_env_file}"

  local new_s3_key=""
  local old_s3_key=""
  local new_apk_name=""
  local old_apk_name=""
  while IFS= read -r line || [[ -n "${line}" ]]; do
    [[ -z "${line}" ]] && continue
    if [[ "${line}" != *=* ]]; then
      echo "ERROR: Invalid output line from select_apks.py: ${line}"
      exit 1
    fi

    local key="${line%%=*}"
    local value="${line#*=}"
    case "${key}" in
      NEW_S3_KEY|OLD_S3_KEY|NEW_APK_NAME|OLD_APK_NAME|REAL_BUILD_NUMBER|OLD_BUILD_NUMBER)
        printf '%s=%s\n' "${key}" "${value}" >> "$GITHUB_ENV"
        printf '%s=%s\n' "${key}" "${value}" >> "$GITHUB_OUTPUT"
        ;;
      *)
        echo "ERROR: Unexpected key from select_apks.py: ${key}"
        exit 1
        ;;
    esac

    case "${key}" in
      NEW_S3_KEY)
        new_s3_key="${value}"
        ;;
      OLD_S3_KEY)
        old_s3_key="${value}"
        ;;
      NEW_APK_NAME)
        new_apk_name="${value}"
        ;;
      OLD_APK_NAME)
        old_apk_name="${value}"
        ;;
    esac
  done < "${apk_env_file}"

  if [[ -z "${new_s3_key}" ]]; then
    echo "ERROR: Missing NEW_S3_KEY from select_apks.py output"
    exit 1
  fi

  local new_apk_path="${RUNNER_TEMP}/Wire.apk"
  echo "NEW_APK_PATH=${new_apk_path}" >> "$GITHUB_ENV"
  aws s3 cp "s3://${S3_BUCKET}/${new_s3_key}" "${new_apk_path}" --only-show-errors
  test -s "${new_apk_path}"

  if [[ "${IS_UPGRADE:-}" == "true" ]]; then
    echo "OLD_APK_NAME=${old_apk_name}"
    echo "NEW_APK_NAME=${new_apk_name}"

    if [[ -z "${old_s3_key}" ]]; then
      echo "ERROR: Missing OLD_S3_KEY for upgrade flow"
      exit 1
    fi
    local old_apk_path="${RUNNER_TEMP}/Wire.old.apk"
    echo "OLD_APK_PATH=${old_apk_path}" >> "$GITHUB_ENV"
    aws s3 cp "s3://${S3_BUCKET}/${old_s3_key}" "${old_apk_path}" --only-show-errors
    test -s "${old_apk_path}"
  fi
}

detect_target_devices() {
  : "${GITHUB_ENV:?GITHUB_ENV not set}"

  local device_lines
  device_lines="$(adb devices | awk 'NR>1 && $2=="device"{print $1}')"
  if [[ -z "${device_lines}" ]]; then
    echo "ERROR: No online Android devices found."
    exit 1
  fi

  local target="${TARGET_DEVICE_ID:-}"
  local target_group="${TARGET_DEVICE_GROUP:-}"
  local eligible_device_lines="${device_lines}"
  if [[ -n "${target_group}" ]]; then
    local grouped_device_list
    grouped_device_list="$(
      DEVICE_GROUP="${target_group}" \
        DEVICE_GROUPS_JSON="${DEVICE_GROUPS_JSON:-}" \
        ONLINE_DEVICE_IDS="${device_lines}" \
        python3 scripts/qa/android-ui/resolve_device_group.py
    )"
    eligible_device_lines="$(tr ' ' '\n' <<< "${grouped_device_list}")"
    echo "Using configured device group '${target_group}': ${grouped_device_list}"
  fi

  local device_list
  if [[ -n "${target}" ]]; then
    # Explicit targets remain constrained to the requested group. This keeps a
    # manual run from borrowing a phone locked by another device group.
    if ! printf '%s\n' "${eligible_device_lines}" | grep -qx "${target}"; then
      echo "ERROR: androidDeviceId '${target}' is not online in device group '${target_group:-all-online-devices}'."
      exit 1
    fi
    device_list="$target"
  elif [[ -n "${RESOLVED_TESTCASE_ID:-}" ]]; then
    # Keep single-testcase runs on one phone. Prefer the newest Android SDK so
    # a minSdk-tagged test is not pinned to an older phone before routing starts.
    local newest_sdk=0 serial sdk
    while IFS= read -r serial; do
      # adb must not consume the remaining serials from this loop's input.
      sdk="$(adb -s "${serial}" shell getprop ro.build.version.sdk < /dev/null | tr -d '\r\n')"
      [[ "${sdk}" =~ ^[0-9]+$ ]] || { echo "ERROR: Cannot read Android SDK for ${serial}."; exit 1; }
      if (( sdk > newest_sdk )); then
        newest_sdk="${sdk}"
        device_list="${serial}"
      fi
    done <<< "${eligible_device_lines}"
    echo "Single-testcase mode (${RESOLVED_TESTCASE_ID}): selected device ${device_list}"
  else
    device_list="$(printf '%s\n' "${eligible_device_lines}" | xargs)"
  fi

  local device_count
  device_count="$(wc -w <<<"${device_list}" | tr -d ' ')"

  echo "DEVICE_LIST=${device_list}" >> "$GITHUB_ENV"
  echo "DEVICE_COUNT=${device_count}" >> "$GITHUB_ENV"
  echo "Using ${device_count} device(s)"
}

clear_allure_results_on_devices() {
  : "${DEVICE_LIST:?DEVICE_LIST missing}"

  read -ra DEVICES <<< "${DEVICE_LIST}"
  for serial in "${DEVICES[@]}"; do
    adb -s "${serial}" wait-for-device
    # Clear stale device-side Allure files before the workflow reaches any later setup step that might fail.
    adb -s "${serial}" shell "rm -rf '/sdcard/googletest/test_outputfiles/allure-results' && mkdir -p '/sdcard/googletest/test_outputfiles/allure-results'" >/dev/null 2>&1 || true
  done
}

install_apks_on_devices() {
  : "${DEVICE_LIST:?DEVICE_LIST missing}"
  : "${APP_ID:?APP_ID missing}"
  : "${NEW_APK_PATH:?NEW_APK_PATH missing}"
  : "${GITHUB_ENV:?GITHUB_ENV not set}"

  # Cleanup must include phones excluded from the ready-only execution list.
  echo "DEVICE_SETUP_ALL=${DEVICE_LIST}" >> "$GITHUB_ENV"

  # Export stable device paths so upgrade tests can install the new APK during
  # the in-test upgrade step. CI also keeps the old APK available for setup.
  local new_apk_device_path="/data/local/tmp/Wire.new.apk"
  local old_apk_device_path="/data/local/tmp/Wire.old.apk"
  echo "NEW_APK_DEVICE_PATH=${new_apk_device_path}" >> "$GITHUB_ENV"
  echo "OLD_APK_DEVICE_PATH=${old_apk_device_path}" >> "$GITHUB_ENV"

  local packages_to_uninstall="${PACKAGES_TO_UNINSTALL:-}"
  read -ra PACKAGES <<< "${packages_to_uninstall}"

  # Background subshell keeps errexit active; conditional function calls would disable it.
  local ready_devices="" ready_count=0 failed_count=0 failed_models=""
  read -ra DEVICES <<< "${DEVICE_LIST}"
  for serial in "${DEVICES[@]}"; do
    (
      set -euo pipefail
      local adb_cmd="adb -s ${serial}"
      ${adb_cmd} wait-for-device

      local installed
      installed="$(${adb_cmd} shell pm list packages | tr -d '\r' || true)"
      # Remove every flavor variant the runner config says can conflict so the
      # device starts from one predictable app installation state.
      for pkg in "${PACKAGES[@]-}"; do
        if [[ -n "${pkg}" ]] && grep -Fxq "package:${pkg}" <<< "${installed}"; then
          ${adb_cmd} uninstall "${pkg}" || true
        fi
      done

      if [[ "${IS_UPGRADE:-}" == "true" ]]; then
        : "${OLD_APK_PATH:?OLD_APK_PATH missing for upgrade}"
        # Keep both APK files available on the device for the in-test upgrade
        # flow. Remove stale copies first so retries do not reuse an older file.
        ${adb_cmd} shell rm -f "${new_apk_device_path}" "${old_apk_device_path}" || true
        ${adb_cmd} push "${OLD_APK_PATH}" "${old_apk_device_path}" >/dev/null
        ${adb_cmd} push "${NEW_APK_PATH}" "${new_apk_device_path}" >/dev/null
      fi
      # Always install the selected new APK during general setup. The upgrade
      # phase explicitly reinstalls the old device-side APK before instrumentation.
      python3 scripts/qa/android-ui/install_apk_xiaomi.py "${serial}" "${APP_ID}" install -r "${NEW_APK_PATH}"

      if ! ${adb_cmd} shell pm list packages | tr -d '\r' | grep -Fx "package:${APP_ID}" >/dev/null; then
        echo "ERROR: '${APP_ID}' not installed on ${serial}."
        exit 1
      fi
      # shellcheck disable=SC2153 # resolve-test-apk-path exports TEST_APP_ID and TEST_APK_PATH through GITHUB_ENV.
      python3 scripts/qa/android-ui/install_apk_xiaomi.py "${serial}" "${TEST_APP_ID}" install -r -t "${TEST_APK_PATH}"
      local packages
      packages="$(${adb_cmd} shell pm list packages | tr -d '\r')"
      if ! grep -Fxq "package:androidx.test.services" <<< "${packages}"; then
        ${adb_cmd} install -r -t "${TEST_SERVICES_APK_PATH}"
      fi
      if [[ -n "${ORCHESTRATOR_APK_PATH:-}" ]]; then
        ${adb_cmd} install -r -t "${ORCHESTRATOR_APK_PATH}" || true
      fi
    ) &
    local setup_pid=$!
    if wait "${setup_pid}"; then
      ready_devices="${ready_devices:+${ready_devices} }${serial}"
      ready_count=$((ready_count + 1))
    else
      failed_count=$((failed_count + 1))
      local model
      model="$(adb -s "${serial}" shell getprop ro.product.model 2>/dev/null | tr -d '\r\n' || true)"
      model="${model:-Unknown device}"
      failed_models="${failed_models:+${failed_models}, }${model}"
      echo "::warning::Device ${serial} failed installation and will receive no tests. See installation output above."
    fi
  done
  {
    echo "DEVICE_LIST=${ready_devices}"
    echo "DEVICE_COUNT=${ready_count}"
    echo "DEVICE_SETUP_FAILURES=${failed_count}"
    echo "DEVICE_SETUP_TOTAL=${#DEVICES[@]}"
    echo "DEVICE_SETUP_EXCLUDED=${failed_models}"
  } >> "$GITHUB_ENV"
  if (( ready_count == 0 )); then
    echo "ERROR: No devices completed installation."
    exit 1
  fi
}

fetch_runtime_secrets() {
  if [[ -z "${OP_SERVICE_ACCOUNT_TOKEN:-}" ]]; then
    echo "ERROR: Missing OP_SERVICE_ACCOUNT_TOKEN secret"
    exit 1
  fi

  : "${RUNNER_TEMP:?RUNNER_TEMP not set}"
  : "${GITHUB_ENV:?GITHUB_ENV not set}"

  echo "::add-mask::${OP_SERVICE_ACCOUNT_TOKEN}"

  chmod +x ./gradlew

  local secrets_json_path="${RUNNER_TEMP}/secrets.json"
  export SECRETS_JSON_PATH="${secrets_json_path}"
  echo "SECRETS_JSON_PATH=${secrets_json_path}" >> "$GITHUB_ENV"

  # Keep secrets outside the repo checkout and symlink them in only for the
  # test run, so cleanup can remove one runtime file without touching source.
  python3 scripts/qa/android-ui/fetch_secrets_json.py

  test -s "${secrets_json_path}"
  chmod 600 "${secrets_json_path}"

  rm -f "secrets.json" || true
  ln -s "${secrets_json_path}" "secrets.json"
  chmod 600 "secrets.json" || true

  mkdir -p .git/info
  grep -qxF "secrets.json" .git/info/exclude 2>/dev/null || echo "secrets.json" >> .git/info/exclude
}

build_test_apk() {
  # Build the androidTest APK once on the runner, then reuse that same artifact
  # across all selected devices and retry attempts.
  ./gradlew :tests:testsCore:assembleDebugAndroidTest --no-daemon --no-configuration-cache
}

resolve_test_apk_path() {
  : "${GITHUB_ENV:?GITHUB_ENV not set}"

  # The assemble task writes exactly one debug androidTest APK; export it once
  # so downstream execution steps do not rediscover the file independently.
  # Without a match the glob stays literal and the -f check below fails.
  local test_apks=(tests/testsCore/build/outputs/apk/androidTest/debug/*.apk)
  local test_apk_path="${test_apks[0]}"
  if [[ -z "${test_apk_path}" || ! -f "${test_apk_path}" ]]; then
    echo "ERROR: Could not find built androidTest APK under tests/testsCore/build/outputs/apk/androidTest/debug/"
    exit 1
  fi

  local test_apk_metadata_path test_app_id
  test_apk_metadata_path="$(dirname "${test_apk_path}")/output-metadata.json"
  if [[ ! -f "${test_apk_metadata_path}" ]]; then
    echo "ERROR: Could not find test APK metadata at ${test_apk_metadata_path}"
    exit 1
  fi
  test_app_id="$(python3 -c 'import json, sys; print(json.load(open(sys.argv[1], encoding="utf-8"))["applicationId"])' "${test_apk_metadata_path}")"
  if [[ -z "${test_app_id}" ]]; then
    echo "ERROR: Test APK metadata has an empty applicationId"
    exit 1
  fi

  echo "TEST_APK_PATH=${test_apk_path}" >> "$GITHUB_ENV"
  echo "TEST_APP_ID=${test_app_id}" >> "$GITHUB_ENV"
}

# Resolve newest cached artifacts so Test Services/Orchestrator can be installed without rebuilding.
resolve_test_services_apks() {
  : "${GITHUB_ENV:?GITHUB_ENV not set}"

  roots=()
  [[ -n "${GRADLE_USER_HOME:-}" && -d "${GRADLE_USER_HOME}" ]] && roots+=("${GRADLE_USER_HOME}")
  [[ -d "${HOME}/.gradle" ]] && roots+=("${HOME}/.gradle")

  if [[ ${#roots[@]} -eq 0 ]]; then
    echo "ERROR: Could not find any Gradle cache directory (no GRADLE_USER_HOME and no ~/.gradle)."
    exit 1
  fi

  find_newest() {
    local pattern="$1"
    shift
    local newest=""
    local candidates=()

    # Search every known Gradle cache root because self-hosted runners may use
    # either GRADLE_USER_HOME or the default ~/.gradle layout.
    for r in "$@"; do
      while IFS= read -r -d '' f; do
        candidates+=("$f")
      done < <(find "$r" -type f -name "$pattern" -print0 2>/dev/null || true)
    done

    if [[ ${#candidates[@]} -gt 0 ]]; then
      # shellcheck disable=SC2012 # ls -t sorts the paths found above by mtime; find has no portable equivalent.
      newest="$(ls -t "${candidates[@]}" 2>/dev/null | head -n 1 || true)"
    fi

    echo "$newest"
  }

  local test_services_apk
  local orchestrator_apk
  test_services_apk="$(find_newest "*test-services*.apk" "${roots[@]}")"
  orchestrator_apk="$(find_newest "*orchestrator*.apk" "${roots[@]}")"

  read_version_from_catalog() {
    local key="$1"
    awk -F'"' -v wanted="${key}" '$1 ~ ("^" wanted " *= *$") { print $2; exit }' gradle/libs.versions.toml
  }

  download_from_google_maven() {
    local group_path="$1"
    local artifact="$2"
    local version="$3"
    local out_dir="${RUNNER_TEMP:-/tmp}/androidx-test-apks"
    local out_path="${out_dir}/${artifact}-${version}.apk"

    mkdir -p "${out_dir}"
    # Download the published APK directly instead of invoking Gradle again;
    # this keeps the workflow self-contained on a cold runner.
    curl -fsSL \
      -o "${out_path}" \
      "https://dl.google.com/dl/android/maven2/${group_path}/${artifact}/${version}/${artifact}-${version}.apk"
    echo "${out_path}"
  }

  # On a clean/self-hosted runner, these APK artifacts may not exist in cache yet.
  # If cache lookup misses, download them directly from the official Google Maven repository.
  if [[ -z "${test_services_apk}" || ! -f "${test_services_apk}" ]]; then
    local test_services_version
    test_services_version="$(read_version_from_catalog "androidx-test-services")"
    if [[ -n "${test_services_version}" ]]; then
      test_services_apk="$(download_from_google_maven "androidx/test/services" "test-services" "${test_services_version}")"
    fi
  fi

  if [[ -z "${orchestrator_apk}" || ! -f "${orchestrator_apk}" ]]; then
    local orchestrator_version
    orchestrator_version="$(read_version_from_catalog "androidx-test-orchestrator")"
    if [[ -n "${orchestrator_version}" ]]; then
      orchestrator_apk="$(download_from_google_maven "androidx/test" "orchestrator" "${orchestrator_version}")"
    fi
  fi

  if [[ -z "${test_services_apk}" || ! -f "${test_services_apk}" ]]; then
    echo "ERROR: Could not locate or download AndroidX Test Services APK."
    echo "This APK is required for Allure TestStorage (content://androidx.test.services.storage...)."
    printf 'Searched cache roots:\n' >&2
    printf '  - %s\n' "${roots[@]}" >&2
    exit 1
  fi

  echo "TEST_SERVICES_APK_PATH=${test_services_apk}" >> "$GITHUB_ENV"
  if [[ -n "${orchestrator_apk}" && -f "${orchestrator_apk}" ]]; then
    echo "ORCHESTRATOR_APK_PATH=${orchestrator_apk}" >> "$GITHUB_ENV"
  fi
}

case "${1:-}" in
  ensure-required-tools)
    ensure_required_tools
    ;;
  resolve-flavor)
    resolve_flavor
    ;;
  download-apks)
    download_apks
    ;;
  detect-target-devices)
    detect_target_devices
    ;;
  clear-allure-results-on-devices)
    clear_allure_results_on_devices
    ;;
  install-apks-on-devices)
    install_apks_on_devices
    ;;
  fetch-runtime-secrets)
    fetch_runtime_secrets
    ;;
  build-test-apk)
    build_test_apk
    ;;
  resolve-test-apk-path)
    resolve_test_apk_path
    ;;
  resolve-test-services-apks)
    resolve_test_services_apks
    ;;
  *)
    usage
    ;;
esac
