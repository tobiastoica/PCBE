package com.example.micromobility.ui.components.map

import android.content.Context
import org.osmdroid.config.Configuration
import java.io.File

object OsmMapInitializer {
    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val appContext = context.applicationContext
            Configuration.getInstance().apply {
                userAgentValue = "MicromobilityApp/1.0 (${appContext.packageName})"
                osmdroidBasePath = File(appContext.cacheDir, "osmdroid")
                osmdroidTileCache = File(appContext.cacheDir, "osmdroid/tiles")
            }
            initialized = true
        }
    }
}