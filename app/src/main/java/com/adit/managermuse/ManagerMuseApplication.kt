package com.adit.managermuse

import android.app.Application
import android.util.Log
import android.webkit.WebView

/** Assign each Muse process its own WebView storage before WebView is initialized. */
class ManagerMuseApplication : Application() {
    var isolatedMuseSlot: Int? = null
        private set

    override fun onCreate() {
        super.onCreate()
        val process = Application.getProcessName()
        val slot = (1..5).firstOrNull { process == "$packageName:muse_slot_$it" } ?: return
        try {
            WebView.setDataDirectorySuffix("muse_slot_$slot")
            isolatedMuseSlot = slot
        } catch (error: IllegalStateException) {
            Log.e("ManagerMuseNative", "WebView storage initialization failed for slot $slot")
        }
    }
}
