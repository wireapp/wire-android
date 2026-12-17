# Wire Android detekt rules

Detekt rules that only apply to wire-android. Gradle builds them from source as an included build, and
`quality.gradle.kts` loads them with `detektPlugins("com.wire.android:wire-android-detekt-rules")`.

Rules shared with Kalium live in `kalium/detekt-rules` (rule set `WireRuleSet`, coordinate
`com.wire.kalium:detekt-rules`). See `kalium/docs/adr/0019-detekt-rules-in-kalium.md`.

| | Rule set id | Provider | Coordinate |
|---|---|---|---|
| This build | `WireAndroidRuleSet` | `com.wire.android.detekt.AndroidRuleSetProvider` | `com.wire.android:wire-android-detekt-rules` |
| Kalium | `WireRuleSet` | `com.wire.detekt.WireRuleSetProvider` | `com.wire.kalium:detekt-rules` |

Never load `com.wire:detekt-rules` next to Kalium's coordinate. Both jars ship `com.wire.detekt.WireRuleSetProvider`,
so only one loads and the other's rules stop running without an error.

Detekt runs a rule only when `config/detekt/detekt.yml` sets `active: true` for it under its rule set id.

## Test

```shell
./gradlew :detekt-rules:test
```

## Change a rule

1. Edit or add the rule in `src/main/kotlin/com/wire/android/detekt/rules/` and register it in `AndroidRuleSetProvider`.
2. Add a test next to `EnforceTestCoreUIWaitRuleTest` and activate the rule under `WireAndroidRuleSet` in `config/detekt/detekt.yml`.
3. Run `./gradlew --stop`, then `./gradlew detektAll`. A running Gradle daemon keeps the rule classes it loaded.

`detektAll` skips this folder. The tests verify it.
