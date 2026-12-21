package com.hisabbondhu.app

import androidx.work.Configuration
import androidx.work.WorkManager

/** Robolectric starts the application before WorkManager's own initializer has run. */
class TestHisabApp : HisabApp() {
    override fun onCreate() {
        if (!WorkManager.isInitialized()) WorkManager.initialize(this, Configuration.Builder().build())
        super.onCreate()
    }
}
