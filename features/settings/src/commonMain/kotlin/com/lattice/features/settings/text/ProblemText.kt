package com.lattice.features.settings.text

import com.lattice.core.data.backup.BackupFormatException
import com.lattice.core.data.backup.BackupPart
import com.lattice.core.data.backup.BackupProblem
import com.lattice.core.data.backup.BackupTooLargeException
import com.lattice.core.data.backup.EncryptionUnreadableException
import com.lattice.core.data.daylio.DaylioFormatException
import com.lattice.core.data.daylio.DaylioProblem
import com.lattice.core.data.util.AppError
import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.uiText
import com.lattice.features.settings.EncryptionChangedException
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.backup_bad_image
import com.lattice.features.settings.resources.backup_damaged
import com.lattice.features.settings.resources.backup_damaged_detail
import com.lattice.features.settings.resources.backup_damaged_zip
import com.lattice.features.settings.resources.backup_image_too_large
import com.lattice.features.settings.resources.backup_json_too_large
import com.lattice.features.settings.resources.backup_key_failed
import com.lattice.features.settings.resources.backup_locked
import com.lattice.features.settings.resources.backup_missing_image
import com.lattice.features.settings.resources.backup_newer_version
import com.lattice.features.settings.resources.backup_no_json
import com.lattice.features.settings.resources.backup_no_version
import com.lattice.features.settings.resources.backup_not_a_zip
import com.lattice.features.settings.resources.backup_not_enough_memory
import com.lattice.features.settings.resources.backup_not_json
import com.lattice.features.settings.resources.backup_not_lattice
import com.lattice.features.settings.resources.backup_not_text
import com.lattice.features.settings.resources.backup_swap_pending
import com.lattice.features.settings.resources.backup_too_big
import com.lattice.features.settings.resources.backup_unexpected_entry
import com.lattice.features.settings.resources.backup_wrong_secret
import com.lattice.features.settings.resources.backup_zip_too_large
import com.lattice.features.settings.resources.data_photo_recovery_pending
import com.lattice.features.settings.resources.daylio_problem_already_imported
import com.lattice.features.settings.resources.daylio_problem_damaged
import com.lattice.features.settings.resources.daylio_problem_not_a_backup
import com.lattice.features.settings.resources.daylio_problem_sleep_missing
import com.lattice.features.settings.resources.daylio_problem_too_much_photo_data
import com.lattice.features.settings.resources.encryption_changed_reason
import com.lattice.features.settings.resources.encryption_unreadable_reason

/** The sentence for a refused backup; a damaged file's technical detail follows as it is. */
internal fun BackupFormatException.text(): UiText = when (problem) {
    BackupProblem.NOT_TEXT -> uiText(Res.string.backup_not_text)
    BackupProblem.NOT_JSON -> uiText(Res.string.backup_not_json)
    BackupProblem.NOT_LATTICE -> uiText(Res.string.backup_not_lattice)
    BackupProblem.NO_VERSION -> uiText(Res.string.backup_no_version)
    BackupProblem.NEWER_VERSION -> uiText(Res.string.backup_newer_version, version ?: 0)
    BackupProblem.DAMAGED -> detail?.let { uiText(Res.string.backup_damaged_detail, UiText.Raw(it)) } ?: uiText(Res.string.backup_damaged)
    BackupProblem.NOT_A_ZIP -> uiText(Res.string.backup_not_a_zip)
    BackupProblem.TOO_BIG -> uiText(Res.string.backup_too_big)
    BackupProblem.DAMAGED_ZIP -> uiText(Res.string.backup_damaged_zip)
    BackupProblem.NO_JSON -> uiText(Res.string.backup_no_json)
    BackupProblem.LOCKED -> uiText(Res.string.backup_locked)
    BackupProblem.WRONG_SECRET -> uiText(Res.string.backup_wrong_secret)
    BackupProblem.NOT_ENOUGH_MEMORY -> uiText(Res.string.backup_not_enough_memory)
    BackupProblem.UNEXPECTED_ENTRY -> uiText(Res.string.backup_unexpected_entry)
    BackupProblem.MISSING_IMAGE -> uiText(Res.string.backup_missing_image)
    BackupProblem.IMAGE_TOO_LARGE -> uiText(Res.string.backup_image_too_large)
    BackupProblem.BAD_IMAGE -> uiText(Res.string.backup_bad_image)
    BackupProblem.KEY_FAILED -> uiText(Res.string.backup_key_failed)
    BackupProblem.SWAP_PENDING -> uiText(Res.string.backup_swap_pending)
}

internal fun BackupTooLargeException.text(): UiText = when (part) {
    BackupPart.ZIP -> uiText(Res.string.backup_zip_too_large)
    BackupPart.JSON -> uiText(Res.string.backup_json_too_large)
}

internal fun DaylioProblem.text(): UiText = when (this) {
    DaylioProblem.NOT_A_BACKUP -> uiText(Res.string.daylio_problem_not_a_backup)
    DaylioProblem.DAMAGED -> uiText(Res.string.daylio_problem_damaged)
    DaylioProblem.ALREADY_IMPORTED -> uiText(Res.string.daylio_problem_already_imported)
    DaylioProblem.TOO_MUCH_PHOTO_DATA -> uiText(Res.string.daylio_problem_too_much_photo_data)
    DaylioProblem.PHOTOS_NOT_READY -> uiText(Res.string.data_photo_recovery_pending)
    DaylioProblem.SLEEP_MISSING -> uiText(Res.string.daylio_problem_sleep_missing)
}

/**
 * Why [this] failed, for a sentence such as "Export failed: …": a known refusal anywhere in the
 * cause chain, worded; otherwise the deepest cause's own message (technical, shown as it is), or
 * [fallback] when it has none.
 */
internal fun Throwable.reasonText(fallback: UiText): UiText {
    var t: Throwable = this
    while (true) {
        when (t) {
            is BackupFormatException -> return t.text()
            is BackupTooLargeException -> return t.text()
            is EncryptionChangedException -> return uiText(Res.string.encryption_changed_reason)
            is EncryptionUnreadableException -> return uiText(Res.string.encryption_unreadable_reason)
            is DaylioFormatException -> return t.problem.text()
            is AppError.ValidationError.DaylioRefused -> return t.problem.text()
        }
        val next = t.cause
        if (next == null || next === t) return t.message?.let(UiText::Raw) ?: fallback
        t = next
    }
}
