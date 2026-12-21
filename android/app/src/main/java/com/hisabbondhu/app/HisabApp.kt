package com.hisabbondhu.app

import android.app.Application
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.hisabbondhu.app.sync.Notifications

open class HisabApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.usage.watchCrashes()
        Notifications.createChannels(this)
        container.scheduler.schedulePeriodic()
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) {
                container.appLock.onAppShown()
                container.usage.onAppShown()
            }

            override fun onStop(owner: LifecycleOwner) {
                container.appLock.onAppHidden()
                container.usage.onAppHidden()
            }
        })
    }
}
