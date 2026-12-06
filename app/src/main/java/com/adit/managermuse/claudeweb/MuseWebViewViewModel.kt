package com.adit.managermuse.claudeweb

import android.app.Application
import androidx.lifecycle.AndroidViewModel

/**
 * Memegang MuseWebViewManager supaya WebView yang sudah dibuka tetap hidup
 * selama aplikasi berjalan (misalnya saat tablet diputar), dan dilepas
 * saat ViewModel dibersihkan. Data login tidak ikut hilang: sesi tetap
 * tersimpan di profil WebView tiap slot.
 */
class MuseWebViewViewModel(application: Application) : AndroidViewModel(application) {
    val manager = MuseWebViewManager(application.applicationContext)

    override fun onCleared() {
        manager.destroyAll()
        super.onCleared()
    }
}
