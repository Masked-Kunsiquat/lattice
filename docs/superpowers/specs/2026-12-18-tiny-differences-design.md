# A tiny difference that holds up never reads "+0.0" (#126)

## Why

On a long journal a small difference can pass the test: an estimate of about 0.04 of a face with a range of 0.01 to 0.07. One decimal shows it as "about +0.0 of a face (likely +0.0 to +0.1)", which reads as no difference at all. The Insights spec's anti-goals rule out showing a row that holds as if it were unclear.

## Decision (owner, on #126)

Option 1: when one decimal would round a difference to zero, show two decimals. So that example reads "about +0.04 of a face (likely +0.01 to +0.07)". Rows that already show a nonzero tenth stay as they are, and the statistics don't change.

## Calls (the owner ruled on the first two after the final review)

- **Only the estimate decides the precision,** and all three figures share it. A range end that rounds to zero doesn't change an ordinary row: it still reads "+0.3 (likely +0.0 to +0.6)", as before. My first version let any of the three figures add decimals. The review showed that this changed many ordinary rows, because low ends under 0.05 are common, and the owner chose estimate-only.
- **Two decimals at most** (the owner's words). A holding estimate under 0.005 would need a huge journal.
- **The same rule applies everywhere these figures appear:**
  - the Insights rows (the RowCard text);
  - the weekday strip (its cell number uses the same precision as its spoken description, and stays on one line);
  - the person page's "Days with them" line.
- **Signs are unchanged:** a figure keeps its own sign (U+2212 minus), and exactly 0 shows "0.0" with no sign.

## Approaches

1. **(Chosen) One formatter for a set of figures in core/ui.** `signedFigures(vararg values: Double): List<String>` sits beside `signedTenths` in `text/Tenths.kt`. The three screens call it in place of three `signedTenths` calls.
2. **Ask `signedTenths` for a precision at each call site.** Each screen would repeat the "does any figure round to zero" check. Rejected: the rule would live in three places.

## Left to the builder

Test names.
