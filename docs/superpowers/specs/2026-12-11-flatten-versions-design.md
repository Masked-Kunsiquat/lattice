# Flatten schema and backup versions (design)

Status: approved by the owner 2026-12-11. Size: small change, one PR.

## Why

Lattice has no users yet, and nothing on the owner's phones needs to survive. The database (version 3) and the backup format (3) carry history that only exists because the app grew in steps: two migrations, three schema files, and import paths for format 1 and 2 JSON files. Removing it before release leaves less code to maintain, and the Daylio import gets one format to target.

## Goals

- Database version 1, built from the current entities, with no migrations.
- Backup format 1, read and written only as the export zip.
- App-default seeding still runs on a new database: 12 trackers, the built-in categories notes, likes and dislikes, and the built-in labels family, friend and work.

## Non-goals and anti-goals

- No downgrade or destructive fallback (`fallbackToDestructiveMigration*`). After release, a fallback like that would wipe real journals. The debug installs are uninstalled by hand instead.
- No reading of the old format 1, 2 or 3 files.
- No change to the photo file format: each file's own version byte (`01`) stays.
- Test-data seeding for smoke tests (a debug "sample data" hook) is out of scope. It is the next small piece.

## Approaches

1. **Restart at 1 (chosen by the owner).** The numbering is clean. Installs at version 3 won't open and must be uninstalled, and old backups are refused. Nothing real exists, so this is acceptable.
2. **Keep 3 as the baseline.** The cleanup is the same and existing installs keep working, but the history would start at 3. Not needed, since nothing has to survive.
3. **Keep reading old backups "just in case".** Rejected: it is exactly the compatibility code this change removes.

## Design

**Database**
- `LatticeDatabase` becomes `version = 1`.
- Delete `Migrations.kt` and move `seedPeopleMemory` next to the tracker seeding. `onCreate` is then its only caller.
- Delete `schemas/.../1.json`, `2.json` and `3.json`. The build exports a new `1.json`, which is committed.
- Delete `MigrationTest`. A test checks that a new database holds every seeded tracker, category and label. If an existing test already does this, keep it.
- Rule kept in CLAUDE.md: from now on, every schema change needs a real migration from 1 and a new committed schema file.

**Backup**
- `BACKUP_FORMAT_VERSION = 1`.
- `BackupCodec.decode` accepts only format 1:
  - a higher number gives the existing "made by a newer version, update Lattice" message;
  - any other number gives "no valid format version";
  - every list, `photos` included, is required.
- Delete the format 1/2 fill-in branches and the standalone-v3 refusal.
- `ZipBackupTransfer.prepareImport` accepts only a zip. A file that isn't a zip is refused with a plain message that it isn't a Lattice backup (export zip). The JSON-only staging path goes.
- `DocumentIo`'s open picker accepts `application/zip` and `application/octet-stream`. JSON and `text/plain` go.
- Delete `BackupRepositoryV2Test` and `V3Test`, or fold whatever they test that still applies into the current tests. Codec and transfer tests that feed old versions or bare JSON now expect a refusal.
- **Kept (Claude's call):** `replaceAll` still restores any missing built-in category or label, and `importApplied` keeps its "file rows plus restored built-ins" check. It is cheap protection against an edited file, and removing it would touch the crash-safe import code for no gain.

**Docs**
- CLAUDE.md's Room and Export/import sections drop the version history and describe version 1 and format 1.

**Owner step after merge**
- Uninstall "Lattice debug" (or clear its data) on both phones; their version-3 database won't open as version 1. Claude may do this on the S10. The S25 needs the owner's approval.

## Left to the builder

- Exact refusal wording for a non-zip import (plain, no jargon).
- Whether a test helper or fixture still needs format-specific JSON. Rewrite fixtures to format 1.
