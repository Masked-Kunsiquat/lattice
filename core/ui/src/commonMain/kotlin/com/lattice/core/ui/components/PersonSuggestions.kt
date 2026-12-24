package com.lattice.core.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.lattice.core.data.model.PersonSummary
import com.lattice.core.ui.theme.Spacing

/** The `@word` the cursor is in: its bounds in the box and the name prefix after `@`; null otherwise. */
data class AtWord(val start: Int, val end: Int, val prefix: String)

fun atWord(textState: TextFieldState): AtWord? {
    val text = textState.text.toString()
    val cursor = textState.selection.end.coerceIn(0, text.length)
    var start = cursor
    while (start > 0 && !text[start - 1].isWhitespace()) start--
    var end = cursor
    while (end < text.length && !text[end].isWhitespace()) end++
    if (end - start < 2 || text[start] != '@') return null
    return AtWord(start, end, text.substring(start + 1, end))
}

/** What an `@` pick puts over [word] in [text]: `@handle`, and a space after it only when the text ends there or no whitespace follows. */
fun atPickText(text: CharSequence, word: AtWord, handle: String): String {
    val spaced = word.end >= text.length || !text[word.end].isWhitespace()
    return if (spaced) "@$handle " else "@$handle"
}

/** True when [prefix] (case ignored) starts [person]'s handle or a space-separated word of their name; an empty prefix matches no one. */
fun personMatches(person: PersonSummary, prefix: String): Boolean {
    val p = prefix.lowercase()
    if (p.isEmpty()) return false
    return person.handle.lowercase().startsWith(p) || person.displayName.lowercase().split(' ').any { it.startsWith(p) }
}

/** People whose handle, or a word of whose name, starts with [prefix]: live people first, at most [limit]. */
fun peopleMatching(people: List<PersonSummary>, prefix: String, limit: Int = 5): List<PersonSummary> =
    people
        .filter { personMatches(it, prefix) }
        .sortedBy { it.archived }
        .take(limit)

/** One row per person, "Name  @handle". A plain column, so it sits above a field or inside a list item. */
@Composable
fun PersonSuggestionRows(people: List<PersonSummary>, onPick: (PersonSummary) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier) {
        for (person in people) {
            Column(Modifier.fillMaxWidth().clickable { onPick(person) }.padding(vertical = Spacing.item)) {
                Text("${person.displayName}  @${person.handle}", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}
