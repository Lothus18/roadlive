package br.roadlive

import android.app.Application
import br.roadlive.diagnostics.AppLog
import dagger.hilt.android.HiltAndroidApp

@HiltAndroidApp
class RoadLiveApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppLog.init(this) // instala o UncaughtExceptionHandler global e o arquivo de log
    }
}
