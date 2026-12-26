package com.lattice.core.ui.photos

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import kotlin.random.Random

/** One lazy source per picked photo: nothing is read until the photo store adds it. */
typealias PickedPhotos = List<suspend () -> ByteArray>

/**
 * Where picked photos go: **only to the screen that asked** (#194), known by its owner key. Another
 * screen that takes photos can open while the picker is still up (from the check-in reminder, say),
 * and must not get them. A result that arrives while its owner is not composed (the activity was
 * recreated with the picker open) is held for it and handed over once. It must outlive the activity:
 * one per process. Used on the main thread only.
 */
class PickedPhotoInbox {
    private val receivers = mutableMapOf<String, (PickedPhotos) -> Unit>()
    private val held = mutableMapOf<String, PickedPhotos>()

    /** A result from the picker [owner] opened. Nothing picked is ignored. */
    fun deliver(owner: String, picks: PickedPhotos) {
        if (picks.isEmpty()) return
        val receiver = receivers[owner]
        if (receiver != null) receiver(picks) else held[owner] = held[owner].orEmpty() + picks
    }

    /**
     * Makes [onPicked] the receiver for [owner] (replacing its earlier one) and hands it what was
     * held. Returns the call that removes it again; that call does nothing once another receiver has
     * replaced it.
     */
    fun register(owner: String, onPicked: (PickedPhotos) -> Unit): () -> Unit {
        receivers[owner] = onPicked
        held.remove(owner)?.let(onPicked)
        return { if (receivers[owner] === onPicked) receivers.remove(owner) }
    }
}

/**
 * The platform's photo picker, provided by the app. A screen uses it through [rememberPhotoPicks].
 * [launch] and [launchOne] open it for an owner key, and the result goes to [results] under that key.
 * Nothing is delivered when the user picks nothing.
 */
class PhotoPicker(
    val launch: (owner: String) -> Unit,
    val launchOne: (owner: String) -> Unit,
    val results: PickedPhotoInbox,
)

/** Provided by `App(photoPicker = ...)`; null means the platform has no picker and the "+" is hidden. */
val LocalPhotoPicker = compositionLocalOf<PhotoPicker?> { null }

/** One screen's way to ask for photos: [pick] takes several, [pickOne] a single one (a person's face). */
class PhotoPicks internal constructor(val pick: () -> Unit, val pickOne: () -> Unit)

/**
 * Lets this screen ask for photos; null if the platform has no picker. [onPicked] gets what was picked
 * from here and nothing else, also when the activity was recreated with the picker open.
 */
@Composable
fun rememberPhotoPicks(onPicked: (PickedPhotos) -> Unit): PhotoPicks? {
    val picker = LocalPhotoPicker.current ?: return null
    val current by rememberUpdatedState(onPicked)
    // Saved with the screen, so it is the same owner after a recreation.
    val owner = rememberSaveable { Random.nextLong().toString() }
    DisposableEffect(picker, owner) {
        val unregister = picker.results.register(owner) { current(it) }
        onDispose(unregister)
    }
    return remember(picker, owner) { PhotoPicks(pick = { picker.launch(owner) }, pickOne = { picker.launchOne(owner) }) }
}
