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
- **Old readable backups** (`readableBackups`, #195): offered for deletion only when the last backup was encrypted and an encrypted one is in the folder. Only files (never a folder) with names Lattice writes itself, and only in the folder the question named: one chosen meanwhile is left alone. Whatever changes the folder holds `oneAtATime`.
- **Sharing** (`BackupSharing`): always a new, encrypted backup, written to `cache/shared-backup`, the one folder `FileProvider` can hand out, each in a folder of its own: an old grant never reaches a newer backup. It is deleted by the next share, or at a start more than a day later.
- **To run one now,** in a debug build: `adb shell am start -n com.lattice.debug/com.lattice.MainActivity --ez backup_now true` (a periodic job cannot be forced early).
