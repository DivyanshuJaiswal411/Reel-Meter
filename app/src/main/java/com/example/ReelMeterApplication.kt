package com.example

import android.app.Application
import com.example.data.notifications.ReelMeterNotificationManager

class ReelMeterApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ReelMeterNotificationManager.ensureNotificationChannels(this)
    }
}
