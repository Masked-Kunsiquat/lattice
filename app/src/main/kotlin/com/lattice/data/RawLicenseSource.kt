package com.lattice.data

import android.content.Context
import com.lattice.R
import com.lattice.features.settings.licenses.LicenseSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * The open-source license list the build writes into res/raw (#134: the AboutLibraries plugin, from
 * this variant's own dependencies, with the texts from `app/aboutlibraries/`).
 */
class RawLicenseSource(private val context: Context) : LicenseSource {
    override suspend fun read(): String = withContext(Dispatchers.IO) {
        context.resources.openRawResource(R.raw.aboutlibraries).use { it.readBytes().decodeToString() }
    }
}
