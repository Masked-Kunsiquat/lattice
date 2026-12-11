package com.lattice.features.settings

/**
 * Whether start-up photo recovery left an import's photos unrestored (its swap is still pending).
 * Android binds it to `PhotoMaintenance` (after start-up recovery has run).
 */
fun interface PhotoRecoveryStatus {
    suspend fun pending(): Boolean
}
