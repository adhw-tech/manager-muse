package com.adit.managermuse.claudeweb

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Message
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
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.doOnLayout
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewFeature
import com.adit.managermuse.ManagerMuseApplication
import com.adit.managermuse.approval.ApprovalScanner
import com.adit.managermuse.approval.ApprovalSnapshot
import com.adit.managermuse.approval.ApprovalSnapshotStore

/** A native WebView in a dedicated application process. Each slot has a fixed
 * storage directory configured by ManagerMuseApplication before creation. */
abstract class IsolatedMuseActivity(private val slot: Int) : ComponentActivity() {
    private lateinit var browserArea: FrameLayout
    private lateinit var status: TextView
    private var mainWebView: WebView? = null
    private var popup: WebView? = null
    private val destroyedViews = java.util.Collections.newSetFromMap(
        java.util.WeakHashMap<WebView, Boolean>()
    )
    private var consoleErrors = 0
    private lateinit var approvalStatus: TextView
    private val approvalHandler = Handler(Looper.getMainLooper())
    private var approvalForeground = false
    private var approvalGeneration = 0
    private var lastApprovalSnapshot: ApprovalSnapshot? = null
    private val approvalPoll = object : Runnable {
        override fun run() {
            if (!approvalForeground) return
            scanApproval()
            approvalHandler.postDelayed(this, 4000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#0A1F14"))
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        toolbar.addView(Button(this).apply {
            text = "Kembali"
            setOnClickListener { navigateBack() }
        })
        toolbar.addView(TextView(this).apply {
            text = "Muse $slot"
            textSize = 22f
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toolbar.addView(Button(this).apply {
            text = "Muat ulang"
            setOnClickListener {
                closePopup()
                mainWebView?.reload() ?: openMain()
            }
        })
        root.addView(toolbar)
        status = TextView(this).apply {
            text = "Menyiapkan sesi terpisah..."
            setTextColor(Color.parseColor("#A7C4B5"))
            setPadding(16, 8, 16, 8)
        }
        root.addView(status)
        approvalStatus = TextView(this).apply {
            text = "Izin · Menunggu pemeriksaan"
            setTextColor(Color.parseColor("#A7C4B5"))
            setPadding(16, 0, 16, 8)
        }
        root.addView(approvalStatus)
        browserArea = FrameLayout(this)
        root.addView(browserArea, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f
        ))
        setContentView(root)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = navigateBack()
        })
        if ((application as ManagerMuseApplication).isolatedMuseSlot != slot) {
            status.text = "Penyimpanan sesi terpisah gagal disiapkan. Tutup dan buka lagi."
            return
        }
        openMain()
    }

    private fun openMain() {
        if ((application as ManagerMuseApplication).isolatedMuseSlot != slot) return
        if (mainWebView != null) return
        val web = createWebView()
        mainWebView = web
        browserArea.addView(web, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        web.doOnLayout {
            if (mainWebView === web && web.width > 0 && web.height > 0) {
                Log.d(TAG, "Slot $slot native viewport ${web.width}x${web.height}")
                web.loadUrl(MUSE_WEB_URL)
            }
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun createWebView(): WebView = WebView(this).apply {
        setBackgroundColor(Color.WHITE)
        setLayerType(View.LAYER_TYPE_HARDWARE, null)
        settings.javaScriptEnabled = true
        settings.domStorageEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        settings.setSupportMultipleWindows(true)
        settings.javaScriptCanOpenWindowsAutomatically = false
        if (WebViewFeature.isFeatureSupported(WebViewFeature.ALGORITHMIC_DARKENING)) {
            WebSettingsCompat.setAlgorithmicDarkeningAllowed(settings, false)
        }
        CookieManager.getInstance().setAcceptCookie(true)
        CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)

        webViewClient = object : WebViewClient() {
            private var loadFailed = false
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val scheme = request.url.scheme
                return scheme != "https" && scheme != "about"
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                loadFailed = false
                if (view === mainWebView) {
                    consoleErrors = 0
                    approvalGeneration++
                    approvalStatus.text = "Izin · Menunggu pemeriksaan"
                }
                status.text = "Memuat Muse $slot..."
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (!isCurrent(view) || loadFailed) return
                CookieManager.getInstance().flush()
                view.postVisualStateCallback(0L, object : WebView.VisualStateCallback() {
                    override fun onComplete(requestId: Long) {
                        if (isCurrent(view)) {
                            view.postInvalidateOnAnimation()
                            probe(view)
                        }
                    }
                })
                view.postDelayed({ if (isCurrent(view)) probe(view) }, 2000)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                if (request.isForMainFrame && isCurrent(view)) {
                    loadFailed = true
                    status.text = "Gagal memuat halaman (kode ${error.errorCode})."
                }
            }

            override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                if (request.isForMainFrame && isCurrent(view)) {
                    loadFailed = true
                    status.text = "Server merespons HTTP ${response.statusCode}."
                }
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                if (view === popup) {
                    closePopup(refresh = false)
                } else if (view === mainWebView) {
                    mainWebView = null
                    closePopup(refresh = false)
                    destroyView(view)
                } else {
                    destroyView(view)
                }
                status.text = "Renderer berhenti. Tekan Muat ulang."
                return true
            }
        }

        webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(message: ConsoleMessage): Boolean {
                if (message.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                    consoleErrors++
                    // Log only the React error number, not URLs or page contents.
                    val code = Regex("Minified React error #(\\d+)").find(message.message())?.groupValues?.get(1)
                    if (code != null) Log.d(TAG, "Slot $slot React error #$code")
                }
                return true
            }

            override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message): Boolean {
                if (!isUserGesture || popup != null) return false
                val transport = resultMsg.obj as? WebView.WebViewTransport ?: return false
                val newWindow = createWebView()
                popup = newWindow
                browserArea.addView(newWindow, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                ))
                mainWebView?.visibility = View.INVISIBLE
                transport.webView = newWindow
                resultMsg.sendToTarget()
                return true
            }

