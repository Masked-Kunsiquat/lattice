package com.lattice.features.settings.encryption

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.lattice.features.settings.resources.Res
import com.lattice.features.settings.resources.encryption_hide
import com.lattice.features.settings.resources.encryption_hide_what
import com.lattice.features.settings.resources.encryption_show
import com.lattice.features.settings.resources.encryption_show_what
import org.jetbrains.compose.resources.stringResource

/** What a [SecretField] holds: it tells a password manager whether to offer to fill it in or to save it. */
internal enum class SecretKind {
    New,
    Current,

    /** The end of the recovery code: shown as it is typed, and nothing to save. */
    Code,
}

/**
 * A box for a password or a code: hidden until Show, kept from the keyboard's memory and spelling. The
 * text is the caller's to hold, never in a saved state. The caller also ignores typing while it checks one:
 * a disabled box would lose its focus, and a typo could not be put right without tapping it again.
 */
@Composable
internal fun SecretField(
    value: String,
    onValue: (String) -> Unit,
    label: String,
    kind: SecretKind,
    tag: String,
    modifier: Modifier = Modifier,
    onDone: (() -> Unit)? = null,
) {
    var shown by remember { mutableStateOf(false) }
    val hides = kind != SecretKind.Code
    val type = when (kind) {
        SecretKind.New -> ContentType.NewPassword
        SecretKind.Current -> ContentType.Password
        SecretKind.Code -> null
    }
    OutlinedTextField(
        value = value,
        onValueChange = onValue,
        label = { Text(label) },
        singleLine = true,
        visualTransformation = if (hides && !shown) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = if (hides) KeyboardCapitalization.None else KeyboardCapitalization.Characters,
            autoCorrectEnabled = false,
            keyboardType = if (hides) KeyboardType.Password else KeyboardType.Ascii,
            imeAction = if (onDone == null) ImeAction.Next else ImeAction.Done,
        ),
        // The caller's action checks for itself whether it can go on.
        keyboardActions = if (onDone == null) KeyboardActions.Default else KeyboardActions(onDone = { onDone() }),
        trailingIcon = if (!hides) {
            null
        } else {
            {
                val description = stringResource(if (shown) Res.string.encryption_hide_what else Res.string.encryption_show_what, label)
                TextButton(onClick = { shown = !shown }, modifier = Modifier.testTag("$tag-show").semantics { contentDescription = description }) {
                    Text(stringResource(if (shown) Res.string.encryption_hide else Res.string.encryption_show))
                }
            }
        },
        modifier = modifier.fillMaxWidth().testTag(tag).semantics { if (type != null) contentType = type },
    )
}
