package com.wire.android.detekt.rules

import io.gitlab.arturbosch.detekt.api.CodeSmell
import io.gitlab.arturbosch.detekt.api.Entity
import io.gitlab.arturbosch.detekt.api.Rule
import org.jetbrains.kotlin.psi.KtExpression

fun Rule.report(expression: KtExpression, message: String) {
    report(CodeSmell(issue, Entity.from(expression), message))
}
