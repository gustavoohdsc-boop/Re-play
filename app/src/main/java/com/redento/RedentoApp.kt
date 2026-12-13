package com.redento

import android.app.Application
import kotlinx.coroutines.*
import com.yausername.youtubedl_android.YoutubeDL
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class RedentoApp : Application() {
    override fun onCreate() {
        super.onCreate()
        com.redento.data.ExtractorMaintenance.schedule(this)
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try { YoutubeDL.init(this@RedentoApp) } catch (error: Exception) { android.util.Log.w("Redento", "Inicialização do extrator adiada", error) }
        }
    }
}
class RedentoFiles : androidx.core.content.FileProvider()
