package com.example.micromobility.di

import android.app.Application
import com.example.micromobility.ui.components.map.OsmMapInitializer

class MicromobilityApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        OsmMapInitializer.init(this)
        container = AppContainer(this)
    }
}