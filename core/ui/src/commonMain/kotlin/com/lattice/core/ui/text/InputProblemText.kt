package com.lattice.core.ui.text

import com.lattice.core.data.util.InputProblem
import com.lattice.core.ui.resources.Res
import com.lattice.core.ui.resources.input_already_linked
import com.lattice.core.ui.resources.input_category_builtin
import com.lattice.core.ui.resources.input_category_name_blank
import com.lattice.core.ui.resources.input_category_taken
import com.lattice.core.ui.resources.input_checkin_needs_mood
import com.lattice.core.ui.resources.input_connection_blank
import com.lattice.core.ui.resources.input_date_label_blank
import com.lattice.core.ui.resources.input_date_needs_year
import com.lattice.core.ui.resources.input_day_not_in_month
import com.lattice.core.ui.resources.input_detail_blank
import com.lattice.core.ui.resources.input_gift_blank
import com.lattice.core.ui.resources.input_gift_bought_has_given
import com.lattice.core.ui.resources.input_gift_given_before_bought
import com.lattice.core.ui.resources.input_gift_idea_has_dates
import com.lattice.core.ui.resources.input_handle_blank
import com.lattice.core.ui.resources.input_handle_invalid
import com.lattice.core.ui.resources.input_heads_up_range
import com.lattice.core.ui.resources.input_label_builtin
import com.lattice.core.ui.resources.input_label_name_blank
import com.lattice.core.ui.resources.input_label_taken
import com.lattice.core.ui.resources.input_link_to_self
import com.lattice.core.ui.resources.input_month_range
import com.lattice.core.ui.resources.input_name_blank
import com.lattice.core.ui.resources.input_not_in_link
import com.lattice.core.ui.resources.input_photo_cant_add
import com.lattice.core.ui.resources.input_photo_cant_add_now
import com.lattice.core.ui.resources.input_snooze_too_short
import com.lattice.core.ui.resources.input_stay_in_touch_range
import com.lattice.core.ui.resources.input_tracker_label_blank
import com.lattice.core.ui.resources.input_tracker_tag_invalid
import com.lattice.core.ui.resources.input_year_invalid

/** How a refusal reads on screen. */
fun InputProblem.text(): UiText = uiText(
    when (this) {
        InputProblem.NAME_BLANK -> Res.string.input_name_blank
        InputProblem.HANDLE_BLANK -> Res.string.input_handle_blank
        InputProblem.HANDLE_INVALID -> Res.string.input_handle_invalid
        InputProblem.CATEGORY_NAME_BLANK -> Res.string.input_category_name_blank
        InputProblem.CATEGORY_BUILTIN -> Res.string.input_category_builtin
        InputProblem.CATEGORY_TAKEN -> Res.string.input_category_taken
        InputProblem.DETAIL_BLANK -> Res.string.input_detail_blank
        InputProblem.GIFT_BLANK -> Res.string.input_gift_blank
        InputProblem.GIFT_IDEA_HAS_DATES -> Res.string.input_gift_idea_has_dates
        InputProblem.GIFT_BOUGHT_HAS_GIVEN -> Res.string.input_gift_bought_has_given
        InputProblem.GIFT_GIVEN_BEFORE_BOUGHT -> Res.string.input_gift_given_before_bought
        InputProblem.DATE_LABEL_BLANK -> Res.string.input_date_label_blank
        InputProblem.MONTH_RANGE -> Res.string.input_month_range
        InputProblem.DAY_NOT_IN_MONTH -> Res.string.input_day_not_in_month
        InputProblem.YEAR_INVALID -> Res.string.input_year_invalid
        InputProblem.DATE_NEEDS_YEAR -> Res.string.input_date_needs_year
        InputProblem.HEADS_UP_RANGE -> Res.string.input_heads_up_range
        InputProblem.LABEL_NAME_BLANK -> Res.string.input_label_name_blank
        InputProblem.LABEL_BUILTIN -> Res.string.input_label_builtin
        InputProblem.LABEL_TAKEN -> Res.string.input_label_taken
        InputProblem.LINK_TO_SELF -> Res.string.input_link_to_self
        InputProblem.ALREADY_LINKED -> Res.string.input_already_linked
        InputProblem.NOT_IN_LINK -> Res.string.input_not_in_link
        InputProblem.CONNECTION_BLANK -> Res.string.input_connection_blank
        InputProblem.STAY_IN_TOUCH_RANGE -> Res.string.input_stay_in_touch_range
        InputProblem.SNOOZE_TOO_SHORT -> Res.string.input_snooze_too_short
        InputProblem.CHECKIN_NEEDS_MOOD -> Res.string.input_checkin_needs_mood
        InputProblem.TRACKER_TAG_INVALID -> Res.string.input_tracker_tag_invalid
        InputProblem.TRACKER_LABEL_BLANK -> Res.string.input_tracker_label_blank
        InputProblem.PHOTO_CANT_ADD -> Res.string.input_photo_cant_add
        InputProblem.PHOTO_CANT_ADD_NOW -> Res.string.input_photo_cant_add_now
    },
)
