package com.supernova.assistant

import android.app.Application
import android.os.Build
import com.supernova.assistant.core.EventLog

class NovaApp : Application() {
    override fun onCreate() {
        super.onCreate()
        EventLog.init(this)
        com.supernova.assistant.core.ChatHistory.init(this)
        com.supernova.assistant.core.DiaryStore.init(this)
        EventLog.add(
            "PHONE",
            "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        )
    }
}
