package com.lattice.core.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * A person's initials: the first letter of each of the first two words that have one, uppercased
 * ("Sam Lee" is "SL", "@jo smith" is "JS"); "?" when the name has no letter. Any whitespace
 * separates words (a no-break space too), and a letter above U+FFFF is kept whole.
 */
fun initialsOf(name: String): String {
    val letters = words(name).mapNotNull(::firstLetter).take(2)
    return if (letters.isEmpty()) "?" else letters.joinToString("") { it.uppercase() }
}

private fun words(name: String): List<String> {
    val out = mutableListOf<String>()
    val word = StringBuilder()
    for (c in name) {
        if (c.isWhitespace()) {
            if (word.isNotEmpty()) out += word.toString()
            word.clear()
        } else {
            word.append(c)
        }
    }
    if (word.isNotEmpty()) out += word.toString()
    return out
}

/** The word's first letter as a string: one char, or a surrogate pair for a letter above U+FFFF. */
private fun firstLetter(word: String): String? {
    var i = 0
    while (i < word.length) {
        val c = word[i]
        if (c.isHighSurrogate() && i + 1 < word.length && word[i + 1].isLowSurrogate()) {
            val codePoint = 0x10000 + ((c.code - 0xD800) shl 10) + (word[i + 1].code - 0xDC00)
            if (isLetterCodePoint(codePoint)) return word.substring(i, i + 2)
            i += 2
        } else {
            if (c.isLetter()) return c.toString()
            i += 1
        }
    }
    return null
}

/** Whether a code point above U+FFFF is a letter: common Kotlin can only ask that of a [Char]. */
internal expect fun isLetterCodePoint(codePoint: Int): Boolean

/**
 * A round face with [name]'s initials on one of the theme's container colours, chosen by [seed]
 * (a person's id, so it stays the same). Decorative: the name next to it says who it is. Used by
 * [PersonFace] (#128), which puts the person's photo in its place when there is one.
 */
@Composable
fun InitialsFace(name: String, seed: Long, modifier: Modifier = Modifier, size: Dp = 64.dp) {
    val scheme = MaterialTheme.colorScheme
    val (container, content) = when (((seed % 3) + 3) % 3) {
        0L -> scheme.primaryContainer to scheme.onPrimaryContainer
        1L -> scheme.secondaryContainer to scheme.onSecondaryContainer
        else -> scheme.tertiaryContainer to scheme.onTertiaryContainer
    }
    Box(
        modifier.size(size).clip(CircleShape).background(container).clearAndSetSemantics { hideFromAccessibility() },
        contentAlignment = Alignment.Center,
    ) {
        Text(initialsOf(name), color = content, style = if (size >= 56.dp) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium)
    }
}
