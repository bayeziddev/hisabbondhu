package com.hisabbondhu.app

import androidx.work.Configuration
import androidx.work.WorkManager
import kotlinx.coroutines.runBlocking

/** Robolectric starts the application before WorkManager's own initializer has run. */
class TestHisabApp : HisabApp() {
    override fun onCreate() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(this, Configuration.Builder().build())
        super.onCreate()
        // The settings live in one object for the whole test run: forget what the test before has saved.
        runBlocking { container.settings.clearAll() }
    }
}
