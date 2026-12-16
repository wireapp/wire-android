package com.wire.android.detekt

import com.wire.android.detekt.rules.EnforceTestCoreUIWaitRule
import io.gitlab.arturbosch.detekt.api.Config
import io.gitlab.arturbosch.detekt.api.RuleSet
import io.gitlab.arturbosch.detekt.api.RuleSetProvider

/**
 * Rules that only apply to wire-android, such as its UI test conventions.
 * Rules shared with Kalium live in Kalium's `WireRuleSet`.
 */
class AndroidRuleSetProvider : RuleSetProvider {

    override val ruleSetId: String = "WireAndroidRuleSet"

    override fun instance(config: Config) = RuleSet(
        ruleSetId,
        listOf(
            EnforceTestCoreUIWaitRule(config)
        )
    )
}
