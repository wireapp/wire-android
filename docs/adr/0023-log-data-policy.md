# 23. Log data policy

Date: 2026-11-25

Revised 2026-12-29: the app chooses the log setting of its builds.

## Status

Accepted

## Context

What a log may contain was never written down. Kalium writes most of the logs and owns the shared logger, so it records the policy in [ADR 0020](https://github.com/wireapp/kalium/blob/develop/docs/adr/0020-log-data-policy.md). It sets the rules for credentials, IDs, hosts and domains, URL paths and query values, exception messages and content. Hosts, domains and URL paths are logged in clear. Only IDs, credentials and content are hidden.

The app adds its own log writers and decides where logs go. It needs to say which sinks exist, who owns each one, and how they follow the policy.

## Decision

The app follows Kalium's [log data policy](https://github.com/wireapp/kalium/blob/develop/docs/adr/0020-log-data-policy.md). A change to the table goes through the Kalium ADR. The app chooses the logger setting of each build at compile time.

App code logs through `AppLogger`, which feeds the same writers as Kalium's `CoreLogger`. `logging_enabled` in `default.json` sets whether logging is on by default.

These are the sinks:

| Sink | What it is | When it runs | Owner |
| --- | --- | --- | --- |
| Logcat | `platformLogWriter()` | Always. Warn and above, or verbose when logging is on. | App (`WireApplication`) |
| Rolling log files | `LogFileWriterImpl` writes `wire_logs.log` and its rolls to `cacheDir/logs` | When logging is on | App (`util/logging`) |
| Support ZIP | `CompressedLogsArchiveCreator` zips the logs directory, and `LogShareLauncher` shares it | When the user shares logs or reports a bug | App (`util/logging/LogSharing.kt`) |
| Remote diagnostics | A third-party service, see the README | Never in Prod and F-Droid builds | App (`src/private`, `src/public`) |

Every log writer receives the same text. Kalium's logger applies the rules for UUIDs and local paths before the writers, with the setting of the build. The code that logs applies the other rules. A sink does not sanitize on its own.

[ADR 0015](0015-migrate-legacy-diagnostic-logs.md) still applies to retained log files: direct file logging, the legacy snapshot and the single ZIP export.

## Consequences

Reviews and lint rules for app code point at one table in Kalium. The sink list shows where a leak ends up and who to ask.

The session tag follows the setting of the build, like the message.

Logs already on devices and in support bundles, written before the policy, are not rewritten. Whether to change how retained logs and exports work is a later decision. ADR 0015 stays in force until then.
