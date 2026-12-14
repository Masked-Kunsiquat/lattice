# Raw database key: design

**Problem.** The first visit to each screen after a cold start takes 2–3 s on the owner's S25 Ultra. A revisit is instant.

The database is keyed by passing SQLCipher our 32 random bytes as a *passphrase*. For a passphrase, SQLCipher runs PBKDF2 with 256,000 iterations every time it opens a connection. That costs about 560 ms per connection on a Galaxy S10.

Room's WAL pool grows when a screen issues several reads at once, and it opens the new connections one after another. Measured with a key hook on the S10:

| Step | Connections opened |
|---|---|
| Cold start | 1 |
| First People visit | 3 more |
| First person page | 3 more |
| A revisit | 0 |

The `scratch/search-probe` branch holds the probes.

Key stretching protects a human password against guessing. Our key is 256 random bits, so stretching it adds no security and only costs time.

**Goal.** Every connection opens without key derivation, on every install, the owner's existing journal included. No data is lost, no new secret is introduced, and recovery behaves as it does today.

**Non-goals.**
- Changing the key material, the Keystore wrapping, `db.key`, the photo key, or the backup format.
- Shrinking the connection pool.

## Approaches

1. **Raw key (chosen).** Hand SQLCipher the same 32 bytes as a raw key: the blob literal `x'<64 hex>'`. SQLCipher then uses the bytes directly and skips PBKDF2 ([Zetetic: random values as keys](https://discuss.zetetic.net/t/technical-guidance-using-random-values-as-sqlcipher-keys/3715)). An existing file needs a one-time `PRAGMA rekey` to the raw form ([Zetetic: passphrase to raw key](https://discuss.zetetic.net/t/moving-from-passphrase-to-raw-key-format/4047)).
   - Every connection becomes cheap.
   - Start-up gets about 0.5 s faster.
2. **Open the whole pool at start-up in the background.** No file change. But the same total CPU is paid on every launch: up to about 4 s on the S10, serialized. A screen opened early still waits.
3. **Lower `kdf_iter`.** This needs the same rekey as approach 1 and still pays some derivation, so it has no advantage.

## Design

- **The key.** The raw key is `x'` + lowercase hex of the existing 32 bytes + `'`, passed as its ASCII bytes to `SupportOpenHelperFactory`. The `db.key` file and its format are unchanged.
  - Every array holding the key or its hex is zeroed after use. `SupportOpenHelperFactory` zeroes the array it is given.
- **Open order, with no marker file.** In `getDatabase`, before Room is built, `RawKeyMigration.ensure(file, keyBytes)` runs on the caller's thread. `MainActivity` already opens the database on `Dispatchers.IO` behind the plain surface.
  1. If no database file exists, do nothing. A new database is created with the raw key.
  2. Open the file with the raw key and read `PRAGMA user_version`. If that works, the file is already migrated. This check is fast: a wrong key fails at the HMAC of page 1, with no KDF.
  3. If it fails with "file is not a database", open with the legacy passphrase. If that works:
     - Checkpoint the WAL (`PRAGMA wal_checkpoint(TRUNCATE)`).
     - Copy the file to `lattice.db.pre-rawkey.tmp`, sync it, and rename it to `lattice.db.pre-rawkey`, so a copy under the final name is always complete. The copy is still encrypted with the old key.
     - Run `PRAGMA rekey = "x'…'"`, close, and re-open with the raw key to confirm.
     - Delete the copy only after that confirmation succeeds.
     - If the confirmation fails, put the copy back over the file, then fall through to step 4.

     At start-up, a leftover `.tmp` copy is always deleted. A leftover `.pre-rawkey` is deleted if the file opens with either key, and restored only if the file opens with neither.
  4. If both fail, rethrow the legacy error. `isUnopenableDatabase` then shows the key-lost screen, exactly as today.
- **Crash safety.** SQLCipher rekeys in place inside one write transaction (to verify, below). An interrupted rekey therefore leaves either the old key or the new one. Because the open order tries both forms, either state opens and needs no marker.
- **WAL.** Rekey runs on a single connection that the migration opens itself, before Room's pool exists. If SQLCipher refuses rekey in WAL mode, the migration switches `journal_mode` to DELETE, rekeys, and leaves it. Room puts WAL back when it opens.
- **Unchanged.**
  - Backups, export and import are logical copies, not the file.
  - `LostDatabaseRecovery` and `DatabaseKeyStore`.
  - JVM and iOS, which have no SQLCipher.

## To verify first (device tests, S10)

- The exact raw-key byte form that sqlcipher-android 4.21.0 accepts through `SupportOpenHelperFactory`, and that a raw-keyed connection opens in tens of milliseconds.
- `PRAGMA rekey` with a raw key: that it is transactional, and how it behaves in WAL mode.

## Tests

Device tests (`EncryptedDatabaseTest`, `connectedAndroidDeviceTest`):
- A database created with the legacy passphrase migrates, and every row survives.
- The next open uses the raw key without a rekey.
- A fresh install creates a raw-keyed database.
- A wrong key still raises the key-lost path, with nothing renamed or deleted.
- An already-migrated file stays as it is.
- The time to open a further connection is logged, not asserted.

## Rollout

1. On the S10, install a build of `main`, seed sample data, then install the new build. Check that the journal is intact, that first visits are fast (with the key hook), and that a further launch does not rekey again.
2. On the S25, release build only: the owner first exports a fresh backup from Data, then installs. The certificate is checked against hangr's as always.
3. If the S25 shows the key-lost screen, do **not** choose "Start fresh". Report it. Either the rekey never committed, or `lattice.db.pre-rawkey` still holds the journal under the old key. The fresh export is the last resort.
