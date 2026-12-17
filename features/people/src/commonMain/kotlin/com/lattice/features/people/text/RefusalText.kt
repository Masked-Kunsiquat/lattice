package com.lattice.features.people.text

import com.lattice.core.data.util.AppError
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text

/**
 * A refusal anywhere in this error's cause chain, worded ([AppError.ValidationError.Refused]);
 * otherwise [fallback], the action's own "Could not …".
 */
internal fun Throwable.refusalText(fallback: UiText): UiText {
    var t: Throwable? = this
    val seen = mutableSetOf<Throwable>()
    while (t != null && seen.add(t)) {
        if (t is AppError.ValidationError.Refused) return t.problem.text()
        t = t.cause
    }
    return fallback
}
