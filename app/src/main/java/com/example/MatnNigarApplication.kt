package com.example

import android.app.Application
import com.example.data.local.CrashLogStore

/**
 * Installs the global uncaught exception logger at process startup.
 * Note: Firebase App Check is intentionally NOT initialized here; it is configured
 * in MainActivity.onCreate() with the launch Intent as required.
 */
class MatnNigarApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLogStore.install(this)
    }
}
