package com.lattice.features.settings

import com.lattice.core.data.backup.BackupSource
import kotlinx.coroutines.flow.StateFlow
import kotlinx.datetime.LocalDate

/**
 * The encrypted backups that Android itself carries, to a new phone and to the owner's Google account
 * (#195). Bound by the Android app (`AndroidPhoneBackup`); elsewhere there are none.
 */
interface PhoneBackup {
    /** As of the last [refresh], or call that changed it; null before the first. */
    val state: StateFlow<PhoneBackupState?>

    suspend fun refresh()

    /** Opens the backup that arrived and runs [use] with its source. Throws if it is gone. */
    suspend fun read(use: suspend (BackupSource) -> Unit)

    /** Start without what arrived. It stays until the first backup made on this phone takes its place. */
    suspend fun decline()

    /** What arrived was restored. */
    suspend fun restored()

    /** Has new ones made, in the background, beside the daily ones: the password or the code changed. */
    suspend fun makeNow()
}

data class PhoneBackupState(
    /** Came from another phone, or from before Lattice was installed again, and is still here. */
    val arrived: PhoneCopy? = null,
    /** Nobody has said yet what to do with it. */
    val asks: Boolean = false,
    /** The last one made on this phone. */
    val made: PhoneCopy? = null,
    /** What there is for the Google account, once something was [made]. */
    val google: GoogleCopy = GoogleCopy.NONE,
    /** How many photos the last run could not read. */
    val photosLeftOut: Int = 0,
)

/** A backup made on [day] (null if that can't be read), with or without the [photos]. */
data class PhoneCopy(val day: LocalDate?, val photos: Boolean)

enum class GoogleCopy {
    WHOLE,

    /** With them it would be more than Android takes. */
    NO_PHOTOS,

    /** An earlier one: by now it is too large even without them. */
    OLDER,

    /** Too large even without them, from the start. */
    NONE,
}
