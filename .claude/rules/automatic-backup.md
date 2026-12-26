---
paths:
  - "app/**/backup/**"
  - "features/settings/**/*Backup*"
  - "features/settings/**/Data*.kt"
---

# Automatic backup

`app/.../backup`: `BackupFolderStore` (implements `AutoBackupSettings` from features/settings: a DataStore, plus the persistable SAF permission and the job through `BackupFolderSystem`), `BackupScheduler` (unique periodic work `lattice-auto-backup`, 24 h, battery not low, `UPDATE`) and `BackupWorker` (Koin `workerOf`; `workManagerFactory()` in `LatticeApp`, `WorkManagerInitializer` removed in the manifest).

- **A run** exports once through `BackupTransfer` to a `.tmp`, then renames it to `lattice-backup-<AppClock.today()>.zip`, or `…-encrypted.zip` (the run fails if the export did not come out as the name says); if the rename fails, however it does, the completed `.tmp` is copied into the final name (`BackupFolder.writeBackup`, tested against a folder in memory).
- **A completed `.tmp`** (its name is kept as `finished_tmp`) is deleted only after a copy succeeded or once a newer one is complete, never the newest. Any other leftover `.tmp` goes at the start of a run.
- **Retention:** `filesToDelete` keeps the newest 7 by the date in the name, counting `.zip`, `-encrypted.zip` and the `.json` files older versions wrote together, and ignores everything else.
- **The folder can change during a run,** so a run names the folder it used: `recordSuccess`, `recordFailure` and `markLost` do nothing for a folder that is no longer the chosen one. A folder change holds a mutex from the settings write to the job being queued or cancelled, and cannot be cancelled in between.
- **What it records:** the photos the last run left out, whether it was encrypted, when the folder was chosen (`folderSetAt`) and when a run last gave up (`lastFailure`: after `MAX_ATTEMPTS`, a backup too large to restore, or encryption settings that can't be read).
- **One run at a time** in the process: `backUpNow` (after encryption was set up or changed) runs beside the daily job, and each would delete the other's `.tmp`.
- **Stopped** (`backupStopped`): a folder is set and nothing has succeeded for over 3 days (`STALE_BACKUP_AFTER`). The backup page says so, and Settings' "Backup & restore" row reads "Backups stopped".
- **A lost permission or folder** clears the folder, cancels the work and flags it. A damaged settings file becomes the same "folder lost" state (`damagedAutoBackupSettings`).
- **Old readable backups** (`readableBackups`, #195): offered for deletion only when the last backup was encrypted and left out no photos, and an encrypted one is in the folder. Only files (never a folder) with names Lattice writes itself, and only in the folder the question named: one chosen meanwhile is left alone. Whatever changes the folder holds `oneAtATime`.
- **Sharing** (`BackupSharing`): always a new, encrypted backup, written to `cache/shared-backup`, the one folder `FileProvider` can hand out, each in a folder of its own: an old grant never reaches a newer backup. It is deleted by the next share, or at a start more than a day later.
- **To run one now,** in a debug build: `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez backup_now true` (a periodic job cannot be forced early).

## What Android carries (#195)

`PhoneBackupFiles`, driven by `AndroidPhoneBackup` (settings' `PhoneBackup`) and the daily `PhoneBackupWorker`, which needs no backup folder and fails apart from `BackupWorker`. Only while backups are encrypted; turning that off deletes the files.

- **`files/phone-backup/` is the one thing Android may copy:** `transfer/` for a move to another phone (always whole), `cloud/` for the Google account (without photos when the whole is over the limit). The rule files in `res/xml` and `res/xml-v28` *include* those folders; `PhoneBackupRulesTest` holds that nothing else is in them, since a missing or empty section takes everything. **The receiving phone applies its own rules too,** and drops what they don't name, so `device-transfer` names both: Android 8 can't tell a transfer from the cloud and sends only `cloud/`.
- **Never offer Android a file over its limit:** on its test transport a refused backup also cost the earlier good one. `CLOUD_LIMIT` is 24 MB (the documentation says 25 MB, and 2 MB in one place), or what `PhoneBackupAgent` was told, if less. If even the one without photos doesn't fit, the earlier one stays (`GoogleCopy.OLDER`), unless it is over the limit itself.
- **A worse copy does not replace a better one at once:** one that lacks photos the earlier one has waits 7 days (`KEEP_BETTER_DAYS`), and the card says so. Over 2 GB only the one without photos is made. Nothing new for over 3 days shows as `phoneStopped`.
- **`about.txt`** beside each backup holds its day, a fingerprint of the file, and what it lacks. It only informs, and one about another file is ignored.
- **Files are put in place by one rename,** from drafts in `noBackupFilesDir`: Android can run its backup at any moment.
- **Arrived or our own:** `phone-backup.note` in `noBackupFilesDir`, which never travels. Files without a note came from another phone (or from before a reinstall): they wait, and nothing replaces or deletes them until the owner restores them (`restored`) or starts empty or restores another file (`decline`, after which the first new backup replaces them). `MainActivity` opens `ArrivedBackupScreen` while they wait, and the restore card offers them until they are gone. "Start fresh" after a lost key deletes the note first, so the last good backup is offered instead of being replaced by an empty one, and stops the folder's daily backup (`stopAfterJournalLost`), which would push the good ones out.
- **Restricted mode:** while Android copies or restores the files it runs the process without `LatticeApp`, so `PhoneBackupAgent` uses nothing of Koin's. The manifest property's name must be exactly `PackageManager.PROPERTY_USE_RESTRICTED_BACKUP_MODE`: Android ignores any other.
- **To try it:** `backup_now` as above, then on a phone without a Google account `bmgr enable true`, `bmgr transport com.android.localtransport/.LocalTransport`, `bmgr backupnow com.lattice.debug`, uninstall and install. Put the transport and `bmgr enable` back after.
