package com.lattice.core.ui.di

import coil3.ImageLoader
import com.lattice.core.data.photos.PhotoStore
import com.lattice.core.ui.photos.PhotoMemory
import com.lattice.core.ui.photos.coilPlatformContext
import com.lattice.core.ui.photos.createPhotoImageLoader
import org.koin.dsl.module

/** UI-layer definitions: the single photo [ImageLoader] (memory cache only, decrypts through [PhotoStore]). */
val uiModule = module {
    single<ImageLoader> { createPhotoImageLoader(coilPlatformContext(), get<PhotoStore>()) }
    single { PhotoMemory { get<ImageLoader>().memoryCache?.clear() } }
}
