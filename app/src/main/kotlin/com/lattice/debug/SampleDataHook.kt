package com.lattice.debug

/**
 * Debug builds only: fills an empty journal with sample data (`--ez sample_data true`, and
 * `--ei sample_days N` for a longer journal; see
 * [com.lattice.MainActivity]). Only the debug source set binds it; a release build has no binding
 * and no seeder code.
 */
fun interface SampleDataHook {
    /**
     * Starts seeding in a process-wide scope, so recreating or finishing the activity cannot cut
     * it short or lose its result; when done it shows a toast and, if data was added, restarts the
     * process. Returns at once.
     */
    fun start(days: Int)
}
