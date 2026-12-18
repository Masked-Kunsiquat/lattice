package com.lattice.core.ui.components

import platform.Foundation.NSCharacterSet

internal actual fun isLetterCodePoint(codePoint: Int): Boolean =
    NSCharacterSet.letterCharacterSet.longCharacterIsMember(codePoint.toUInt())
