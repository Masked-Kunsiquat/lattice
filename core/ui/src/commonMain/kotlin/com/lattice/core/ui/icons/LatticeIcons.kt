package com.lattice.core.ui.icons

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.painter.Painter
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.add
import com.lattice.core.ui.resources.add_circle
import com.lattice.core.ui.resources.arrow_back
import com.lattice.core.ui.resources.arrow_downward
import com.lattice.core.ui.resources.arrow_upward
import com.lattice.core.ui.resources.bar_chart
import com.lattice.core.ui.resources.bar_chart_filled
import com.lattice.core.ui.resources.book_2
import com.lattice.core.ui.resources.book_2_filled
import com.lattice.core.ui.resources.call
import com.lattice.core.ui.resources.chat
import com.lattice.core.ui.resources.check_circle
import com.lattice.core.ui.resources.chevron_left
import com.lattice.core.ui.resources.chevron_right
import com.lattice.core.ui.resources.close
import com.lattice.core.ui.resources.do_not_disturb_on
import com.lattice.core.ui.resources.drag_indicator
import com.lattice.core.ui.resources.edit
import com.lattice.core.ui.resources.error
import com.lattice.core.ui.resources.expand_more
import com.lattice.core.ui.resources.group
import com.lattice.core.ui.resources.group_filled
import com.lattice.core.ui.resources.info
import com.lattice.core.ui.resources.more_vert
import com.lattice.core.ui.resources.north_east
import com.lattice.core.ui.resources.open_in_full
import com.lattice.core.ui.resources.person
import com.lattice.core.ui.resources.search
import com.lattice.core.ui.resources.send
import com.lattice.core.ui.resources.settings
import com.lattice.core.ui.resources.settings_filled
import com.lattice.core.ui.resources.swap_vert
import com.lattice.core.ui.resources.warning
import org.jetbrains.compose.resources.painterResource

/**
 * The app's own icons (#123): Material Symbols Rounded vectors in core/ui's compose resources
 * (`tools/fetch_icons.py`; see `MATERIAL_SYMBOLS_NOTICE.md`). Trackers and mood faces stay emoji:
 * they are content. An icon-only button gives [androidx.compose.material3.Icon] a content
 * description; an icon beside text that says the same is decorative (`null`).
 */
object LatticeIcons {
    val Back: Painter @Composable get() = painterResource(Res.drawable.arrow_back)
    val Close: Painter @Composable get() = painterResource(Res.drawable.close)
    val More: Painter @Composable get() = painterResource(Res.drawable.more_vert)
    val Search: Painter @Composable get() = painterResource(Res.drawable.search)
    val Edit: Painter @Composable get() = painterResource(Res.drawable.edit)
    val Add: Painter @Composable get() = painterResource(Res.drawable.add)
    val Info: Painter @Composable get() = painterResource(Res.drawable.info)
    val ExpandMore: Painter @Composable get() = painterResource(Res.drawable.expand_more)
    val ChevronLeft: Painter @Composable get() = painterResource(Res.drawable.chevron_left)
    val ChevronRight: Painter @Composable get() = painterResource(Res.drawable.chevron_right)

    /** Marks something that came from elsewhere, such as a detail noted from an entry. */
    val FromElsewhere: Painter @Composable get() = painterResource(Res.drawable.north_east)
    val MoveUp: Painter @Composable get() = painterResource(Res.drawable.arrow_upward)
    val MoveDown: Painter @Composable get() = painterResource(Res.drawable.arrow_downward)
    val Journal: Painter @Composable get() = painterResource(Res.drawable.book_2)
    val JournalFilled: Painter @Composable get() = painterResource(Res.drawable.book_2_filled)
    val People: Painter @Composable get() = painterResource(Res.drawable.group)
    val PeopleFilled: Painter @Composable get() = painterResource(Res.drawable.group_filled)
    val Insights: Painter @Composable get() = painterResource(Res.drawable.bar_chart)
    val InsightsFilled: Painter @Composable get() = painterResource(Res.drawable.bar_chart_filled)
    val Settings: Painter @Composable get() = painterResource(Res.drawable.settings)
    val SettingsFilled: Painter @Composable get() = painterResource(Res.drawable.settings_filled)
    val Send: Painter @Composable get() = painterResource(Res.drawable.send)
    val OpenInFull: Painter @Composable get() = painterResource(Res.drawable.open_in_full)

    /** A status line's "good" (#168). */
    val CheckCircle: Painter @Composable get() = painterResource(Res.drawable.check_circle)

    /** A status line's "attention" (#168). */
    val Warning: Painter @Composable get() = painterResource(Res.drawable.warning)

    /** A status line's "problem" (#168). */
    val Error: Painter @Composable get() = painterResource(Res.drawable.error)

    /** Takes something out of a list it is shown in (a category off person pages, a tracker off the check-in). */
    val CircleMinus: Painter @Composable get() = painterResource(Res.drawable.do_not_disturb_on)

    /** Puts something back into the list [CircleMinus] took it out of. */
    val CirclePlus: Painter @Composable get() = painterResource(Res.drawable.add_circle)

    /** A drag-to-reorder handle (`reorderHandle`). */
    val DragHandle: Painter @Composable get() = painterResource(Res.drawable.drag_indicator)

    /** Changes the order of a list. */
    val Sort: Painter @Composable get() = painterResource(Res.drawable.swap_vert)

    /** How contact was made (#199): in person, a call, messages. */
    val InPerson: Painter @Composable get() = painterResource(Res.drawable.person)
    val Call: Painter @Composable get() = painterResource(Res.drawable.call)
    val Messages: Painter @Composable get() = painterResource(Res.drawable.chat)
}
