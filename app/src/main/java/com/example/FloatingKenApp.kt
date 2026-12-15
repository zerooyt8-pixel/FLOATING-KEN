package com.example

import android.app.Application
import com.example.data.FloatingKenPreferencesRepository
import com.example.data.InstalledAppsRepository
import com.example.data.floatingKenDataStore

class FloatingKenApp : Application() {

    lateinit var preferencesRepository: FloatingKenPreferencesRepository
        private set

    lateinit var installedAppsRepository: InstalledAppsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        preferencesRepository = FloatingKenPreferencesRepository(applicationContext.floatingKenDataStore)
        installedAppsRepository = InstalledAppsRepository(
            context = applicationContext,
            preferencesRepository = preferencesRepository,
        )
        installedAppsRepository.startWatchingPackages()
        installedAppsRepository.refreshInstalledApps()
    }

    override fun onTerminate() {
        installedAppsRepository.stopWatchingPackages()
        super.onTerminate()
    }
}
