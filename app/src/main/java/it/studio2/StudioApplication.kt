package it.studio2

import android.app.Application

class StudioApplication : Application() {
    val container: AppContainer by lazy { AppContainer(this) }

    override fun onCreate() {
        super.onCreate()
        // Seed provider di default in un thread di background all'avvio
        Thread {
            kotlinx.coroutines.runBlocking { container.initialize() }
        }.start()
    }
}
