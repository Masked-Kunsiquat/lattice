# Day faces: swings and ties (#129)

A short design, agreed with the owner on 2026-12-19 after mockups. It goes into PR #144 (the timeline), before that PR's first review.

## Why
A day's face is the face nearest the mean of its moods. That hides two things:
- **Swings:** awful then great averages to meh, the same as a flat, steady day.
- **Ties:** good + great averages 0.75, exactly halfway, and shows good only because the lookup takes the first face at that distance.

The owner wants both handled without losing what #144 built: the strip's day face, and the mood-colour ring around it.

## Goals
- The strip shows a day that swung, at a glance.
- A tie has a reason: how the day ended.
- A day reads the same in the strip and in the Insights calendar.

## Non-goals
- Changing an entry's own face, the row bars, or search's mood filter. Those use each entry's own value and have no ties to speak of.
- Changing what Insights' statistics compute: they keep the plain mean.

## Approaches (mockups shown; the owner picked B and tie rule 3)
- **A. As built:** one ring in the mean's colour. Simple, but hides swings.
- **B. A slice per check-in:** the ring is cut into one arc per mood, in the order they were logged. Shows how many, which and in what order. Chosen.
- **C. Low and high halves:** two colours at most. Steadier, but it hides order and count.

For ties:
1. Round down (as now).
2. Round up.
3. **The day's last mood decides. Chosen.**

## Design
- **Day face** (`Face.ofDay(mean, last)`, core/data `mood/`): the face nearest `mean`. When `mean` is halfway between two faces (within 1e-9), the one nearer `last` wins. If `last` is halfway too, the lower face wins (as before). `last` is the valence of the day's latest entry with a mood, by `occurred_at` (then id).
- **Strip ring** (journal `WeekStrip`): around the day face, one arc per entry with a mood, in logged order, clockwise from 12 o'clock, each in `LocalMoodColors.of(Face.nearest(valence))`. Arcs have a small gap between them (the strip's background) while there are at most 8; past 8, no gaps, so thin arcs don't vanish. A day with one mood keeps the solid ring.
- **TalkBack:** a strip day whose arcs hold more than one face adds its range, lowest to highest: "Monday 14 December, Meh, from Awful to Great". A steady day reads as before.
- **Insights calendar:** one colour per day, as now, but chosen with `Face.ofDay`, so it matches the strip. Insights' day query adds the day's last mood (`DayFacts.lastMood`). The statistics ignore it.

## Owner's decisions
- B for the strip, tie rule 3, and one colour per day in the calendar (the builder's pick, which the owner accepted).

## Builder's calls
- The 8-arc gap limit, the TalkBack range wording, and the 1e-9 tie tolerance.
- Placing it in #144: one review covers it, and the PR stays well under 100 files.
