package com.lattice.core.ai

/** Why [NanoInitializer] could not set Gemini Nano up: a code the settings screen words. */
enum class NanoSetupProblem {
    /** On-device AI didn't answer (a thrown status check, an unknown status, no token limit). */
    UNREACHABLE,
    NOT_AVAILABLE,
    NEEDS_UPDATE,
    BUSY,
    QUOTA_EXCEEDED,
    DOWNLOAD_FAILED,
}
