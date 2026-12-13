package com.example.nbanbe

import android.app.Application
import com.example.nbanbe.data.SettingsRepository
import com.example.nbanbe.engine.ExtensionUpdaterWorker
import com.example.nbanbe.engine.GeckoEngineManager

class NbanbeApplication : Application() {

    lateinit var settingsRepository: SettingsRepository
        private set

    lateinit var geckoEngineManager: GeckoEngineManager
        private set

    override fun onCreate() {
        super.onCreate()

        // GeckoView spawns separate child processes (:tab*, :gpu, :socket, etc.).
        // Never initialize WorkManager, DataStore, or GeckoRuntime inside child processes.
        if (getProcessName() != packageName) {
            return
        }

        settingsRepository = SettingsRepository(this)
        geckoEngineManager = GeckoEngineManager(
            context = this,
            settingsRepository = settingsRepository
        )
        ExtensionUpdaterWorker.schedulePeriodicUpdate(this)
    }
}
