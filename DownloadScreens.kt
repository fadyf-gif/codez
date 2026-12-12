package com.yuta4k.companion.ui

import android.content.Intent
import android.net.Uri
import android.text.format.DateFormat
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.yuta4k.companion.App
import com.yuta4k.companion.data.DownloadItem
import com.yuta4k.companion.data.Status
import com.yuta4k.companion.dl.Engine
import com.yuta4k.companion.dl.Storage
import java.util.Date

// ---------- Download Manager: queue, progress, pause/resume/cancel/retry, plus completed ----------
@Composable
fun ManagerScreen() {
    val ctx = LocalContext.current
    val all by App.db.dao().observeAll().collectAsState(initial = emptyList())
    val speeds by Engine.speeds.collectAsState()
    val (done, queue) = all.partition { it.status == Status.COMPLETED }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Queue", style = MaterialTheme.typography.titleLarge) }
        if (queue.isEmpty()) item { Text("No active downloads.") }
        items(queue, key = { it.id }) { d ->
            val pct = if (d.totalBytes > 0) d.downloadedBytes.toFloat() / d.totalBytes else 0f
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(label(d), style = MaterialTheme.typography.titleMedium)
                    Text(d.status.lowercase().replaceFirstChar { it.uppercase() } + (d.error?.let { " — $it" } ?: ""))
                    LinearProgressIndicator(progress = { pct }, modifier = Modifier.fillMaxWidth())
                    val sp = speeds[d.id]
                    Text("${(pct * 100).toInt()}%  •  ${Formatter.formatFileSize(ctx, d.downloadedBytes)}" +
                        (if (d.totalBytes > 0) " / ${Formatter.formatFileSize(ctx, d.totalBytes)}" else "") +
                        (if (sp != null && d.status == Status.DOWNLOADING) "  •  ${Formatter.formatFileSize(ctx, sp)}/s" else ""))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (d.status) {
                            Status.DOWNLOADING -> TextButton({ Engine.pause(d.id) }) { Text("Pause") }
                            Status.PAUSED -> TextButton({ Engine.start(ctx, d.id) }) { Text("Resume") }
                            Status.FAILED -> TextButton({ Engine.start(ctx, d.id) }) { Text("Retry") }
                        }
                        TextButton({ Engine.cancel(ctx, d.id) }) { Text("Cancel") }
                    }
                }
            }
        }
        item { Text("Completed", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 12.dp)) }
        if (done.isEmpty()) item { Text("Nothing downloaded yet.") }
        items(done, key = { -it.id }) { d ->
            ListItem(headlineContent = { Text(label(d)) },
                supportingContent = { Text(Formatter.formatFileSize(ctx, d.totalBytes)) })
        }
    }
}

private fun label(d: DownloadItem) =
    if (d.kind == "series") "${d.seriesTitle} S%02dE%02d".format(d.season ?: 0, d.episode ?: 0) + (if (d.title.isNotBlank()) " – ${d.title}" else "")
    else d.title + (d.year?.let { " ($it)" } ?: "")

// ---------- My Downloads: offline library ----------
@Composable
fun MyDownloadsScreen() {
    val ctx = LocalContext.current
    val all by App.db.dao().observeAll().collectAsState(initial = emptyList())
    val done = all.filter { it.status == Status.COMPLETED }
    var toDelete by remember { mutableStateOf<DownloadItem?>(null) }
    fun row(d: DownloadItem): @Composable () -> Unit = {
        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label(d), style = MaterialTheme.typography.titleMedium)
                Text("${Formatter.formatFileSize(ctx, d.totalBytes)}  •  ${DateFormat.getMediumDateFormat(ctx).format(Date(d.completedAt ?: d.createdAt))}" +
                    (d.subLang?.let { "  •  subtitle: $it" } ?: ""), style = MaterialTheme.typography.bodySmall)
                if (d.positionMs > 0) Text("Resume at ${d.positionMs / 60000} min", style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { ctx.startActivity(Intent(ctx, PlayerActivity::class.java).putExtra(PlayerActivity.X_DOWNLOAD_ID, d.id)) }) { Text("Play") }
            TextButton(onClick = { toDelete = d }) { Text("Delete") }
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(12.dp)) {
        item { Text("Movies", style = MaterialTheme.typography.titleLarge) }
        val movies = done.filter { it.kind == "movie" }
        if (movies.isEmpty()) item { Text("No downloaded movies.") }
        items(movies, key = { it.id }) { row(it)() }
        item { Text("TV episodes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp)) }
        val eps = done.filter { it.kind == "series" }.sortedWith(compareBy({ it.seriesTitle }, { it.season }, { it.episode }))
        if (eps.isEmpty()) item { Text("No downloaded episodes.") }
        items(eps, key = { it.id }) { row(it)() }
    }
    toDelete?.let { d ->
        AlertDialog(onDismissRequest = { toDelete = null },
            title = { Text("Delete download?") },
            text = { Text("${label(d)} and its subtitle will be removed from your device.") },
            confirmButton = { TextButton({ Engine.deleteItem(ctx, d.id); toDelete = null }) { Text("Delete") } },
            dismissButton = { TextButton({ toDelete = null }) { Text("Cancel") } })
    }
}

// ---------- Settings ----------
@Composable
fun SettingsScreen(onLogout: () -> Unit) {
    val ctx = LocalContext.current
    val s = App.store
    var key by remember { mutableStateOf(s.osApiKey) }
    var ou by remember { mutableStateOf(s.osUser) }
    var op by remember { mutableStateOf(s.osPass) }
    var lang by remember { mutableStateOf(s.subLang) }
    var permitted by remember { mutableStateOf(s.downloadsPermitted) }
    var dest by remember { mutableStateOf(s.destTree) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri: Uri? ->
        if (uri != null) {
            ctx.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            s.destTree = uri.toString(); dest = s.destTree
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("Downloads", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Switch(permitted, { permitted = it; s.downloadsPermitted = it })
                Text("  I confirm my provider permits downloading this content", Modifier.weight(1f))
            }
            Text("Destination: ${Storage.destinationLabel(ctx, dest)}")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ picker.launch(null) }) { Text("Choose folder") }
                OutlinedButton({ s.destTree = null; dest = null }) { Text("Use app storage") }
            }
            Text("Applies to new downloads only.", style = MaterialTheme.typography.bodySmall)
        }
        item {
            Text("OpenSubtitles.com", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 16.dp))
            Text("Use your own free account and API key (opensubtitles.com → API consumers). Nothing is bundled in this app.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(key, { key = it; s.osApiKey = it }, label = { Text("API key") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(ou, { ou = it; s.osUser = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(op, { op = it; s.osPass = it }, label = { Text("Password") }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth())
            LangPicker(lang, { lang = it; s.subLang = it }, "Default language")
        }
        item { OutlinedButton(onClick = { s.logout(); onLogout() }, modifier = Modifier.padding(top = 16.dp)) { Text("Sign out of server") } }
    }
}
