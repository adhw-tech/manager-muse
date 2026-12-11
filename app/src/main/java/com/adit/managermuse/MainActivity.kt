package com.adit.managermuse

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.adit.managermuse.approval.ApprovalScreen
import com.adit.managermuse.claudeweb.IsolatedMuseActivity
import com.adit.managermuse.claudeweb.MuseChatScreen
import com.adit.managermuse.claudeweb.MuseWebViewManager
import com.adit.managermuse.claudeweb.MuseWebViewViewModel
import com.adit.managermuse.model.HARNESS_LIST
import com.adit.managermuse.model.Harness
import com.adit.managermuse.model.HarnessType
import com.adit.managermuse.model.typeLabel
import com.adit.managermuse.ui.theme.ManagerMuseTheme
import com.adit.managermuse.ui.theme.MmAccent
import com.adit.managermuse.ui.theme.MmBackground
import com.adit.managermuse.ui.theme.MmHighlight
import com.adit.managermuse.ui.theme.MmPanel
import com.adit.managermuse.ui.theme.MmPanelBorder
import com.adit.managermuse.ui.theme.MmTextSecondary

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            ManagerMuseTheme {
                ManagerMuseApp()
            }
        }
    }
}

/** B2: rangka B1 + chat slot Muse lewat WebView berprofil terpisah.
 *  Hermes (B4), Custom (B5), dan Pool Chat (B6) masih placeholder. */
