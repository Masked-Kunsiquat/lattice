package com.lattice.features.journal.entry

import com.lattice.core.data.util.AppError
import com.lattice.core.data.util.findCause
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.text
import com.lattice.core.ui.text.uiText
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.message_could_not_add_person
import com.lattice.features.journal.resources.message_handle_taken

/** The wording when adding a person from the unknown-handles sheet failed with a reason we don't know. */
internal val GENERIC_ADD_ERROR: UiText = uiText(Res.string.message_could_not_add_person)

/** Why adding a person failed, worded for their row in the sheet. */
internal fun personAddError(e: Throwable): UiText {
    e.findCause<AppError.ValidationError.Refused>()?.let { return it.problem.text() }
    return e.findCause<AppError.ValidationError.HandleTaken>()?.let { uiText(Res.string.message_handle_taken, it.handle) }
        ?: GENERIC_ADD_ERROR
}
