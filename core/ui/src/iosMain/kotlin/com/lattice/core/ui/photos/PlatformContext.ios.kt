package com.lattice.core.ui.photos

import coil3.PlatformContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okio.FileSystem
import org.koin.core.scope.Scope

internal actual fun Scope.coilPlatformContext(): PlatformContext = PlatformContext.INSTANCE

// Dispatchers.IO is internal in the shared iOS metadata source set; Default is visible there (iOS has no photo store yet).
internal actual val photoIoDispatcher: CoroutineDispatcher = Dispatchers.Default

internal actual val photoFileSystem: FileSystem = FileSystem.SYSTEM
