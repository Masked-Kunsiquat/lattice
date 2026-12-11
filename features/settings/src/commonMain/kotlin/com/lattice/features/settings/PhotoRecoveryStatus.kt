package com.lattice.features.settings

/**
 * Whether start-up photo recovery left an import's photos unrestored (its swap is still pending).
 * Android binds it to `PhotoMaintenance` (after start-up recovery has run); a host without that
 * binding (another platform, a Compose test of App()) gets [NoPhotoRecoveryPending].
 */
fun interface PhotoRecoveryStatus {
    suspend fun pending(): Boolean
}

/** Nothing is ever pending: for hosts with no photo store. */
val NoPhotoRecoveryPending = PhotoRecoveryStatus { false }
