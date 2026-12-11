package com.adit.managermuse.claudeweb

import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.core.view.doOnAttach
import androidx.core.view.doOnLayout
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.adit.managermuse.AvatarBox
import com.adit.managermuse.model.Harness
import com.adit.managermuse.model.typeLabel
import com.adit.managermuse.ui.theme.MmBackground
import com.adit.managermuse.ui.theme.MmTextSecondary

/**
 * Layar chat satu slot Muse (B2): header seperti B1 + WebView slot itu
 * dengan profil terpisah. Hermes dan Custom tidak memakai layar ini —
 * chat mereka dibangun di B4 dan B5.
 */
@Composable
fun MuseChatScreen(
    harness: Harness,
    manager: MuseWebViewManager,
    onBack: (() -> Unit)?
) {
    var retryCount by remember { mutableStateOf(0) }
    // prepare() idempotent dan hanya jalan di thread utama; hasilnya
    // diingat per slot sampai Adit menekan "Coba lagi".
    val state = remember(harness.id, retryCount) { manager.prepare(harness.id) }
    val isLoading by manager.loadingState(harness.id).collectAsState()
    // B2.1: error pemuatan halaman utama, kalau ada — tampil sebagai
    // layar error, bukan blank putih diam-diam.
    val loadError by manager.errorState(harness.id).collectAsState()
    // B2.2: nama akun yang login di slot ini, dibaca otomatis dari
    // halaman muse.ai (null = belum login / belum terbaca). Kalau ada,
    // header memakai nama itu, bukan "Muse 1"..dst.
    val displayName by manager.displayNameState(harness.id).collectAsState()
    val shownName = displayName ?: harness.name
    val shownInitial = displayName?.firstOrNull()?.uppercaseChar()?.toString()
        ?: harness.initial

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MmBackground)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(16.dp, 16.dp, 16.dp, 8.dp)
        ) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = "Kembali ke daftar"
                    )
                }
            }
            AvatarBox(text = shownInitial, selected = false)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = shownName, style = MaterialTheme.typography.titleLarge)
                Text(
                    // Nama terbaca dari halaman = bukti akun itu login.
                    // Kalau belum terbaca, status jujur harness ("Belum login").
                    text = if (displayName != null) {
                        "${typeLabel(harness.type)} · Sudah login"
                    } else {
                        "${typeLabel(harness.type)} · ${harness.status}"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MmTextSecondary
                )
            }
        }
        if (state is MuseWebViewState.Ready) {
            TextButton(onClick = { manager.retry(harness.id) }) {
                Text("Muat ulang")
            }
        }
        if (state is MuseWebViewState.Ready && isLoading) {
            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(MmBackground)
        ) {
            when {
                // Halaman utama gagal dimuat: tampilkan errornya, jangan blank.
                state is MuseWebViewState.Ready && loadError != null -> WebViewLoadErrorScreen(
                    url = MUSE_WEB_URL,
                    error = loadError!!,
                    onRetry = { manager.retry(harness.id) }
                )
                state is MuseWebViewState.Ready -> key(state.webView) {
                    AndroidView(
                        // B2.1 — penyebab blank yang ditemukan di kode B2:
                        // factory AndroidView HANYA dipanggil sekali per
                        // posisi komposisi. Saat Adit pindah slot di
                        // landscape (atau setelah rotasi), factory tidak
                        // jalan ulang, jadi WebView lama tetap tampil dan
                        // slot baru tidak pernah dimuat. key(webView)
                        // memaksa Compose membuang AndroidView lama dan
                        // memanggil factory lagi untuk WebView slot baru.
                        factory = {
                            (state.webView.parent as? ViewGroup)
                                ?.removeView(state.webView)
                            state.webView.also { webView ->
                                webView.doOnAttach {
                                    webView.doOnLayout {
                                        webView.post { manager.startIfNeeded(harness.id, webView) }
                                    }
                                }
                            }
                        },
                        update = { webView ->
                            manager.startIfNeeded(harness.id, webView)
                        },
                        // Saat AndroidView ini dibuang (pindah slot / rotasi),
                        // lepas WebView dari parent-nya supaya bisa dipakai
                        // lagi nanti tanpa "sudah menempel di parent lain".
                        onRelease = { webView ->
                            (webView.parent as? ViewGroup)?.removeView(webView)
                        },
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MmBackground)
                    )
                }
                state is MuseWebViewState.Unsupported -> ProfileUnsupportedScreen(
                    onRetry = { retryCount++ }
                )
                state is MuseWebViewState.Failed -> WebViewFailedScreen(
                    message = state.message,
                    onRetry = { retryCount++ }
                )
            }
        }
    }
}

/**
 * Tampilan jujur bila perangkat tidak mendukung profil terpisah.
 * Slot tidak dibuka sama sekali — lebih baik tidak bisa dipakai daripada
 * loginnya menimpa slot lain secara diam-diam.
 */
@Composable
private fun ProfileUnsupportedScreen(onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Slot ini belum bisa dibuka",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "WebView di perangkat ini belum mendukung profil terpisah, " +
                "jadi login Muse tidak bisa dipisah per slot. Kalau slot ini " +
                "tetap dibuka dengan profil bersama, loginnya bisa menimpa " +
                "slot lain — karena itu aplikasi tidak membukanya.",
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Jalur cadangan (proses terpisah per slot) diputuskan " +
                "setelah uji B3 di HP dan tablet Adit. Coba lagi setelah " +
                "WebView sistem diperbarui.",
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRetry) {
            Text("Coba lagi")
        }
    }
}

@Composable
private fun WebViewLoadErrorScreen(url: String, error: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MmBackground)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Halaman Muse gagal dimuat",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = url,
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = error,
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = "Biasanya karena tidak ada internet, atau muse.ai tidak bisa " +
                "dibuka dari perangkat ini. Cek internet dulu, lalu coba lagi.",
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRetry) {
            Text("Coba lagi")
        }
    }
}

@Composable
private fun WebViewFailedScreen(message: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "WebView gagal dibuat",
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(24.dp))
        Button(onClick = onRetry) {
            Text("Coba lagi")
        }
    }
}
