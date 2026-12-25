package com.lattice.core.data.daylio

import android.os.Build
import androidx.annotation.RequiresApi
import dalvik.system.ZipPathValidator
import java.util.zip.ZipException

/**
 * From API 34, for apps targeting 34+, `ZipInputStream.getNextEntry` throws `ZipException` for an
 * entry name that starts with `/` or contains `..` (the platform's default `ZipPathValidator`).
 * Daylio's photo members start with `/`, so every real backup would read as damaged. The callback
 * installed here (once, process-wide) still refuses any `..` segment and allows the leading `/`.
 * Lattice never extracts a file by an entry's name: the backup import matches each name exactly
 * (`ZipBackupTransfer`), and the Daylio import only compares the last path segment.
 */
internal actual object ZipPaths {
    @Volatile private var installed = false

    actual fun allowLeadingSlash() {
        if (installed || Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return
        synchronized(this) {
            if (installed) return
            install()
            installed = true
        }
    }

    @RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private fun install() {
        ZipPathValidator.setCallback(
            object : ZipPathValidator.Callback {
                override fun onZipEntryAccess(path: String) {
                    if (path.split('/', '\\').any { it == ".." }) throw ZipException("Invalid zip entry path")
                }
            },
        )
    }
}
