package com.lattice.features.journal.text

import com.lattice.core.ai.OnDeviceAiException
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.suggestion_background_blocked
import com.lattice.features.journal.resources.suggestion_busy
import com.lattice.features.journal.resources.suggestion_failed
import com.lattice.features.journal.resources.suggestion_needs_update
import com.lattice.features.journal.resources.suggestion_not_available
import com.lattice.features.journal.resources.suggestion_quota_exceeded
import com.lattice.features.journal.resources.suggestion_request_too_large

/** The sentence the "Find details" card shows when a suggestion run fails for [this] reason. */
internal fun OnDeviceAiException.Reason.text(): UiText = uiText(
    when (this) {
        OnDeviceAiException.Reason.NOT_AVAILABLE -> Res.string.suggestion_not_available
        OnDeviceAiException.Reason.BUSY -> Res.string.suggestion_busy
        OnDeviceAiException.Reason.QUOTA_EXCEEDED -> Res.string.suggestion_quota_exceeded
        OnDeviceAiException.Reason.BACKGROUND_BLOCKED -> Res.string.suggestion_background_blocked
        OnDeviceAiException.Reason.REQUEST_TOO_LARGE -> Res.string.suggestion_request_too_large
        OnDeviceAiException.Reason.NEEDS_UPDATE -> Res.string.suggestion_needs_update
        OnDeviceAiException.Reason.FAILED -> Res.string.suggestion_failed
    },
)