@Composable
fun ManagerMuseApp() {
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var legacyMuse by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val selectHarness: (String) -> Unit = { id ->
        val target = HARNESS_LIST.firstOrNull { it.id == id }
        if (!legacyMuse && target?.type == HarnessType.MUSE) {
            selectedId = null
            IsolatedMuseActivity.launch(context, target.number)
        } else {
            selectedId = id
        }
    }
    val selected = HARNESS_LIST.firstOrNull { it.id == selectedId }
    val museWebViewViewModel: MuseWebViewViewModel = viewModel()

    // B2.1: tombol Back sistem. B2 tidak punya BackHandler sama sekali,
    // jadi Back langsung menutup aplikasi dari mana pun.
    // - Sedang di layar chat (portrait) / panel chat terbuka (landscape):
    //   Back pertama mundur di halaman WebView kalau bisa, Back
    //   berikutnya menutup chat dan kembali ke daftar — BUKAN exit.
    // - Sudah di daftar: Back baru boleh exit (perilaku bawaan).
    BackHandler(enabled = selectedId != null) {
        val harness = selected
        if (harness != null && harness.type == HarnessType.MUSE &&
            museWebViewViewModel.manager.canGoBack(harness.id)
        ) {
            museWebViewViewModel.manager.goBack(harness.id)
        } else {
            selectedId = null
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MmBackground
    ) {
        BoxWithConstraints {
            val isWide = maxWidth >= 600.dp
            if (isWide) {
                Row(modifier = Modifier.fillMaxSize()) {
                    HarnessListPane(
                        selectedId = selectedId,
                        onSelect = selectHarness,
                        legacyMuse = legacyMuse,
                        onToggleMuseMode = { legacyMuse = !legacyMuse; selectedId = null },
                        manager = museWebViewViewModel.manager,
                        modifier = Modifier
                            .weight(0.38f)
                            .fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .weight(0.62f)
                            .fillMaxSize()
                    ) {
                        when {
                            selectedId == "approval" -> ApprovalScreen(onBack = null)
                            selectedId == "poolchat" -> PoolChatPlaceholder()
                            selected != null -> HarnessChat(
                                harness = selected,
                                museWebViewViewModel = museWebViewViewModel,
                                onBack = null
                            )
                            else -> EmptyChatPlaceholder()
                        }
                    }
                }
            } else {
                when {
                    selectedId == "approval" -> ApprovalScreen(onBack = { selectedId = null })
                    selectedId == "poolchat" -> PoolChatPlaceholder(onBack = { selectedId = null })
                    selected != null -> HarnessChat(
                        harness = selected,
                        museWebViewViewModel = museWebViewViewModel,
                        onBack = { selectedId = null }
                    )
                    else -> HarnessListPane(
                        selectedId = selectedId,
                        onSelect = selectHarness,
                        legacyMuse = legacyMuse,
                        onToggleMuseMode = { legacyMuse = !legacyMuse; selectedId = null },
                        manager = museWebViewViewModel.manager,
                        modifier = Modifier.fillMaxSize()
                    )
                }
            }
        }
    }
}

/** Memilih layar chat sesuai jenis harness. Slot Muse memakai WebView
 *  berprofil terpisah (B2); Hermes/Custom masih placeholder sampai B4/B5. */
@Composable
fun HarnessChat(
    harness: Harness,
    museWebViewViewModel: MuseWebViewViewModel,
    onBack: (() -> Unit)?
) {
    if (harness.type == HarnessType.MUSE) {
        MuseChatScreen(
            harness = harness,
            manager = museWebViewViewModel.manager,
            onBack = onBack
        )
    } else {
        ChatPlaceholder(harness = harness, onBack = onBack)
    }
}

@Composable
fun HarnessListPane(
    selectedId: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    // B2.2: manager dipakai untuk menampilkan nama akun yang sudah login
    // di tiap slot Muse (null = daftar Hermes/Custom saja, tidak dipakai).
    manager: MuseWebViewManager? = null,
    legacyMuse: Boolean = false,
    onToggleMuseMode: () -> Unit = {}
) {
    Column(
        modifier = modifier
            .background(MmBackground)
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Text(
            text = "Manager Muse",
            style = MaterialTheme.typography.headlineLarge,
            color = MmHighlight
        )
        Text(
            text = "7 harness, 1 aplikasi.",
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary
        )
        TextButton(onClick = onToggleMuseMode) {
            Text(if (legacyMuse) "Mode lama · Ganti ke proses terpisah"
                else "Proses terpisah · Ganti ke mode lama")
        }
        Spacer(modifier = Modifier.height(8.dp))

        Surface(
            modifier = Modifier.fillMaxWidth()
                .border(1.dp, MmAccent, RoundedCornerShape(12.dp))
                .clickable { onSelect("approval") },
            shape = RoundedCornerShape(12.dp),
            color = MmPanel
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AvatarBox(text = "I", selected = selectedId == "approval")
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text("Approval", style = MaterialTheme.typography.titleMedium)
                    Text("Pemeriksaan izin · 5 slot", style = MaterialTheme.typography.bodyMedium,
                        color = MmTextSecondary)
                }
            }
        }
        Spacer(modifier = Modifier.height(8.dp))

        // Baris Pool Chat — di atas daftar harness, sesuai PRD.
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, MmAccent, RoundedCornerShape(12.dp))
                .clickable { onSelect("poolchat") },
            shape = RoundedCornerShape(12.dp),
            color = MmPanel
        ) {
            Row(
                modifier = Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AvatarBox(text = "P", selected = selectedId == "poolchat")
                Spacer(modifier = Modifier.width(12.dp))
                Column {
                    Text(
                        text = "Pool Chat",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Ruang tim · Dalam pengembangan",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MmTextSecondary
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn {
            items(HARNESS_LIST) { harness ->
                if (legacyMuse && harness.type == HarnessType.MUSE && manager != null) {
                    // Nama akun dibaca dari halaman slot itu; kalau belum
                    // login/terbaca, baris tetap "Muse N · Belum login".
                    val displayName by manager.displayNameState(harness.id)
                        .collectAsState()
                    HarnessRow(
                        harness = harness,
                        displayName = displayName,
                        selected = selectedId == harness.id,
                        onClick = { onSelect(harness.id) }
                    )
                } else {
                    HarnessRow(
                        harness = harness,
                        selected = selectedId == harness.id,
                        isolatedMode = !legacyMuse && harness.type == HarnessType.MUSE,
                        onClick = { onSelect(harness.id) }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }
}

@Composable
fun HarnessRow(
    harness: Harness,
    selected: Boolean,
    onClick: () -> Unit,
    // B2.2: nama akun yang login di slot Muse ini (null = belum login).
    // Hermes/Custom tidak memakai ini.
    displayName: String? = null,
    isolatedMode: Boolean = false
) {
    // Nama terbaca dari halaman = bukti akun itu login. Kalau belum ada,
    // tampilkan nama slot ("Muse 1") dan status jujurnya ("Belum login").
    val shownName = displayName ?: harness.name
    val shownInitial = displayName?.firstOrNull()?.uppercaseChar()?.toString()
        ?: harness.initial
    val statusText = if (harness.type == HarnessType.MUSE) {
        if (isolatedMode) "Muse · Sesi terpisah" else if (displayName != null) "Muse · Sudah login" else "Muse · Belum login"
    } else {
        "${typeLabel(harness.type)} · ${harness.status}"
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (selected) Modifier.border(1.dp, MmAccent, RoundedCornerShape(12.dp)) else Modifier)
            .clickable { onClick() },
        shape = RoundedCornerShape(12.dp),
        color = MmPanel
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AvatarBox(text = shownInitial, selected = selected)
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "%02d  %s".format(harness.number, shownName),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MmTextSecondary
                )
            }
            StatusDot(online = harness.isOnline)
        }
    }
}

@Composable
fun AvatarBox(text: String, selected: Boolean) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (selected) MmAccent else MmPanelBorder),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = MmBackground
        )
    }
}

