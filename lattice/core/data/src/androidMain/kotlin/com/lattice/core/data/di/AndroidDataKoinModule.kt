package com.lattice.core.data.di

import com.lattice.core.data.backup.BackupRows
import com.lattice.core.data.backup.BackupTransfer
import com.lattice.core.data.backup.ZipBackupTransfer
import com.lattice.core.data.daylio.JavaZipWalker
import com.lattice.core.data.daylio.ZipWalker
import com.lattice.core.data.db.LatticeDatabase
import com.lattice.core.data.db.getDatabase
import com.lattice.core.data.photos.AndroidPhotoStore
import com.lattice.core.data.photos.BitmapPhotoProcessor
import com.lattice.core.data.photos.PhotoCipher
import com.lattice.core.data.photos.PhotoFiles
import com.lattice.core.data.photos.PhotoKey
import com.lattice.core.data.photos.PhotoKeyStore
import com.lattice.core.data.photos.PhotoMaintenance
import com.lattice.core.data.photos.PhotoProcessor
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.data.photos.PhotoSwap
import com.lattice.core.data.time.AppClock
import java.io.File
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.binds
import org.koin.dsl.module
import shared.backup.BackupEncryption
import shared.backup.ExportLocks
import shared.backup.StoredBackupEncryption
import shared.meaning.GteSmall
import shared.meaning.TextModelSource

/** Android-only data-layer definitions: the SQLCipher-encrypted database and its DAOs, the encrypted photo files and the zip export/import. */
val androidDataModule = module {
    single<LatticeDatabase> { LatticeDatabase.getDatabase(androidContext()) }
    single { get<LatticeDatabase>().journalDao() }
    single { get<LatticeDatabase>().peopleDao() }
    single { get<LatticeDatabase>().trackerDao() }

    single { PhotoKeyStore(androidContext()) }.bind<PhotoKey>()
    single { PhotoCipher(get<PhotoKey>()) }
    single { PhotoFiles(androidContext().filesDir, get<AppClock>()) }
    single<PhotoProcessor> { BitmapPhotoProcessor() }
    single<PhotoStore> {
        val maintenance = get<PhotoMaintenance>()
        AndroidPhotoStore(get(), get(), get(), maintenance::awaitReady, maintenance::hasPendingSwap)
    }
    // The swap asks the rows lazily: the database is only opened when recovery needs it.
    single { PhotoSwap(androidContext().filesDir, get<AppClock>()) { get<BackupRows>().photoFileNames() } }
    // Lazy rows: building this must not open the database (a lost key would throw here).
    single { PhotoMaintenance(get(), get(), photoFileNames = { get<BackupRows>().photoFileNames() }) }
    single<TextModelSource> { GteSmall(androidContext()) }
    single<ZipWalker> { JavaZipWalker() }
    single<DaylioPhotosReady> {
        val maintenance = get<PhotoMaintenance>()
        DaylioPhotosReady {
            maintenance.awaitReady()
            !maintenance.hasPendingSwap()
        }
    }
    single<BackupTransfer> {
        val clock = get<AppClock>()
        val keys = get<PhotoKeyStore>()
        val maintenance = get<PhotoMaintenance>()
        ZipBackupTransfer(
            rows = get<BackupRows>(),
            files = get(),
            cipher = get(),
            processor = get(),
            renewKeyIfUnusable = { keys.replaceUnusable(clock.now().toEpochMilliseconds()) },
            swap = get(),
            clock = clock,
            awaitReady = maintenance::awaitReady,
            locks = get<ExportLocks>(),
        )
    }
    single { StoredBackupEncryption(File(androidContext().noBackupFilesDir, "backup.locks"), get<AppClock>()) } binds
        arrayOf(BackupEncryption::class, ExportLocks::class)
}

/**
 * The Android data layer: [commonDataModule] plus [androidDataModule].
 *
 * Declared after [androidDataModule]: top-level vals in one file initialize in order.
 */
val dataModule = module {
    includes(commonDataModule, androidDataModule)
}
