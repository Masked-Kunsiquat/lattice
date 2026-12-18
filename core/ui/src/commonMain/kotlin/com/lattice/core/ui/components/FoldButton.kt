package com.lattice.core.ui.components

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.lattice.core.ui.icons.LatticeIcons
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.fold_collapsed
import com.lattice.core.ui.resources.fold_expanded
import org.jetbrains.compose.resources.stringResource

/** A section that opens and closes: a chevron (› closed, ⌄ open) and [text]; read as "Collapsed" or "Expanded". */
@Composable
fun FoldButton(text: String, open: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier) {
    val state = stringResource(if (open) Res.string.fold_expanded else Res.string.fold_collapsed)
    TextButton(onClick = onToggle, modifier = modifier.semantics { stateDescription = state }) {
        Icon(if (open) LatticeIcons.ExpandMore else LatticeIcons.ChevronRight, contentDescription = null, modifier = Modifier.size(ButtonDefaults.IconSize))
        Spacer(Modifier.width(ButtonDefaults.IconSpacing))
        Text(text)
    }
}