@Composable
fun StatusDot(online: Boolean) {
    Box(
        modifier = Modifier
            .size(12.dp)
            .clip(CircleShape)
            .background(if (online) MmHighlight else MmTextSecondary)
    )
}

@Composable
fun ChatPlaceholder(harness: Harness, onBack: (() -> Unit)?) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MmBackground)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = "Kembali ke daftar"
                    )
                }
            }
            AvatarBox(text = harness.initial, selected = false)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(
                    text = harness.name,
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "${typeLabel(harness.type)} · ${harness.status}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MmTextSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Chat ${harness.name} akan dibangun di tahap berikutnya.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = "Hermes (B4), Custom (B5), dan Pool Chat (B6) menyusul per tahap.",
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
        )
        Spacer(modifier = Modifier.weight(1f))
        Row(verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = "",
                onValueChange = {},
                enabled = false,
                placeholder = { Text("Ketik pesan… (tahap B4–B6)") },
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(8.dp))
            IconButton(onClick = {}, enabled = false) {
                Icon(
                    imageVector = Icons.Filled.Send,
                    contentDescription = "Kirim"
                )
            }
        }
    }
}

@Composable
fun PoolChatPlaceholder(onBack: (() -> Unit)? = null) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MmBackground)
            .padding(16.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.Filled.ArrowBack,
                        contentDescription = "Kembali ke daftar"
                    )
                }
            }
            AvatarBox(text = "P", selected = false)
            Spacer(modifier = Modifier.width(12.dp))
            Column {
                Text(text = "Pool Chat", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "Adit + Muse 1 + Muse 2 + Muse 3",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MmTextSecondary
                )
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            text = "Ruangan grup dibangun di tahap B6.",
            style = MaterialTheme.typography.bodyLarge,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = "Satu perintah dibaca 3 Muse, batas 2 putaran, tombol Stop.",
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp)
        )
    }
}

@Composable
fun EmptyChatPlaceholder() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MmBackground)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = "Pilih harness di daftar kiri untuk membuka chatnya.",
            style = MaterialTheme.typography.bodyLarge,
            color = MmTextSecondary,
            textAlign = TextAlign.Center
        )
    }
}
