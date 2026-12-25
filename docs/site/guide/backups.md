# Backups and moving phones

Your journal exists in one place: your phone. If the phone is lost or breaks, or you uninstall Lattice, a backup is the only way back. Android's own backup leaves Lattice out [on purpose](../privacy.md#why-androids-backup-leaves-it-out).

Everything here is in **Settings → Backup & restore**.

!!! warning "Backup files are not encrypted"
    Anyone who opens the file can read your journal and see your photos. Keep it somewhere private.

## Back up every day

1. Tap **Choose backup folder** and pick one.
2. That's all. About once a day, Lattice saves `lattice-backup-<date>.zip` there and keeps the newest seven. It never touches your other files.

A folder on the phone doesn't help if the phone is lost, so copy the files somewhere else now and then.

The page shows when the last backup worked. If none has worked for three days, it says so there and in Settings.

## Export a backup

Tap **Export to file** and choose where to save `lattice-export-<date>.zip`. Do this before you update, change phones or uninstall.

## What's inside

Entries, check-ins, photos, trackers, people and everything on their pages.

**Not inside:** your settings (reminders, mood faces, suggestions, the backup folder) and snoozed reminders.

A photo that can't be read is left out, and Lattice tells you how many.

## Restore a backup

!!! danger "Restoring replaces everything"
    Everything in Lattice now is deleted and replaced by the backup. Export first if you want to keep it.

1. Tap **Import from file** and choose a `lattice-export` or `lattice-backup` file.
2. Read the question. It shows what the backup holds, and warns you if photos you have now would be removed.
3. Confirm. Lattice restarts when it's done.

A damaged or incomplete file is refused, and nothing changes. A backup from an older version works in a newer one. The other way round, Lattice asks you to update first.

A backup can be at most 2 GB.

## Move to a new phone

1. On the old phone, **export** a backup.
2. Copy the file to the new phone.
3. [Install Lattice](install.md) there, and **import** the file.
4. Set your reminders and backup folder again.
5. Look through your journal on the new phone before you erase the old one.

Copying apps from phone to phone does not bring your journal along.
