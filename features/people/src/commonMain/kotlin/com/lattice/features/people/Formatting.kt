package com.lattice.features.people

import kotlinx.datetime.LocalDate

private val MONTHS = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")

/** `Dec 4, 2026`. */
internal fun formatDate(date: LocalDate): String = "${MONTHS[date.month.ordinal]} ${date.day}, ${date.year}"
