# Encrypted backups (#195)

## Why

A backup is the only way back if the phone is lost, and today it is a plain zip: anyone who gets the file can read the journal and see the photos. So it can't safely be kept anywhere but the phone, which is the one place it doesn't help.

With this, a backup is safe to keep in a cloud folder, on a computer or on a USB stick. Only someone with the password or the recovery code can open it.

## Goals

- Backups locked with **a password you choose, plus a recovery code** as a spare key. Either one opens them (owner, 2026-12-24).
- The daily backup keeps running by itself and never asks for anything.
- Encryption is **offered clearly, not forced**. A plain export stays, behind a warning.
- Every backup made so far still restores.
- A backup can be opened **without Lattice**, with a free, well-known tool.
- A wrong password is told apart from a damaged file.

## Non-goals

- Changing how the journal is encrypted on the phone.
- Uploading anything. Lattice never gets the internet permission: a sync app, a cable or the share sheet carries the file.
- Passkeys. They could become a third way in later, never the only one (reasons on #195).
- Hiding that a file is a Lattice backup, its date or its size.

## Anti-goals (a failure even if everything else works)

- **A backup nobody can open:** a password saved with a typo, a code never shown, a file that was never checked.
- **A plain backup written while encryption is on,** for any reason, a damaged setting included.
- A password, code or key in a log, a crash report, a saved screen state or a file.
- A cut-off or altered backup restored as if it were whole.
- Cryptography we made up.

## Approaches

1. **The `age` format (chosen).** A [published format](https://c2sp.org/age) with its own free program for Windows, Mac and Linux, and libraries in several languages. Each file says how it was made, is checked piece by piece, and shows if it was cut short. The catch: a password can't share a file with a second key. We get around that with a small zip holding three age files (below).
2. **A format of our own** from standard parts, as the Aegis app does. One neat file, but we would have to design, document and defend it, and write the program that opens it elsewhere.
3. **A password-protected zip.** Opens everywhere, but one password only, so no recovery code, and the common kinds are weak or poorly supported.

**Tried on 2026-12-25** with a 20 MB trial file made by the library below. The official `age` 1.4.0 opened it with the password and with the code, byte for byte the same. It refused a wrong password, a file cut short and a file with one bit changed. On the S10 (2019): about 1.1 s to check a password, and about 28 MB encrypted per second.

## How it works

**One key, two locks.** When you turn encryption on, Lattice makes one long random *backup key* and locks a copy of it twice: once with your password, once with the recovery code. Backups are encrypted for that key. Opening either lock gives the key, and the key opens the backup.

age keys come in two halves: a **public half that can only lock**, and a secret half that opens. **The phone keeps only the public half and the two locked copies.** That is why the daily backup never asks, and why there is no secret on the phone to steal. This is better than the outline on #195, which kept the key on the phone.

**The file** is a zip, `lattice-backup-<date>-encrypted.zip` (`lattice-export-…` for an export), with four members in this order:

| Member | What it is |
|---|---|
| `lattice-encrypted-backup.txt` | Not encrypted. First line `lattice-encrypted-backup 1` (so Lattice knows at once what it has), then how to open it without Lattice |
| `key-password.age` | The backup key, locked with the password |
| `key-recovery-code.age` | The backup key, locked with the recovery code |
| `backup.zip.age` | An ordinary Lattice backup, exactly today's format, encrypted for the key |

The inside is unchanged, so `BACKUP_FORMAT_VERSION` stays 2, and what comes out of the lock is a normal backup Lattice can restore.

**Opening one without Lattice** (goes in the text file and the guide):

```
age -d -i key-password.age -o backup.zip backup.zip.age
```

It asks for the password. With `key-recovery-code.age` in place of `key-password.age` it asks for the code.

It needs age 1.3 or newer. Some Linux systems still ship an older one, so the text says where to get a current one. The unlocked key is never written to disk. This replaces the script promised on #195, because the tool already exists.

## Using it

### Turning it on (Backup & restore)

```
 Encrypt backups                      Step 1 of 2: password            Step 2 of 2: recovery code

 ⚠ Your backups can be read by        Password  [••••••••••••••] 👁     Keep this somewhere safe. It opens
   anyone who has the file.           Again     [••••••••••••••]        your backups if you forget the
                                                                        password. Lattice shows it once.
 [ Encrypt backups ]                  At least 12 characters. A few
                                      random words work well, or let       7K3M-9QXT-2VBH
                                      your password manager make one.      WN5R-C8JD-P4GF

                                      If you lose both the password     [ Copy ]
                                      and the recovery code, nobody     To go on, type its last four
                                      can open your backups.            characters:  [    ]
                                      [ Next ]                          [ Turn on encryption ]
```

- **Lattice proves it works before saying so.** Before anything is stored, it opens both locks with what was typed and shown, and checks that both give the same key.
- The password box is marked as a new password, so 1Password can offer to save it. That is never assumed: the code has its own Copy button, marked as sensitive so the clipboard preview hides it.
- Leaving before the end changes nothing. Screenshots are blocked on these pages, so the code doesn't end up in a photo backup.
- If a backup folder is set, an encrypted backup runs right away.

### Once it's on

```
 Automatic backup                                  Encryption
 ✓ Last backup: Dec 25, 2:10 PM · encrypted        ✓ On since Dec 25, 2026
   Folder: Documents/Lattice                       [ Check my password ]  [ Change password ]
 ⚠ 7 older backups here are not encrypted.         ⋮ New recovery code · Turn off
   [ Delete them… ]
```

- **Old plain backups:** offered only after an encrypted backup has worked, with a confirmation. Only files Lattice named itself in that folder are touched. The text reminds you about copies you put elsewhere.
- **Export** asks "Encrypted" (the default) or "Not encrypted", the second with today's warning.
- **Check my password** takes the password or the code and says whether it opens your backups. If that hasn't been done for six months, the card says so in one quiet line. No notification.

### Restoring

Pick a file as now. If it is encrypted, one box asks for "Password or recovery code". Then everything goes on as today, down to "Replace everything?".

- **Wrong:** "That doesn't open this backup. If you changed your password since it was made, try the old one, or the recovery code."
- **Damaged:** "This backup is damaged or incomplete." Nothing in the journal has changed.
- The code works in lower case, without dashes, and with O for 0 or I and L for 1.
- **On a new phone,** encryption then stays on with the same password and code, and Lattice says so. A phone that already has it on keeps its own.

### Changing things

| You want to | You need | What happens |
|---|---|---|
| Change the password | The current password or the code | New backups use the new password. The code still works. Older files keep the old password |
| Get a new recovery code | A password (the same or a new one) | A new key and code from now on. Older files keep the old ones. Use this if someone may have seen either one |
| Turn it off | A confirmation | New backups are plain. Existing files stay encrypted |
| Start again, both forgotten | Nothing: the journal is still on the phone | As a new code. The older encrypted files can't be opened |

## Rules for the builder

- **Fail closed.** That encryption is on, the public half and both locked copies live in one file in `noBackupFilesDir`, written through a temporary file and a rename. If the file exists but can't be read, exports and daily backups **fail with a visible reason** ("Set up encryption again"). They never fall back to plain.
- **The library** is [kage](https://github.com/android-password-store/kage) 0.8.0 or later (Apache 2.0 or MIT, Android 8 and up), which uses Bouncy Castle. All of it sits behind one small `BackupLock` in core/data's `javaSharedMain`, so the JVM tests run the shipped code and the library can be replaced: the format is a standard, so old files would still open.
- **Key type:** age's hybrid `MLKEM768-X25519`, the official tool's default. The older type opens too, but the tool then warns about future quantum computers.
- **Password hashing:** scrypt at 2^17, which needs 128 MB for about a second. It runs only when setting up, checking, changing or restoring, never in the daily run. The S10 allows an app 256 MB, so image caches are cleared first. If memory still runs out, setting up uses 2^16 and restoring says to close other apps and try again. When reading, anything over 2^17 is refused.
- **The recovery code** is 24 characters (0–9 and A–Z without I, L, O, U) from the system's secure random source: 120 bits, too many to guess. The dashes are part of what is locked, so the code as shown works in the age tool.
- **Limits:** the three small members are read with a 64 KB cap. The inside goes through today's import with every cap and check it has now. age confirms each 64 KB piece before the import sees it, and a missing end is an error.
- **Never kept:** the password, code and secret half are not in a saved state, a log or an exception's text. They are held only while in use.
- **Retention** counts encrypted and plain files together, newest seven by date.
- The Daylio import is not touched.

## How we'll know it's right

There is no formal audit of the library, and we can't buy one. This is what we do instead, all of it in CI:

1. **age's own published test files,** the deliberately broken ones included.
2. **The official age program, both ways:** it opens ours, and Lattice opens a backup it made. Its `age-inspect` must also call every member quantum-safe, so a library update can't quietly change the key type.
3. **Attacks on our own backups:** cut at many points, bits flipped, members swapped between two backups, missing, repeated or reordered, an oversized password setting, wrong and near-miss passwords and codes.
4. **Rules as tests:** with encryption on, nothing plain reaches the backup folder, a damaged setting included.
5. **Reading the part we use** (about 2,000 lines), above all where its random numbers come from. Already checked: every key, salt and nonce comes from the system's `SecureRandom`.
6. **A second reviewer** over the finished branch, looking only for ways to lose or leak a backup.
7. **On real phones:** the S10 for speed, memory and a restore; the owner's phone for 1Password; and a real encrypted backup opened on a computer with age.

## Building it

Four pull requests, each safe to ship alone:

1. **The lock** (core/data): make, open and check encrypted backups, with all the tests above. Nothing visible yet.
2. **Restore, then turn it on:** the password box on restore, setup, the daily backup, export, changing and turning off. The guide and the privacy page change with it.
3. **Getting it off the phone, by hand:** "Share a backup…" on the card, and removing the old plain ones.
4. **Getting it off the phone, by itself:** Android's own backup and phone-to-phone transfer (next section).

A clickable mockup of the setup and restore pages comes before the second one.

**App size:** the library and Bouncy Castle are about 7.4 MB before packaging. The first pull request measures what that adds to the app.

## My calls (say if you'd rather not)

- At least 12 characters, with no rules about symbols or digits. Length is what makes a password hard to guess.
- Typing the last four characters of the code is required. It is the one bit of friction, and it catches "I'll save it later".
- Encryption carries over to a new phone after a restore.
- The six-month line about checking your password is a line on that page only.

## Getting it off the phone (owner, 2026-12-25)

The owner would keep backups in Google Drive, and wants Android's own backup and phone-to-phone transfer switched on now that a copy can be opened elsewhere. **Neither needs the internet permission:** Lattice hands over a file, and Android or the Drive app carries it.

**Android's backup.** Today every folder is left out, because the journal's key can't leave the phone. That stays true for the journal, its photos and its settings. The one thing let in is a folder of encrypted backups that Lattice writes for this:

- **Phone to phone:** the full backup with photos. Android allows 2 GB there.
- **Google's cloud:** Android allows about 25 MB for each app, and one page of its documentation says 2 MB. If the full backup is over what fits, the cloud gets one **without photos**, and Lattice says so on the card and again when restoring from it.
- The daily run refreshes these files, only while encryption is on. Turning it off deletes them. They take about as much room as one more backup.
- **On the new phone** the files are there before Lattice first opens. With an empty journal it says "Your journal from your other phone is here", asks for the password or the code, and restores as usual. Until you restore it or say no, the daily run must not replace it.
- `android:allowBackup` becomes `true`, with rules that *include* only that folder. A test holds that nothing else can be in them. `CLAUDE.md`, `.coderabbit.yaml` and the privacy page change with it.

**Google Drive.** The share sheet and the save dialog already reach it. To find out: whether Drive lets an app keep updating one file it was given, which would make a daily copy there possible. A folder in Drive can't be chosen, as far as we know.

**To check before promising anything:** the real cloud limit; that Samsung's Smart Switch carries the folder; a transfer with Android's test commands on the S10; and the whole move with an invented journal.

**Checked on the S10, 2026-12-25,** with invented data:

- The rules hold: a transfer took only the whole backup, the cloud test only the one made for the cloud.
- The whole move works with Android's offline test transport: back up, uninstall, install, and Lattice opens with the page above and restores everything, encryption included.
- A file over the limit is refused, **and the earlier good copy no longer restores** (test transport). So Lattice holds itself to 24 MB, or less if Android reports a lower limit, and never offers more.
- **Still open:** Google's real limit (the S10 has no Google account), a transfer between two real phones (Google's test mode only does the sending half), and Smart Switch.
