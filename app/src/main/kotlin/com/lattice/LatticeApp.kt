package com.lattice

import android.app.Application
import com.lattice.di.allModules
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

/** The Application class. Starts Koin with [allModules]. */
class LatticeApp : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@LatticeApp)
            modules(allModules)
        }
    }
}
