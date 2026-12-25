package com.lattice.core.ui.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState

/** One lazy source per picked photo: nothing is read until the photo store adds it. */
typealias PickedPhotos = List<suspend () -> ByteArray>

/**
 * Where picked photos go. The screen that can take them registers a receiver while it is composed;
 * a result that arrives while none is registered (the activity was recreated with the picker
 * open) is held and handed to the next receiver, once. It must outlive the activity: one per
 * process. Used on the main thread only.
 */
class PickedPhotoInbox {
    private var receiver: ((PickedPhotos) -> Unit)? = null
    private var held: PickedPhotos = emptyList()

    /** A result from the picker. Nothing picked is ignored. */
    fun deliver(picks: PickedPhotos) {
        if (picks.isEmpty()) return
        val r = receiver
        if (r != null) r(picks) else held = held + picks
    }

    /**
     * Makes [onPicked] the receiver (replacing any other) and hands it what was held. Returns the
     * call that removes it again; that call does nothing once another receiver has replaced it.
     */
    fun register(onPicked: (PickedPhotos) -> Unit): () -> Unit {
        receiver = onPicked
        val waiting = held
        held = emptyList()
        if (waiting.isNotEmpty()) onPicked(waiting)
        return { if (receiver === onPicked) receiver = null }
    }
}

/**
 * The platform's photo picker. [pick] opens it; the result goes to [results], so it reaches the
 * screen even if the activity was recreated meanwhile (see [ReceivePickedPhotos]). Nothing is
 * delivered when the user picks nothing.
 */
class PhotoPicker(
    private val launch: () -> Unit,
    private val launchOne: () -> Unit,
    val results: PickedPhotoInbox,
) {
    fun pick() = launch()

    /** One photo only (a person's face): the same inbox, a picker that takes a single choice. */
    fun pickOne() = launchOne()
}

/** Provided by `App(photoPicker = ...)`; null means the platform has no picker and the "+" is hidden. */
val LocalPhotoPicker = compositionLocalOf<PhotoPicker?> { null }

/** While composed, this screen receives the photos [picker] returns (including ones held across a recreation). */
@Composable
fun ReceivePickedPhotos(picker: PhotoPicker?, onPicked: (PickedPhotos) -> Unit) {
    if (picker == null) return
    val current by rememberUpdatedState(onPicked)
    DisposableEffect(picker) {
        val unregister = picker.results.register { current(it) }
        onDispose(unregister)
    }
}
