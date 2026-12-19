package com.sentinel.app

import android.app.Application
import com.sentinel.app.di.AppContainer

class BlockerApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
