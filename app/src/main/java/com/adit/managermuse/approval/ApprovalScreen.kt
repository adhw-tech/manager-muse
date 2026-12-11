package com.adit.managermuse.approval

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.adit.managermuse.claudeweb.IsolatedMuseActivity
import com.adit.managermuse.ui.theme.MmBackground
import com.adit.managermuse.ui.theme.MmHighlight
import com.adit.managermuse.ui.theme.MmPanel
import com.adit.managermuse.ui.theme.MmTextSecondary
import java.text.DateFormat
import java.util.Date

/** Recent observations from the five native slot processes. */
@Composable
fun ApprovalScreen(onBack: (() -> Unit)?) {
    val context = LocalContext.current
    var snapshots by remember(context) {
        mutableStateOf(ApprovalSnapshotStore.readAll(context))
    }
    DisposableEffect(context) {
        val lifecycle = (context as? ComponentActivity)?.lifecycle
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                snapshots = ApprovalSnapshotStore.readAll(context)
            }
        }
        lifecycle?.addObserver(observer)
        onDispose { lifecycle?.removeObserver(observer) }
    }
    Column(
        modifier = Modifier.fillMaxSize().background(MmBackground).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Kembali")
                }
            }
            Text("Approval", style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f))
            TextButton(onClick = { snapshots = ApprovalSnapshotStore.readAll(context) }) {
                Text("Segarkan")
            }
        }
        Text(
            "Pemeriksaan terakhir di masing-masing slot native. " +
                "Buka slot untuk meninjau permintaan izin pada halaman Muse.",
            style = MaterialTheme.typography.bodyMedium,
            color = MmTextSecondary
        )
        Text(
            "Mode manual · Persetujuan otomatis belum tersedia",
            color = MmHighlight,
            style = MaterialTheme.typography.bodyMedium
        )
        LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items((1..5).toList()) { slot ->
                val snapshot = snapshots[slot - 1]
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = MmPanel,
                    shape = MaterialTheme.shapes.medium
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text("Muse $slot", style = MaterialTheme.typography.titleMedium)
                            Text(
                                when {
                                    snapshot == null -> "Belum diperiksa"
                                    snapshot.count == 0 -> "0 kandidat pada pemeriksaan terakhir"
                                    else -> "${snapshot.count} kandidat izin pada pemeriksaan terakhir"
                                },
                                color = if ((snapshot?.count ?: 0) > 0) MmHighlight else MmTextSecondary,
                                style = MaterialTheme.typography.bodyMedium
                            )
                            if (snapshot != null) {
                                Text(
                                    DateFormat.getDateTimeInstance(
                                        DateFormat.SHORT, DateFormat.SHORT
                                    ).format(Date(snapshot.scannedAt)),
                                    color = MmTextSecondary,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(onClick = { IsolatedMuseActivity.launch(context, slot) }) {
                            Text("Buka")
                        }
                    }
                }
            }
        }
    }
}
