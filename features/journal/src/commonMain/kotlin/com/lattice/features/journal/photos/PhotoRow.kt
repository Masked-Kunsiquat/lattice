package com.lattice.features.journal.photos

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lattice.core.data.model.PhotoRef
import com.lattice.core.data.photos.PhotoVariant
import com.lattice.core.ui.components.ConfirmDialog
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.photos.PhotoImage
import com.lattice.features.journal.resources.Res
import com.lattice.features.journal.resources.photo
import com.lattice.features.journal.resources.photo_remove_n_of
import com.lattice.features.journal.resources.photo_remove_title
import com.lattice.features.journal.resources.photos
import com.lattice.features.journal.resources.photos_add
import com.lattice.features.journal.resources.remove
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

private val ThumbSize = 96.dp

/**
 * The editor's and check-in's photo row: thumbnails with a remove button, then "+" ("Add photos").
 * Removing asks first and only drops the photo from the draft. [onAdd] null hides "+" (no picker on
 * this platform), and with no photos either the whole row is hidden; [adding] shows a spinner in
 * its place while photos are being processed.
 * [thumb] draws one thumbnail (a seam for tests).
 */
@Composable
internal fun PhotoRow(
    photos: List<PhotoRef>,
    adding: Boolean,
    onAdd: (() -> Unit)?,
    onRemove: (fileName: String) -> Unit,
    modifier: Modifier = Modifier,
    /** False while a save runs: no photo can be added or removed. */
    enabled: Boolean = true,
    thumb: @Composable (PhotoRef, Modifier) -> Unit = { photo, m ->
        PhotoImage(photo, PhotoVariant.THUMB, stringResource(Res.string.photo), m)
    },
) {
    var confirming by rememberSaveable { mutableStateOf<String?>(null) }
    if (onAdd == null && photos.isEmpty()) return
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(Res.string.photos), style = MaterialTheme.typography.labelLarge)
        Row(
            modifier = Modifier.horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            photos.forEachIndexed { index, photo ->
                val label = photoLabel(index, photos.size)
                val removeLabel = pluralStringResource(Res.plurals.photo_remove_n_of, photos.size, index + 1, photos.size)
                Box(Modifier.size(ThumbSize)) {
                    thumb(photo, Modifier.size(ThumbSize).clip(RoundedCornerShape(8.dp)).semantics { contentDescription = label })
                    IconButton(
                        onClick = { confirming = photo.fileName },
                        enabled = enabled,
                        modifier = Modifier.align(Alignment.TopEnd).semantics { contentDescription = removeLabel },
                    ) {
                        Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)) {
                            Icon(LatticeIcons.Close, contentDescription = null, modifier = Modifier.padding(4.dp).size(16.dp))
                        }
                    }
                }
            }
            if (onAdd != null) {
                val addLabel = stringResource(Res.string.photos_add)
                Surface(
                    onClick = onAdd,
                    enabled = enabled && !adding,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    modifier = Modifier.size(ThumbSize).semantics { contentDescription = addLabel },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        if (adding) {
                            CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(LatticeIcons.Add, contentDescription = null)
                        }
                    }
                }
            }
        }
    }

    confirming?.let { name ->
        ConfirmDialog(
            title = stringResource(Res.string.photo_remove_title),
            text = null,
            confirmText = stringResource(Res.string.remove),
            onConfirm = {
                confirming = null
                onRemove(name)
            },
            onDismiss = { confirming = null },
        )
    }
}