            override fun onCloseWindow(window: WebView) {
                if (window === popup) closePopup()
            }
        }
    }

    private fun isCurrent(view: WebView): Boolean = view === mainWebView || view === popup

    /** Keep diagnostics limited to dimensions and counts, avoiding page text and credentials. */
    private fun probe(view: WebView) {
        view.evaluateJavascript(
            """(function(){return {width:innerWidth,height:innerHeight,body:document.body?document.body.innerText.length:0,html:document.documentElement?document.documentElement.scrollHeight:0};})()"""
        ) { result ->
            if (!isCurrent(view) || (popup != null && view !== popup)) return@evaluateJavascript
            val data = runCatching { org.json.JSONObject(result ?: "{}") }.getOrNull() ?: return@evaluateJavascript
            val w = data.optInt("width")
            val h = data.optInt("height")
            val body = data.optInt("body")
            val html = data.optInt("html")
            status.text = "Slot $slot · ${w}x$h · DOM $body · Halaman $html · JS $consoleErrors"
            Log.d(TAG, "Slot $slot native viewport=$w x $h bodyLength=$body htmlHeight=$html jsErrors=$consoleErrors")
        }
    }

    private fun scanApproval() {
        val view = mainWebView ?: return
        if (popup != null) {
            approvalStatus.text = "Izin · Pemeriksaan ditunda saat jendela login terbuka"
            return
        }
        val url = view.url
        val generation = ++approvalGeneration
        ApprovalScanner.scan(view) { count ->
            if (!approvalForeground || generation != approvalGeneration ||
                mainWebView !== view || popup != null || view.url != url) return@scan
            approvalStatus.text = when {
                count == null -> "Izin · Pemeriksaan belum tersedia"
                count == 0 -> "Izin · Tidak ada kandidat terdeteksi"
                else -> "Izin · $count kandidat, periksa kartu pada halaman"
            }
            if (count != null) {
                val now = System.currentTimeMillis()
                val previous = lastApprovalSnapshot
                if (previous == null || previous.count != count || now - previous.scannedAt >= 15000) {
                    val snapshot = ApprovalSnapshot(count, now)
                    if (ApprovalSnapshotStore.write(this, slot, snapshot)) {
                        lastApprovalSnapshot = snapshot
                    }
                }
            }
        }
    }

    private fun navigateBack() {
        val current = popup ?: mainWebView
        when {
            current?.canGoBack() == true -> current.goBack()
            popup != null -> closePopup()
            else -> finish()
        }
    }

    private fun closePopup(refresh: Boolean = true) {
        val window = popup ?: return
        popup = null
        destroyView(window)
        mainWebView?.let {
            it.visibility = View.VISIBLE
            if (refresh) probe(it)
        }
    }

    private fun destroyView(web: WebView) {
        if (!destroyedViews.add(web)) return
        (web.parent as? ViewGroup)?.removeView(web)
        web.stopLoading()
        web.destroy()
    }

    override fun onPause() {
        approvalForeground = false
        approvalGeneration++
        approvalHandler.removeCallbacks(approvalPoll)
        mainWebView?.onPause()
        popup?.onPause()
        if (mainWebView != null) CookieManager.getInstance().flush()
        super.onPause()
    }

    override fun onResume() {
        super.onResume()
        mainWebView?.onResume()
        popup?.onResume()
        approvalForeground = true
        approvalHandler.removeCallbacks(approvalPoll)
        approvalHandler.post(approvalPoll)
    }

    override fun onDestroy() {
        approvalForeground = false
        approvalGeneration++
        approvalHandler.removeCallbacks(approvalPoll)
        popup?.let { destroyView(it) }
        mainWebView?.let { destroyView(it) }
        popup = null
        mainWebView = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "ManagerMuseNative"

        fun launch(context: Context, slot: Int) {
            val activity = when (slot) {
                1 -> MuseSlot1Activity::class.java
                2 -> MuseSlot2Activity::class.java
                3 -> MuseSlot3Activity::class.java
                4 -> MuseSlot4Activity::class.java
                5 -> MuseSlot5Activity::class.java
                else -> error("Invalid Muse slot: $slot")
            }
            context.startActivity(Intent(context, activity))
        }
    }
}

class MuseSlot1Activity : IsolatedMuseActivity(1)
class MuseSlot2Activity : IsolatedMuseActivity(2)
class MuseSlot3Activity : IsolatedMuseActivity(3)
class MuseSlot4Activity : IsolatedMuseActivity(4)
class MuseSlot5Activity : IsolatedMuseActivity(5)
