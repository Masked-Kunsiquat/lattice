package com.lattice.core.ui.photos

import android.content.Context
import coil3.PlatformContext
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okio.FileSystem
import org.koin.core.scope.Scope

internal actual fun Scope.coilPlatformContext(): PlatformContext = get<Context>()

internal actual val photoIoDispatcher: CoroutineDispatcher = Dispatchers.IO

internal actual val photoFileSystem: FileSystem = FileSystem.SYSTEM
