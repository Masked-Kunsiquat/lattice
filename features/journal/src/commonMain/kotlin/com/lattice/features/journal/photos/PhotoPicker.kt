package com.lattice.features.journal.photos

import androidx.compose.runtime.compositionLocalOf

/**
 * The platform's photo picker. [pick] opens it and later calls `onPicked` with one lazy source per
 * chosen photo (nothing is read until the source is invoked, so nothing is read before the photo
 * store adds it). It is not called when the user picks nothing.
 */
class PhotoPicker(val pick: (onPicked: (List<suspend () -> ByteArray>) -> Unit) -> Unit)

/** Provided by `App(photoPicker = ...)`; null means the platform has no picker and the "+" is hidden. */
val LocalPhotoPicker = compositionLocalOf<PhotoPicker?> { null }
