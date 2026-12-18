package com.lattice.core.ui.components

import platform.Foundation.NSCharacterSet

/**
 * Foundation's letters include the marks (L* and M*), so a variation selector or combining mark
 * would pass; [Character.isLetter] on the JVM takes letters only. Marks are taken back out (#138).
 */
internal actual fun isLetterCodePoint(codePoint: Int): Boolean {
    val c = codePoint.toUInt()
    return NSCharacterSet.letterCharacterSet.longCharacterIsMember(c) && !NSCharacterSet.nonBaseCharacterSet.longCharacterIsMember(c)
}
