package com.adit.managermuse.claudeweb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Looper
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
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
    /** Error pemuatan halaman utama per slot (null = tidak ada error).
     *  B2 awal tidak punya ini: halaman yang gagal dimuat hanya jadi
     *  blank putih diam-diam tanpa pesan apa pun. */
    private val errorFlows = mutableMapOf<String, MutableStateFlow<String?>>()

    /** Benar hanya bila WebView sistem di perangkat ini mendukung
     *  MULTI_PROFILE. Bergantung pada versi Android System WebView yang
     *  terpasang, bukan hanya pada library aplikasi. */
    fun isMultiProfileSupported(): Boolean =
        WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)

    /** Status memuat halaman per slot, untuk indikator di layar chat. */
    fun loadingState(slotId: String): StateFlow<Boolean> =
        loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }.asStateFlow()

    /** Error pemuatan halaman utama per slot (null = tidak ada error). */
    fun errorState(slotId: String): StateFlow<String?> =
        errorFlows.getOrPut(slotId) { MutableStateFlow<String?>(null) }.asStateFlow()

    /** Apakah WebView slot ini bisa mundur satu halaman (untuk tombol Back). */
    fun canGoBack(slotId: String): Boolean = cache[slotId]?.canGoBack() == true

    /** Mundur satu halaman di WebView slot ini. Benar bila berhasil mundur. */
    fun goBack(slotId: String): Boolean {
        val webView = cache[slotId] ?: return false
        if (!webView.canGoBack()) return false
        webView.goBack()
        return true
    }

    /** Muat ulang halaman Muse dari awal (dipakai tombol "Coba lagi"). */
    fun retry(slotId: String) {
        checkMainThread()
        val webView = cache[slotId] ?: return
        errorFlows.getOrPut(slotId) { MutableStateFlow<String?>(null) }.value = null
        loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }.value = true
        webView.loadUrl(MUSE_WEB_URL)
    }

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
        errorFlows.clear()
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
        // Latar gelap tema, bukan putih polos: sebelum halaman selesai
        // dimuat layar tidak terlihat seperti "blank putih" kosong.
        // applicationContext sengaja dipakai (bukan context Activity) karena
        // manager ini hidup di ViewModel yang melewati rotasi layar; memakai
        // context Activity di sini akan bocor. Itu BUKAN penyebab blank —
        // penyebab blank ada di layar chat (factory AndroidView tidak
        // jalan ulang saat ganti slot + tidak ada penanganan error).
        webView.setBackgroundColor(Color.parseColor("#0A1F14"))
        // Pengaturan standar saja, supaya perubahan tampilan web Muse
        // tidak langsung merusak aplikasi. JavaScript dan penyimpanan
        // lokal wajib hidup, kalau tidak halaman login tidak jalan.
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        val loading = loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }
        val loadError = errorFlows.getOrPut(slotId) { MutableStateFlow<String?>(null) }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                loading.value = true
                // Navigasi baru dimulai: error lama tidak berlaku lagi.
                loadError.value = null
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                loading.value = false
            }

            // Navigasi tetap di dalam WebView ini, jangan dilempar ke
            // browser luar.
            override fun shouldOverrideUrlLoading(
                view: WebView?,
                request: WebResourceRequest?
            ): Boolean = false

            @Deprecated("Deprecated in Java")
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean = false

            // B2.1: halaman utama yang gagal dimuat HARUS terlihat sebagai
            // error, bukan blank putih diam-diam. Error sub-resource
            // (gambar/iklan) diabaikan supaya tidak menutupi halaman.
            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                if (request?.isForMainFrame != true) return
                loading.value = false
                loadError.value = "Gagal memuat ${request.url}: " +
                    "${error?.description ?: "tidak diketahui"} " +
                    "(kode ${error?.errorCode ?: "?"})"
            }

            @Deprecated("Deprecated in Java")
            override fun onReceivedError(
                view: WebView?,
                errorCode: Int,
                description: String?,
                failingUrl: String?
            ) {
                loading.value = false
                loadError.value = "Gagal memuat $failingUrl: " +
                    "${description ?: "tidak diketahui"} (kode $errorCode)"
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                if (request?.isForMainFrame != true) return
                loading.value = false
                loadError.value = "Server menjawab HTTP " +
                    "${errorResponse?.statusCode ?: "?"} saat memuat ${request.url}"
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
