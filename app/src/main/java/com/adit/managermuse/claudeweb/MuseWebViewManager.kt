package com.adit.managermuse.claudeweb

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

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
    /** Nama tampilan akun yang login di tiap slot (di memori saja, cukup
     *  untuk sesi ini). Null = belum ada nama terbaca — slot tetap tampil
     *  "Muse 1"..dst. Nama HANYA dibaca dari halaman muse.ai lewat
     *  evaluateJavascript (lihat probePage); tidak pernah ditebak atau
     *  di-hardcode, dan tidak ada password/cookie yang disalin. */
    private val displayNameFlows = mutableMapOf<String, MutableStateFlow<String?>>()
    /** B2.3 — pewaktu batas muat per slot: kalau onPageFinished tidak
     *  jalan dalam 10 detik, probe tetap dijalankan paksa supaya isi DOM
     *  ketahuan (bukti 8 Des: 4x muat, 0x selesai, probe tidak pernah
     *  jalan). Disimpan per slot supaya bisa dibatalkan saat halaman
     *  akhirnya selesai dimuat. */
    private val loadTimeoutRunnables = mutableMapOf<String, Runnable>()
    private val startedSlots = mutableSetOf<String>()
    private var visualRequestId = 0L

    fun startIfNeeded(slotId: String, webView: WebView) {
        checkMainThread()
        if (cache[slotId] !== webView || !webView.isAttachedToWindow ||
            webView.width <= 0 || webView.height <= 0) return
        if (!startedSlots.add(slotId)) return
        loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }.value = true
        Log.d(TAG, "[$slotId] initial load size=${webView.width}x${webView.height}")
        webView.loadUrl(MUSE_WEB_URL)
    }

    private fun cancelTimeout(slotId: String) {
        loadTimeoutRunnables.remove(slotId)?.let {
            Handler(Looper.getMainLooper()).removeCallbacks(it)
        }
    }

    private fun checkVisualState(slotId: String, view: WebView) {
        if (cache[slotId] !== view || !view.isAttachedToWindow) return
        view.postVisualStateCallback(++visualRequestId, object : WebView.VisualStateCallback() {
            override fun onComplete(requestId: Long) {
                if (cache[slotId] === view) {
                    Log.d(TAG, "[$slotId] visual-ready id=$requestId size=${view.width}x${view.height} hardware=${view.isHardwareAccelerated} shown=${view.isShown}")
                    view.postInvalidateOnAnimation()
                }
            }
        })
    }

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

    /** Nama tampilan akun yang login di slot ini (null = belum terbaca). */
    fun displayNameState(slotId: String): StateFlow<String?> =
        displayNameFlows.getOrPut(slotId) { MutableStateFlow<String?>(null) }.asStateFlow()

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
        cancelTimeout(slotId)
        webView.stopLoading()
        startedSlots.remove(slotId)
        loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }.value = false
        errorFlows.getOrPut(slotId) { MutableStateFlow<String?>(null) }.value = null
        startIfNeeded(slotId, webView)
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
        loadTimeoutRunnables.keys.toList().forEach { cancelTimeout(it) }
        val views = cache.values.toList()
        cache.clear()
        startedSlots.clear()
        views.forEach { destroyWebView(it) }
        loadingFlows.clear()
        errorFlows.clear()
        displayNameFlows.clear()
    }

    // @Suppress: setForceDark (jalur fallback B2.2) sudah deprecated di
    // AndroidX WebKit — dipakai hanya bila ALGORITHMIC_DARKENING tidak
    // didukung perangkat ini.
    @Suppress("DEPRECATION")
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
        // BUKTI ini bukan yang menutupi konten: tangkapan layar B2.1
        // menampilkan area halaman PUTIH, bukan hijau gelap #0A1F14 —
        // jadi halaman muse.ai sendiri yang mengecat latarnya putih,
        // warna latar aplikasi di belakangnya tidak pernah terlihat.
        // applicationContext sengaja dipakai (bukan context Activity) karena
        // manager ini hidup di ViewModel yang melewati rotasi layar; memakai
        // context Activity di sini akan bocor. Itu BUKAN penyebab blank —
        // penyebab blank ada di layar chat (factory AndroidView tidak
        // jalan ulang saat ganti slot + tidak ada penanganan error).
        // Pertahankan layer hardware untuk WebView slot (B2.7).
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        webView.setBackgroundColor(Color.parseColor("#0A1F14"))
        // Pengaturan standar saja, supaya perubahan tampilan web Muse
        // tidak langsung merusak aplikasi. JavaScript dan penyimpanan
        // lokal wajib hidup, kalau tidak halaman login tidak jalan.
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        // Basis data WebView (IndexedDB) dipakai alur login SPA seperti
        // muse.ai; aktifkan eksplisit supaya tidak tergantung bawaan.
        webView.settings.databaseEnabled = true
        // B2.2 — tema. Tema aplikasi ini DayNight dan HP Adit dalam mode
        // gelap; WebView bawaan bisa menggelapkan/membalik warna halaman
        // secara algoritmik (FORCE_DARK_AUTO) saat aplikasi dalam mode
        // gelap. muse.ai di Chrome tampil GELAP dengan teks putih, di
        // WebView B2.1 tampil PUTIH tanpa teks — pola yang cocok dengan
        // halaman yang warnanya diutak-atik WebView. Matikan penggelapan
        // algoritmik supaya halaman tampil persis seperti yang dirancang
        // situsnya. Kalau halaman masih putih setelah ini, log probe DOM
        // di bawah yang membuktikannya (bukan dugaan).
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(webView.settings, false)
            Log.d(TAG, "[$slotId] penggelapan algoritmik WebView dimatikan")
        } else if (WebViewFeature.isFeatureSupported(WebViewFeature.FORCE_DARK)) {
            WebSettingsCompat.setForceDark(
                webView.settings,
                WebSettingsCompat.FORCE_DARK_OFF
            )
            Log.d(TAG, "[$slotId] force dark WebView dimatikan (fallback)")
        }
        // Chooser login Meta lintas domain (akun Meta/Facebook) butuh
        // cookie pihak ketiga di WebView ini. Ini hanya izin terima
        // cookie di WebView slot ini — BUKAN berbagi cookie antar slot:
        // tiap profil punya penyimpanan cookie sendiri-sendiri.
        CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
        // B2.5 — 8 Des probe membuktikan muse.ai memperlakukan
        // WebView berbeda: UA bawaan berisi "; wv", halaman gagal
        // hydration (React #418), wadah #__next tidak ada, <html>
        // tingginya 0 — padahal DOM lengkap dan di Chrome HP yang
        // sama halaman jalan. Jadi UA diubah jadi Chrome (mesin
        // sama, Chrome 158): buang penanda "; wv" dan "Version/4.0"
        // saja. Ini BUKAN menyembunyikan penyebab — penyebabnya
        // sudah terbukti (situs membedakan WebView), dan ini
        // perbaikannya. Probe tetap mencatat UA hasil ubahan.
        val defaultUa = webView.settings.userAgentString
        webView.settings.userAgentString = defaultUa
            .replace("; wv", "")
            .replace(" Version/4.0", "")
        Log.d(TAG, "[$slotId] user agent diubah ke Chrome")
        webView.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
            webView.post { startIfNeeded(slotId, webView) }
        }
        val loading = loadingFlows.getOrPut(slotId) { MutableStateFlow(false) }
        val loadError = errorFlows.getOrPut(slotId) { MutableStateFlow<String?>(null) }
        webView.webViewClient = object : WebViewClient() {
            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                loading.value = true
                // Navigasi baru dimulai: error lama tidak berlaku lagi.
                loadError.value = null
                // B2.3 — batas muat 10 detik: kalau onPageFinished tidak
                // kunjung jalan, catat URL saat itu dan jalankan probe
                // paksa. Tanpa ini, halaman yang nyangkut diam-diam
                // (bukti 8 Des: 4x muat, 0x selesai) tidak meninggalkan
                // jejak sama sekali.
                val handler = Handler(Looper.getMainLooper())
                loadTimeoutRunnables[slotId]?.let { handler.removeCallbacks(it) }
                val timeout = Runnable {
                    if (loadingFlows[slotId]?.value == true && view != null) {
                        if (cache[slotId] !== view) return@Runnable
                        Log.d(TAG, "[$slotId] TIMEOUT 10s size=${view.width}x${view.height}")
                        probePage(slotId, view)
                        checkVisualState(slotId, view)
                    }
                }
                loadTimeoutRunnables[slotId] = timeout
                handler.postDelayed(timeout, 10_000)
            }

            override fun onPageCommitVisible(view: WebView, url: String?) {
                super.onPageCommitVisible(view, url)
                checkVisualState(slotId, view)
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                loading.value = false
                loadTimeoutRunnables.remove(slotId)?.let {
                    Handler(Looper.getMainLooper()).removeCallbacks(it)
                }
                Log.d(TAG, "[$slotId] selesai dimuat url=$url judul=${view?.title}")
                if (view != null && cache[slotId] === view) {
                    probePage(slotId, view)
                    checkVisualState(slotId, view)
                    // SPA seperti muse.ai baru memasang kontennya setelah
                    // fetch async; periksa sekali lagi 2 detik kemudian.
                    Handler(Looper.getMainLooper()).postDelayed(
                        { if (cache[slotId] === view) probePage(slotId, view) },
                        2000
                    )
                }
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

            // B2.3 — catat sumber yang dimuat (frame utama + JS/CSS) supaya
            // ketahuan sumber mana yang nyangkut saat halaman tidak pernah
            // selesai. Gambar/font dilewati supaya log tidak banjir.
            override fun onLoadResource(view: WebView, url: String) {
                val lower = url.lowercase()
                if (view.url == url || lower.endsWith(".js") || lower.endsWith(".css")) {
                    Log.d(TAG, "[$slotId] muat sumber: $url")
                }
            }

            // B2.3 — kalau renderer WebView mati, catat (sebelumnya diam
            // saja). Perilaku tetap bawaan: kembalikan false supaya
            // WebView ditangani sistem seperti biasa.
            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                Log.d(TAG, "[$slotId] renderer mati: crash=${detail.didCrash()}")
                loading.value = false
                return false
            }
        }
        // B2.2 — WebChromeClient mencatat apa yang dilakukan halaman,
        // supaya tes ADB berikutnya bisa membuktikan penyebab render
        // putih, bukan menebaknya: pesan console JS (termasuk error),
        // dan judul halaman setiap kali berubah.
        webView.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(consoleMessage: ConsoleMessage?): Boolean {
                consoleMessage?.let {
                    Log.d(
                        TAG,
                        "[$slotId] CONSOLE ${it.messageLevel()}: ${it.message()} " +
                            "(${it.sourceId()}:${it.lineNumber()})"
                    )
                }
                return super.onConsoleMessage(consoleMessage)
            }

            override fun onReceivedTitle(view: WebView?, title: String?) {
                Log.d(TAG, "[$slotId] judul halaman: $title")
            }
        }
        // Initial navigation starts only after the view is attached and laid out.
        return webView
    }

    private fun evictOldest(exceptSlotId: String) {
        while (cache.size > MAX_CACHED) {
            val eldest = cache.entries.firstOrNull() ?: break
            if (eldest.key == exceptSlotId) break
            cache.remove(eldest.key)
            cancelTimeout(eldest.key)
            startedSlots.remove(eldest.key)
            destroyWebView(eldest.value)
        }
    }

    private fun destroyWebView(webView: WebView) {
        (webView.parent as? ViewGroup)?.removeView(webView)
        webView.stopLoading()
        webView.destroy()
    }

    /** B2.2 — diagnosis render putih + fetch nama akun.
     *  Membaca DOM halaman lewat evaluateJavascript dan mencatat hasilnya
     *  ke logcat (tag ManagerMuseWebView, baca dengan
     *  `adb logcat -s ManagerMuseWebView`). Yang dicatat: judul, panjang
     *  isi teks body, jumlah anak elemen root, warna latar/teks hasil
     *  hitung, prefers-color-scheme, user agent, apakah teks login muncul,
     *  dan kandidat nama akun. Cara bacanya:
     *  - bodyTextLength 0 / rootChildCount 0 → JS aplikasi tidak memasang
     *    kontennya sama sekali (gagal mount/fetch), bukan soal warna.
     *  - DOM ada isinya tapi layar putih → bandingkan bodyBackground
     *    dengan bodyColor (teks putih di atas latar putih = tidak terlihat).
     *  - CONSOLE error di log yang sama menunjukkan JS mana yang gagal.
     */
    private fun probePage(slotId: String, webView: WebView) {
        try {
            webView.evaluateJavascript(PROBE_JS) { result ->
                if (cache[slotId] !== webView) return@evaluateJavascript
                val safe = runCatching { JSONObject(result ?: "{}") }.getOrNull()
                if (safe != null) {
                    val render = safe.optJSONObject("render")
                    Log.d(TAG, "[$slotId] probe bodyLength=${safe.optInt("bodyTextLength", -1)} rootChildren=${safe.optInt("rootChildCount", -1)} viewport=${render?.optInt("innerW")}x${render?.optInt("innerH")} scrollH=${render?.optInt("scrollH")} visible=${render?.optInt("visibleCount")}")
                }
                val name = parseCandidateName(result)
                if (name != null) {
                    displayNameFlows.getOrPut(slotId) { MutableStateFlow<String?>(null) }.value = name
                    Log.d(TAG, "[$slotId] candidate account name detected")
                }
            }
        } catch (e: Exception) {
            Log.d(TAG, "[$slotId] probe DOM gagal: ${e.message}")
        }
    }

    private fun parseCandidateName(result: String?): String? {
        if (result.isNullOrBlank() || result == "null") return null
        return try {
            val json = JSONObject(result)
            // B2.4 — 8 Des probe mengembalikan candidateName JSON null,
            // optString mengubahnya jadi STRING "null" lalu disimpan
            // sebagai nama akun ("01 null"). Tolak keduanya.
            if (json.isNull("candidateName")) return null
            val name = json.optString("candidateName").trim()
            if (name.isEmpty() || name.equals("null", ignoreCase = true)) null else name
        } catch (e: Exception) {
            Log.d(TAG, "probe DOM: invalid JSON")
            null
        }
    }

    private fun checkMainThread() {
        check(Looper.getMainLooper().isCurrentThread) {
            "MuseWebViewManager hanya boleh dipakai dari thread utama"
        }
    }

    companion object {
        /** Tag logcat untuk semua diagnosis WebView B2.2. */
        private const val TAG = "ManagerMuseWebView"

        /** JS diagnosis + cari nama akun. Mengembalikan OBJEK (bukan
         *  string) supaya evaluateJavascript memberi JSON yang bisa
         *  diparsing langsung. Nama dicari berlapis, paling dapat
         *  dipercaya dulu:
         *  1. alt gambar profil — di permukaan Meta, alt foto profil
         *     adalah nama orangnya;
         *  2. aria-label / data-testid elemen profil/akun/avatar di
         *     header/nav;
         *  3. sapaan "Hi, Nama" / "Halo, Nama" di teks halaman.
         *  Kandidat disaring: ditolak kalau kosong, terlalu pendek/
         *  panjang, atau mengandung kata generik halaman (Muse, Learn
         *  more, Log in, Choose a Meta Account, ...). Kalau tidak ada
         *  yang cocok, candidateName null dan slot tetap "Muse N" —
         *  tidak ada nama tebakan, tidak ada hardcode nama akun.
         *  TIDAK membaca password, token, atau cookie — hanya teks
         *  nama yang memang tampil di halaman. */
        private const val PROBE_JS = """(function(){
  function clean(s){ return (s||'').replace(/\s+/g,' ').trim(); }
  function plausible(n){
    if(!n) return null;
    n = clean(n);
    if(n.length < 2 || n.length > 50) return null;
    // B2.3: 'meta' dan nama merek lain ditolak — 8 Des probe salah baca
    // alt="Meta" dari logo Meta di halaman login, lalu slot 1 tampil
    // "01 Meta" dan "Sudah login" padahal belum ada yang login.
    var bad = ['muse','meta','facebook','instagram','whatsapp','google','apple','learn more','log in','choose a meta','use another','sorts your email','sign in','sign up','create account','forgot','continue','message'];
    var low = n.toLowerCase();
    for (var i=0;i<bad.length;i++){ if(low.indexOf(bad[i])!==-1) return null; }
    return n;
  }
  var name = null;
  var imgs = document.querySelectorAll('img[alt]');
  for (var i=0;i<imgs.length && !name;i++){ name = plausible(imgs[i].getAttribute('alt')); }
  if(!name){
    var els = document.querySelectorAll('header [aria-label], nav [aria-label], [data-testid*="profile" i], [data-testid*="account" i], [data-testid*="avatar" i]');
    for (var j=0;j<els.length && !name;j++){ name = plausible(els[j].getAttribute('aria-label') || els[j].textContent); }
  }
  if(!name){
    var m = document.body ? document.body.innerText.match(/(?:Hi|Halo|Hello)[, ]+([A-Z\u00C0-\u00FF][A-Za-z\u00C0-\u00FF' .-]{1,40})/) : null;
    if(m) name = plausible(m[1]);
  }
  var root = document.getElementById('root') || document.getElementById('__next') || document.body;
  var cs = document.body ? window.getComputedStyle(document.body) : null;
  return {
    title: document.title,
    url: location.href,
    bodyTextLength: document.body ? document.body.innerText.length : -1,
    bodyTextStart: document.body ? clean(document.body.innerText).substring(0, 300) : '',
    rootChildCount: root ? root.childElementCount : -1,
    bodyBackground: cs ? cs.backgroundColor : '',
    bodyColor: cs ? cs.color : '',
    colorSchemeDark: window.matchMedia('(prefers-color-scheme: dark)').matches,
    userAgent: navigator.userAgent,
    hasLoginText: document.body ? /Choose a Meta Account|log in/i.test(document.body.innerText) : false,
    candidateName: name,
    // B2.4 — keadaan RENDER, bukan cuma isi DOM. B2.3 membuktikan DOM
    // halaman login lengkap (2860 karakter, judul benar) tapi layar
    // tetap putih + React error #418 (hydration). Data ini membedakan:
    // konten tersembunyi/digeser (opacity 0, di luar layar, rect 0)
    // vs konten ada di layar tapi tidak terlukis.
    render: (function(){
      var r = {readyState: document.readyState, innerW: window.innerWidth, innerH: window.innerHeight, scrollW: document.documentElement ? document.documentElement.scrollWidth : -1, scrollH: document.documentElement ? document.documentElement.scrollHeight : -1, scrollX: window.scrollX, scrollY: window.scrollY, fonts: (document.fonts ? document.fonts.status : 'n/a'), visibleCount: 0, centerTag: '', centerText: '', centerRect: '', centerOpacity: '', centerVisibility: '', centerDisplay: '', mainRect: ''};
      var all = document.querySelectorAll('body *');
      for (var k=0;k<all.length;k++){ var b = all[k].getBoundingClientRect(); if(b.width>0 && b.height>0) r.visibleCount++; }
      var el = document.elementFromPoint(Math.floor(window.innerWidth/2), Math.floor(window.innerHeight/2));
      if(el){ r.centerTag = el.tagName + (el.id ? '#'+el.id : '') + (el.className && typeof el.className==='string' && el.className ? '.'+el.className.split(' ').join('.') : ''); r.centerText = clean(el.textContent).substring(0,120); var cb = el.getBoundingClientRect(); r.centerRect = Math.round(cb.x)+','+Math.round(cb.y)+','+Math.round(cb.width)+'x'+Math.round(cb.height); var ccs = window.getComputedStyle(el); r.centerOpacity = ccs.opacity; r.centerVisibility = ccs.visibility; r.centerDisplay = ccs.display; }
      var main = document.getElementById('__next') || document.getElementById('root');
      if(main){ var mb = main.getBoundingClientRect(); r.mainRect = Math.round(mb.x)+','+Math.round(mb.y)+','+Math.round(mb.width)+'x'+Math.round(mb.height); }
      return r;
    })()
  };
})()"""

        /** Jumlah slot Muse = 5, jadi batas ini praktis tidak pernah
         *  tercapai. Aturan LRU tetap ditulis sesuai arsitektur: yang
         *  paling lama tidak dibuka dilepas dulu bila memori menipis. */
        private const val MAX_CACHED = 5
    }
}
