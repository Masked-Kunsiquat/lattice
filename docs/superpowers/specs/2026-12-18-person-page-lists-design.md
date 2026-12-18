# Person page: the With and Mentioned lists

Part of #129 (the person page redesign, `2026-12-17-person-page-redesign-design.md`), on the same branch.

## Why

The person page lists every entry with the person under the tabs, all time, so the page is a long scroll (a sample person has 93 Mentioned entries; a long journal has hundreds). The owner opens those lists mostly for **the last few times they were together**, and sometimes for **old stuff**.

## Goals

- The page shows the last few entries at a glance and stays short however long the history grows.
- Old entries are one tap away, with tools to find one (dates, text).

## Non-goals

- No new browsing screen: search already filters by person ("with" or "mentioned"), newest first, paged, with dates and text.
- The tab counts and the stat tiles don't change.
- The person page's data read does not change in this step.

## Approaches

- **A, the latest five, then "See all N in search" (chosen).** It fits "the last few times", and it hands old stuff to search, which already finds it.
- **B, grouped by month with older months folded.** It keeps everything on the page, but on a long journal the folded months become a long list of their own, and finding one old entry means guessing its month.
- **C, ten, then "Show more".** It is the simplest, but going a year back costs a tap per ten entries.

## Design

- Each tab shows its newest **5** entries, as today's rows. The number 5 is my call for "a few".
- Under them, when the tab has more than 5 entries, a full-width row reads **"See all 56 in search ›"**. The chevron is the `ChevronRight` icon, and the count is the tab's count, written as a plural. A tab with 5 or fewer shows no such row; its empty text stays as it is.
- A tap opens search with `SearchFilter(people = [PersonFilter(personId, WITH)])` from the With tab, or `MENTIONED` from the Mentioned tab. Search then shows the person chip, so the filter can be widened or narrowed there.
- **Wiring:** like Insights, the person screen takes `onSearch: (SearchFilter) -> Unit`, and `App` calls `navController.openSearch(filter, from = PersonDestination::class)`.
- "Last with" and "Days with" still switch to the With tab and scroll to it.

## Left to the builder

- The row's tag, `see-all-with` / `see-all-mentioned`, and its exact styling. It is built from core/ui pieces.
