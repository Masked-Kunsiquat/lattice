# Troubleshooting

## "Can't open your journal"

Your journal is encrypted with a key that never leaves the phone. This screen means the key is missing or doesn't fit. That happens after moving to a new phone or restoring the device.

1. Tap **Try again**. Sometimes the phone's key store is only unavailable for a moment.
2. If it keeps happening, choose **Start fresh** and [restore a backup](backups.md#restore-a-backup).

Starting fresh sets the old journal aside on the phone. It isn't deleted, but it can't be opened without its key.

## Backups have stopped

Open **Settings → Backup & restore**.

- **"Backup folder no longer available":** the folder was moved or deleted, or Lattice lost access to it. Choose it again.
- **"Automatic backups have stopped":** none has worked for three days. Check that the phone has free space and that the folder still exists, then export a file by hand to see whether that works.
- **"Lattice can't read its encryption settings":** tap **Set up again** and choose a password. Until then no daily backups are made, so that none is ever written unencrypted by mistake. You can still export one by hand and pick **Not encrypted**.

Automatic backups wait while the battery is low.

## An encrypted backup won't open

A backup keeps the password it was made with. If you've changed yours since, try the old one, or the recovery code you had at the time. If Lattice says the file is damaged, the password isn't the problem: try another copy, or the backup from another day.

"Your phone is short of memory" means just that: checking a password takes a lot of memory for a moment. Close other apps and try again.

## "Some photos are still being restored"

A restore stopped before every photo was in place. Restart Lattice, and it carries on by itself. Until it's done, you can't add photos or export.

## "This photo can't be opened"

Lattice couldn't read the photo's file. Restart Lattice first. If the message stays, a [backup](backups.md) made while the photo still opened has a good copy.

## Reminders don't come

1. Open **Settings → Reminders** and check that the reminder is on and the digest isn't paused.
2. If it says notifications are off for Lattice, tap **Open settings** there and allow them.
3. Some phones stop apps in the background to save power. Look in Android's settings for Lattice's battery use, and allow it to run without limits.

A digest with nothing due sends nothing, and the check-in reminder stays quiet on a day you've already written something.

## An update won't install

Android refuses an update that is signed with another key or is older than what you have.

- Check that the file came from [Lattice's releases](https://github.com/Masked-Kunsiquat/lattice/releases), and [check its signature](install.md#check-the-download).
- You can't go back to an older version without uninstalling, which deletes your journal. A backup from the newer version may not open in the older one.

## "This export was made by a newer version of Lattice"

Update Lattice on this phone, then import again.

## Insights is empty

It needs a few weeks. A row takes at least 14 days with something and 14 without it, and a clear difference between them. [More about Insights](insights.md).

## Something else

[Open an issue on GitHub](https://github.com/Masked-Kunsiquat/lattice/issues). Issues are public, so please don't include anything from your journal, and check screenshots for names.
