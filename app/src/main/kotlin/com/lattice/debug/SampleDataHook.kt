package com.lattice.debug

/**
 * Debug builds only: fills an empty journal with sample data (`--ez sample_data true`, see
 * [com.lattice.MainActivity]). Only the debug source set binds it; a release build has no binding
 * and no seeder code.
 */
fun interface SampleDataHook {
    /** Seeds and returns the outcome; [SampleDataOutcome.added] tells the caller to restart. */
    suspend fun run(): SampleDataOutcome
}

/** The toast text, and whether data was written (the process then restarts to show it). */
data class SampleDataOutcome(val message: String, val added: Boolean)
