package com.lattice.features.settings

import com.lattice.core.ui.text.UiText
import com.lattice.core.ui.text.resolve
import java.util.Locale
import kotlinx.coroutines.runBlocking

private val localeLock = Any()

/**
 * The English text of a view model's message, as the screen would show it; null stays null.
 * Resolved under an English locale whatever the machine's language: plural rules follow the
 * locale even for the English strings (Chinese puts 1 in "other"). The default is restored after.
 */
fun UiText?.english(): String? = this?.let { text ->
    synchronized(localeLock) {
        val before = Locale.getDefault()
        try {
            Locale.setDefault(Locale.ENGLISH)
            runBlocking { text.resolve() }
        } finally {
            Locale.setDefault(before)
        }
    }
}

/** A Data screen result's English text (#171: the message now carries its card and kind). */
fun DataMessage?.english(): String? = this?.text.english()
