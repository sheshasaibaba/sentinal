package com.androidblocker.serious

import android.app.Application
import com.androidblocker.serious.di.AppContainer

class BlockerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
