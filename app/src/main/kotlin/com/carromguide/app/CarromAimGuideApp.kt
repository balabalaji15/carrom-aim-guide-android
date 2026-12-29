package com.carromguide.app

import android.app.Application
import com.carromguide.app.data.SettingsStore
import com.carromguide.app.model.AimSession

class CarromAimGuideApp : Application() {
    lateinit var settingsStore: SettingsStore
        private set
    lateinit var session: AimSession
        private set

    override fun onCreate() {
        super.onCreate()
        settingsStore = SettingsStore(this)
        session = AimSession(settingsStore)
    }
}
