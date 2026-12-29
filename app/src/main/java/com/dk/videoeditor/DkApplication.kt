package com.dk.videoeditor

import android.app.Application

class DkApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        com.dk.videoeditor.crash.CrashLog.install(this)
    }
}
