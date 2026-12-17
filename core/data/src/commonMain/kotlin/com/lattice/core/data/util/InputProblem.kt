package com.lattice.core.data.util

/**
 * Why a repository refused what it was given. It travels as [AppError.ValidationError.Refused];
 * core/ui words it (`InputProblem.text()`), so the data layer holds no copy.
 */
enum class InputProblem {
    NAME_BLANK,
    HANDLE_BLANK,
    HANDLE_INVALID,
    CATEGORY_NAME_BLANK,
    CATEGORY_BUILTIN,
    CATEGORY_TAKEN,
    DETAIL_BLANK,
    GIFT_BLANK,
    GIFT_IDEA_HAS_DATES,
    GIFT_BOUGHT_HAS_GIVEN,
    GIFT_GIVEN_BEFORE_BOUGHT,
    DATE_LABEL_BLANK,
    MONTH_RANGE,
    DAY_NOT_IN_MONTH,
    YEAR_INVALID,
    DATE_NEEDS_YEAR,
    HEADS_UP_RANGE,
    LABEL_NAME_BLANK,
    LABEL_BUILTIN,
    LABEL_TAKEN,
    LINK_TO_SELF,
    ALREADY_LINKED,
    NOT_IN_LINK,
    CONNECTION_BLANK,
    STAY_IN_TOUCH_RANGE,
    SNOOZE_TOO_SHORT,
    CHECKIN_NEEDS_MOOD,
    TRACKER_TAG_INVALID,
    TRACKER_LABEL_BLANK,
    PHOTO_CANT_ADD,
    PHOTO_CANT_ADD_NOW,
}
