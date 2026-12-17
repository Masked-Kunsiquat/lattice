package com.lattice.core.ui.text

import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.findCause

/**
 * A refusal anywhere in this error's cause chain, worded ([AppError.ValidationError.Refused]);
 * otherwise [fallback], the action's own "Could not …".
 */
fun Throwable.refusalText(fallback: UiText): UiText =
    findCause<AppError.ValidationError.Refused>()?.problem?.text() ?: fallback
