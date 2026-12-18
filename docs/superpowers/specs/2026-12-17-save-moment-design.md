# Save moment: a short, warm confirmation when you log

Status: approved approach (A), short design. Owner's words in quotes.

## Intent

The owner doesn't use Lattice regularly yet: "mostly i just forget, then it feels like a chore". Logging should "feel kinda exciting", "a little more alive and intentional", with no penalty. Their reference was a game's banking app, where a deposit plays a short confirmation animation. That's the feeling to aim for; nothing is copied from it.

## Goals

- After a **check-in or entry save succeeds**, a full-screen moment plays over the form for about a second, then the form closes as it does now. A tap (or Back) skips it.
- It's built from **your own entry**:
  - the face you picked grows in, in its mood colour (`LocalMoodColors`), with a ring that fills around it;
  - an entry without a mood shows its first photo or 📓.
- It shows the time the entry is for ("Logged · Tuesday evening") and **one true, small line**, chosen in this order:
  1. a gap of 3 or more days before this entry: "First entry in N days. Welcome back";
  2. a tracker tapped in this check-in, logged 3 or more days running, including today: "😴 Sleep logged N days running" (the longest run, if there are several);
  3. otherwise the count this week (Monday to today): "N check-ins this week" or "N entries this week", as plurals.
- **The reminder offer, once:** if the check-in reminder is off and has never been offered, the moment shows "Want a nudge around this time tomorrow?" with **Remind me** and **Not now**.
  - While the offer is up, the moment doesn't close on its own.
  - **Remind me** turns the check-in reminder on at this save's local time, rounded to 5 minutes, and asks for notification access the way the Reminders screen does.
  - Either answer means it never asks again.
- **Reduced motion:** when the phone's "remove animations" setting is on, show the same card without movement.
- **TalkBack** reads the moment as one announcement: "Logged, Tuesday evening. 3 check-ins this week."

## Non-goals and anti-goals

- No points, levels, badges, streak counters or a "rewards" screen. No Habitica link: the app has no network.
- **Never a debt:**
  - missed days are never shown;
  - no "you broke your streak";
  - a run is mentioned only while it's going.
- No judgement of the mood itself ("Great job!" on a bad day is wrong). The line is a plain fact.
- Copy never says "causes" or "makes you".
- No new dependency (no Lottie). Compose draws it.
- A few touches elsewhere (a bounce when you pick a face, Insights rows easing in) are welcome later, but kept few, so the save moment stays the special one. They're not part of this design.

## Approaches considered

- **A, the confirmation screen over the form (chosen).** It's closest to the "received" beat the owner liked. Cost: about a second on the form, and it can be skipped.
- **B, the moment on the timeline.** Quieter, but easy to miss on a long timeline or when you came from the launcher shortcut.
- **C, an animation library (Lottie).** Slick, but a big dependency, outside animation files, and harder to build from your own face and colours.

## Constraints

- The moment is shared from `core/ui` (`SaveMoment`), so check-ins and entries get the same one.
- The line comes from one small `JournalRepository` read, returning `DataResult`. If the read fails, the moment shows without a line rather than blocking the close.
- The moment comes **after** a confirmed save, so the save-marker logic (`editor_saving` / `checkin_saving`) is unchanged. A process death during the moment restores a form that closes as saved.
- The once-only offer flag lives with the reminder settings (`ReminderStore`), alongside `ReminderSettings`.
- The clock is `AppClock` only.

## Left to the builder

- The exact timing and easing (about 1.2 s in all).
- How core/ui reads "remove animations" on each platform (a small `expect` hook).
- Where notification access lives now that journal needs it too: it's in settings today, so move it to core/ui or pass it in.
- How "evening" and the other day parts are worded.
