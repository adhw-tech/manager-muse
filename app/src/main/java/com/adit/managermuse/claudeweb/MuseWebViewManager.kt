package com.adit.managermuse.claudeweb

import android.content.Context
import android.graphics.Bitmap
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Dilempar saat perangkat tidak mendukung profil WebView terpisah. */
class MultiProfileUnsupportedException(message: String) : Exception(message)

/** Hasil pembuatan WebView slot: siap dipakai, perangkat tidak mendukung
 *  profil terpisah, atau gagal dibuat karena alasan lain. */
sealed interface MuseWebViewState {
    data class Ready(val webView: WebView) : MuseWebViewState
    object Unsupported : MuseWebViewState
    data class Failed(val message: String) : MuseWebViewState
}

/**
 * B2 — WebView per slot Muse dengan profil terpisah (AndroidX WebKit).
 *
 * Aturan yang dijaga di sini, sesuai arsitektur:
 * - Profil dicek dulu lewat WebViewFeature.MULTI_PROFILE. Kalau tidak
 *   didukung, slot TIDAK DIBUKA sama sekali — aplikasi dilarang diam-diam
 *   kembali ke profil bersama, karena itu mengembalikan bug saling keluar.
 * - WebView dibuat saat slot dibuka saja (malas), bukan 5 sekaligus.
 *   WebView yang pernah dibuat disimpan hidup selama aplikasi berjalan,
 *   supaya pindah harness tidak memuat ulang dari nol.
 * - Data login tidak ikut hilang saat WebView dilepas: sesi tersimpan
 *   di profil WebView tiap slot, bukan di WebView-nya.
 * - Tidak ada suntikan skrip ke halaman login dan tidak ada penyalinan
 *   cookie antar slot. Login selalu di halaman resmi muse.ai.
 */
class MuseWebViewManager(appContext: Context) {
    private val context: Context = appContext.applicationContext

    /** Cache WebView per slot, urutan akses (LRU): yang paling lama tidak
     *  dibuka berada paling depan dan dilepas lebih dulu bila penuh. */
    private val cache = LinkedHashMap<String, WebView>(MAX_CACHED, 0.75f, true)
    private val loadingFlows = mutableMapOf<String, MutableStateFlow<Boolean>>()

    /** Benar hanya bila WebView sistem di perangkat ini mendukung
     *  MULTI_PROFILE. Bergantung pada versi Android System WebView yang
     *  terpasang, bukan hanya pada library aplikasi. */
    fun isMultiProfileSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /** Status memuat halaman per slot, untuk indikator di layar chat. */
    fun loadingState(slotId: String): StateFlow<Boolean> =
        loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }.asStateFlow()

    /**
     * Menyiapkan WebView slot: kembalikan yang sudah ada di cache, atau
     * buat baru dengan profilnya. Tidak pernah mengembalikan WebView
     * berprofil bersama.
     */
    fun prepare(slotId: String): MuseWebViewState {
        checkMainThread()
        cache[slotId]?.let { return MuseWebViewState.Ready(it) }
        if (!isMultiProfileSupported()) return MuseWebViewState.Unsupported
        return try {
            val webView = createProfiledWebView(slotId)
            cache[slotId] = webView
            evictOldest(exceptSlotId = slotId)
            MuseWebViewState.Ready(webView)
        } catch (e: MultiProfileUnsupportedException) {
            MuseWebViewState.Unsupported
        } catch (e: Exception) {
            MuseWebViewState.Failed(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Melepas semua WebView (misalnya saat ViewModel dibersihkan).
     *  Profil dan sesi login tetap tersimpan di penyimpanan aplikasi. */
    fun destroyAll() {
        checkMainThread()
        cache.values.toList().forEach { destroyWebView(it) }
        cache.clear()
        loadingFlows.clear()
    }

    private fun createProfiledWebView(slotId: String): WebView {
        val profileName = profileNameForSlot(slotId)
        val webView = WebView(context)
        // URUTAN INI WAJIB: setProfile harus dipanggil sebelum apa pun
        // selain menempel ke hierarki tampilan — sebelum settings, client,
        // dan sebelum halaman apa pun dimuat. Kalau dipanggil setelah
        // navigasi atau setelah profil diakses, Android melempar
        // IllegalStateException. setProfile juga membuat profilnya bila
        // belum ada, jadi ProfileStore tidak perlu dipanggil di sini.
        try {
            WebViewCompat.setProfile(webView, profileName)
        } catch (e: UnsupportedOperationException) {
            webView.destroy()
            throw MultiProfileUnsupportedException(
                "WebView di perangkat ini tidak mendukung profil terpisah."
            )
        }
        // Pengaturan standar saja, supaya perubahan tampilan web Muse
        // tidak langsung merusak aplikasi. JavaScript dan penyimpanan
        // lokal wajib hidup, kalau tidak halaman login tidak jalan.
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        val loading = loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                loading.value = true
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                loading.value = false
            }
        }
        // WebChromeClient polos: dialog JavaScript dan judul halaman
        // tetap jalan tanpa tambahan apa pun.
        webView.webChromeClient = WebChromeClient()
        if (webView.url == null) {
            webView.loadUrl(MUSE_WEB_URL)
        }
        return webView
    }

    private fun evictOldest(exceptSlotId: String) {
        while (cache.size > MAX_CACHED) {
            val eldest = cache.entries.firstOrNull() ?: break
            if (eldest.key == exceptSlotId) break
            cache.remove(eldest.key)
            destroyWebView(eldest.value)
        }
    }

    private fun destroyWebView(webView: WebView) {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
    }

    private fun checkMainThread() {
        check(Looper.getMainLooper().isCurrentThread) {
            "MuseWebViewManager hanya boleh dipakai dari thread utama"
        }
    }

    companion object {
        /** Jumlah slot Muse = 5, jadi batas ini praktis tidak pernah
         *  tercapai. Aturan LRU tetap ditulis sesuai arsitektur: yang
         *  paling lama tidak dibuka dilepas dulu bila memori menipis. */
        private const val MAX_CACHED = 5
    }
}
