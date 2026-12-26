# Backups and moving phones

Your journal exists in one place: your phone. If the phone is lost or breaks, or you uninstall Lattice, a backup is the only way back. Android's own backup helps only once you [encrypt your backups](#encrypt-your-backups).

Everything here is in **Settings → Backup & restore**.

!!! warning "Backup files are not encrypted until you say so"
    Anyone who opens the file can read your journal and see your photos. [Encrypt your backups](#encrypt-your-backups), or keep them somewhere private.

## Back up every day

1. Tap **Choose backup folder** and pick one.
2. That's all. About once a day, Lattice saves `lattice-backup-<date>.zip` there (`lattice-backup-<date>-encrypted.zip` if you encrypt them) and keeps the newest seven. It never touches your other files.

A folder on the phone doesn't help if the phone is lost, so [keep a copy somewhere else](#keep-a-copy-off-your-phone) too.

The page shows when the last backup worked. If none has worked for three days, it says so there and in Settings.

## Encrypt your backups

An encrypted backup opens only with your password or your recovery code, so it's safe to keep in the cloud, on a computer or on a USB stick.

1. Tap **Encrypt backups** and choose a password of at least 12 characters. A few random words work well, or let your password manager make one.
2. Save the **recovery code**. It opens your backups if you forget the password, and Lattice shows it only once.
3. Type the code's last four characters to show you have it, then tap **Turn on encryption**.

From then on the daily backup is encrypted and never asks for the password. An export asks each time whether to encrypt it. Backups you made before stay as they are. Once an encrypted one is in your backup folder, the page offers to delete the older ones there: tap **Delete them…**. Copies you put somewhere else are yours to delete.

!!! danger "Nobody can reset these for you"
    If you lose both the password and the recovery code, your encrypted backups can't be opened, not even by Lattice. Your journal on the phone isn't affected: turn encryption off and set it up again.

### Android keeps a copy too

Once encryption is on, Lattice also makes an encrypted backup every day for Android itself to carry. You don't need a backup folder for it.

- **When you move to a new phone,** it can come along with your apps, photos included.
- **If your phone backs up to Google,** a copy goes to your Google account. Google takes only about 25 MB for each app, so if your journal is larger, that copy has no photos. In the rare case that it is too large even then, the copy there is an older one, or there is none. The page tells you.

There is only ever one of each, and Android decides when it goes. Not every phone's copying tool may bring it along, either. So keep your own backups as well.

If your old phone runs Android 8, it can only send the copy made for Google, which may have no photos.

### Later

On the same page:

| To | Tap | What happens |
|---|---|---|
| Get a copy off the phone | **Share a backup…** | Lattice makes a new encrypted backup and asks which app to send it to: Google Drive, for example |
| See that you still know it | **Check my password** | Nothing changes |
| Change the password | **Change password** | New backups use the new one. Older files keep the password they were made with. Your recovery code stays the same |
| Replace the recovery code | **⋮ → New recovery code** | New backups use the new code. Older files keep the old one |
| Stop encrypting | **⋮ → Turn off encryption** | New backups can be read by anyone who has the file. The encrypted ones stay encrypted |

If the page says Lattice can't read its encryption settings, no backups are made until you tap **Set up again**. It never makes a readable one instead, unless you pick **Not encrypted** for an export yourself.

## Keep a copy off your phone

Lattice can't upload anything: it has no internet access. Another app can do it for you. [Encrypt your backups](#encrypt-your-backups) first, so the place you send them to can't read them.

- **By hand:** tap **Share a backup…** and pick Google Drive, or any app that takes files.
- **By itself:** use an app that uploads a folder on a schedule, and point it at your backup folder. FolderSync is one, and works with many cloud services. Let it copy one way only, from the phone to the cloud.

The Google Drive app can't watch a folder for you. If the phone's folder is ever emptied by mistake, a one-way copy may empty the one in the cloud too, so keep older versions there if your service offers that.

## Export a backup

Tap **Export to file** and choose where to save `lattice-export-<date>.zip`. Do this before you update, change phones or uninstall.

## What's inside

Entries, check-ins, photos, trackers, people and everything on their pages.

**Not inside:** your settings (reminders, mood faces, suggestions, the backup folder) and snoozed reminders. An encrypted backup also carries its own password and code to the phone you restore it on (see [below](#restore-a-backup)).

A photo that can't be read is left out, and Lattice tells you how many.

## Restore a backup

!!! danger "Restoring replaces everything"
    Everything in Lattice now is deleted and replaced by the backup. Export first if you want to keep it.

1. Tap **Import from file** and choose a `lattice-export` or `lattice-backup` file.
2. If it's encrypted, type its password or recovery code. The code can be in lower case and without the dashes. A backup keeps the password it was made with, even if you changed yours since.
3. Read the question. It shows what the backup holds, and warns you if photos you have now would be removed.
4. Confirm. Lattice restarts when it's done.

If encryption was off on this phone, restoring an encrypted backup turns it on with that backup's password and code.

A damaged or incomplete file is refused, and nothing changes. A backup from an older version works in a newer one. The other way round, Lattice asks you to update first.

A backup can be at most 2 GB.

## Open an encrypted backup without Lattice

You don't need Lattice, or even a phone. Encrypted backups use [age](https://github.com/FiloSottile/age), a free program with a published file format. Get version 1.3 or newer, unzip the backup, and run this in its folder:

```bash
age -d -i key-password.age -o backup.zip backup.zip.age
```

It asks for the password. To use the recovery code, put `key-recovery-code.age` in place of `key-password.age` and type the code in capitals, with its dashes. The `backup.zip` you get is an ordinary backup that anyone can read, so delete it when you're done.

## Move to a new phone

### If your backups are encrypted

1. On the old phone, open **Settings → Backup & restore** and check the **Encryption** card. It should say Android can bring your journal along, and from which day. If it says there is no copy yet, wait until there is.
2. Set up the new phone, and choose to copy your apps and data from the old one.
3. [Install Lattice](install.md) if it isn't there yet, and open it. It says **Your journal is here**.
4. Tap **Open my journal** and type your password or recovery code.
5. Set your reminders and backup folder again.
6. Look through your journal and its photos on the new phone before you erase the old one.

If Lattice opens with an empty journal instead, nothing was brought along. Use the steps below.

### With a file

1. On the old phone, **export** a backup.
2. Copy the file to the new phone.
3. [Install Lattice](install.md) there, and **import** the file. If it's encrypted, have its password or recovery code at hand.
4. Set your reminders and backup folder again.
5. Look through your journal on the new phone before you erase the old one.

Copying apps from phone to phone brings your journal along only if your backups are encrypted.
