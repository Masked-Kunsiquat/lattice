package com.lattice.core.ui.photos

import coil3.PlatformContext
import kotlinx.coroutines.CoroutineDispatcher
import okio.FileSystem
import org.koin.core.scope.Scope

/** The context Coil's loader builder needs: the application Context on Android, a singleton elsewhere. */
internal expect fun Scope.coilPlatformContext(): PlatformContext

/** Dispatchers.IO and FileSystem.SYSTEM are not in the common source set; every target supplies them. */
internal expect val photoIoDispatcher: CoroutineDispatcher

internal expect val photoFileSystem: FileSystem
