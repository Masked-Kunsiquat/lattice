# Phase 2 smoke test (one session, owner's phone, debug app only)

Debug app id: `com.lattice.debug` (separate data from the real journal). Tick each step.

## 1. Migration on an encrypted v1 database

- [ ] Install the current `main` debug APK (build it from `main`, `adb install -r`).
- [ ] Add one person and a check-in "with" them.
- [ ] Install the Phase 2 debug APK over it (`adb install -r app/build/outputs/apk/debug/app-debug.apk`).
- [ ] The person and the check-in are still there.
- [ ] The person page shows the new, empty people-memory sections.
- [ ] On a connected device run `./gradlew :core:data:connectedAndroidDeviceTest`: passes.

## 2. Recovery screen

- [ ] `adb shell am force-stop com.lattice.debug` (a running app would only get the intent, not reopen the database), then `adb shell run-as com.lattice.debug mv no_backup/db.key no_backup/db.key.bak`, then launch: the recovery screen appears.
- [ ] Tap "Try again": the screen still appears.
- [ ] `adb shell am force-stop com.lattice.debug`, then `adb shell run-as com.lattice.debug mv no_backup/db.key.bak no_backup/db.key`, relaunch: the app opens normally with its data.

## 3. Digest

- [ ] Settings > Reminders: enable the daily digest and accept the notification permission.
- [ ] Add a date for today (heads-up 0) to a person.
- [ ] Run the `digest_now` command below: one notification arrives; tapping it opens Today.
Note: `digest_now` clears today's record, so running it again sends again (debug hook). The at-most-once rule applies to the scheduled run, which one session can't check: it shows over a day of normal use (no second digest the same day).
- [ ] Run `digest_now` again for a fresh notification (tapping the first one dismissed it, actions included).
- [ ] Tap "Tomorrow" on the notification: it goes away and Today lists the item under Snoozed.

## 4. Permission denied

- [ ] On a fresh install (or after `adb shell pm revoke com.lattice.debug android.permission.POST_NOTIFICATIONS`), deny the permission: the setting shows "Open settings" and nothing crashes.

## 5. Nano (needs a Gemini Nano capable phone)

- [ ] Settings > Suggestions: enable. Status goes Checking, then (Downloading %), then Ready.
- [ ] Write "Lunch with @sam. She started a new job at the bakery and loves spicy food." and save.
- [ ] The "Find details" card suggests details for Sam.
- [ ] Save one: it shows on Sam's page marked "from your entry".

## 6. Nano failure message

- [ ] Start a Find details run and lock the screen during it: the card shows "Suggestions only work while Lattice is open on screen." and the entry is still saved.

## 7. No network permission

- [ ] Run the aapt2 check from CLAUDE.md's Verification section on the installed debug APK: no output and exit 0. (The system's app permissions page can omit normal permissions such as INTERNET, so it proves nothing.)

## adb helpers

Turn on Settings > Reminders > Daily digest and allow notifications first, and create something for today (a birthday today or within 3 days, or a due stay-in-touch).

- Install: `./gradlew assembleDebug && adb install -r app/build/outputs/apk/debug/app-debug.apk`
- Digest now (forgets today's digest, then runs it; debug builds only): `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez digest_now true`
- Backup now (debug): `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez backup_now true`
- Queued reminder work and next run: `adb shell dumpsys jobscheduler | grep -A3 com.lattice.debug`
- Logs: `adb logcat -s DigestWorker CheckInReminderWorker SnoozeReceiver TimeChangeReceiver WM-WorkerWrapper`
- Open Today: `adb shell am start -n com.lattice.debug/com.lattice.MainActivity -a com.lattice.action.OPEN_TODAY`
- Open check-in: `adb shell am start -n com.lattice.debug/com.lattice.MainActivity -a com.lattice.shortcut.CHECK_IN`
- Time zone change reschedules (watch logcat / jobscheduler): change the zone in Settings (the `adb shell service call alarm …` transaction number differs between Android versions, so it is not given here)
- Reboot reschedules: `adb reboot`
- Permission off, the worker skips and posts nothing: `adb shell pm revoke com.lattice.debug android.permission.POST_NOTIFICATIONS`, run `digest_now`, then `adb shell pm grant com.lattice.debug android.permission.POST_NOTIFICATIONS`
- Check-in reminder: set its time 1-2 minutes ahead with no entry today; it arrives about then (Doze may delay it) and opens the check-in. Add an entry, set the time again: nothing arrives.
- Snooze: one item shows "Tomorrow" and "1 week"; several show "Snooze all until tomorrow".
