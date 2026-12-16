package com.lattice.core.ui.text

import androidx.compose.runtime.Composable
import org.jetbrains.compose.resources.PluralStringResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.getPluralString
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource

/**
 * A message a view model hands the screen: which resource to read and its arguments, so view
 * models never hold copy (#110). An argument may itself be a [UiText], resolved first, so one
 * sentence can hold several counts. Keep it out of a `SavedStateHandle`: it holds resource
 * references, not text.
 */
sealed interface UiText {
    data class Res(val res: StringResource, val args: List<Any> = emptyList()) : UiText

    /** Every form of [res] keeps its number: a locale's "one" can be 21. */
    data class Plural(val res: PluralStringResource, val count: Int, val args: List<Any> = emptyList()) : UiText

    /** Text shown as it is: an exception's own technical detail inside a translated sentence. Never copy. */
    data class Raw(val text: String) : UiText
}

fun uiText(res: StringResource, vararg args: Any): UiText = UiText.Res(res, args.toList())

fun uiPlural(res: PluralStringResource, count: Int, vararg args: Any): UiText = UiText.Plural(res, count, args.toList())

/** The text to show, in the screen's locale. */
@Composable
fun UiText.text(): String = when (this) {
    is UiText.Res -> stringResource(res, *args.map { if (it is UiText) it.text() else it }.toTypedArray())
    is UiText.Plural -> pluralStringResource(res, count, *args.map { if (it is UiText) it.text() else it }.toTypedArray())
    is UiText.Raw -> text
}

/** The same text outside composition (tests, notifications). */
suspend fun UiText.resolve(): String = when (this) {
    is UiText.Res -> getString(res, *args.map { if (it is UiText) it.resolve() else it }.toTypedArray())
    is UiText.Plural -> getPluralString(res, count, *args.map { if (it is UiText) it.resolve() else it }.toTypedArray())
    is UiText.Raw -> text
}
