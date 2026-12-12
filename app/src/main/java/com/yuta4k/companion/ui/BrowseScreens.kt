package com.yuta4k.companion.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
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
import com.yuta4k.companion.dl.DlRequest
import com.yuta4k.companion.dl.Engine
import com.yuta4k.companion.dl.Storage
import com.yuta4k.companion.net.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------- Login (separate sign-in; does not touch the original app's session) ----------
@Composable
fun LoginScreen(onDone: () -> Unit) {
    var server by remember { mutableStateOf(App.store.serverUrl.ifEmpty { "http://" }) }
    var user by remember { mutableStateOf(App.store.username) }
    var pass by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    Column(Modifier.fillMaxSize().padding(24.dp).widthIn(max = 520.dp), verticalArrangement = Arrangement.Center) {
        Text("Yuta4K Downloads", style = MaterialTheme.typography.headlineSmall)
        Text("Sign in with the same server, username and password you use in Yuta4K.", Modifier.padding(vertical = 8.dp))
        OutlinedTextField(server, { server = it }, label = { Text("Server URL (http://host:port)") }, singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
        OutlinedTextField(user, { user = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(pass, { pass = it }, label = { Text("Password") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(enabled = !busy, onClick = {
            busy = true; err = null
            scope.launch {
                val ok = runCatching { Xtream.login(server.trim(), user.trim(), pass) }.getOrDefault(false)
                busy = false
                if (ok) onDone() else err = "Sign-in failed. Check the server address and credentials."
            }
        }, modifier = Modifier.padding(top = 12.dp)) { Text(if (busy) "Signing in…" else "Sign in") }
    }
}

// ---------- Browse ----------
private object Cache { var vod: List<Vod>? = null; var series: List<Series>? = null }
private sealed interface Sel { data class M(val v: Vod) : Sel; data class S(val v: Series) : Sel }

@Composable
fun BrowseScreen() {
    var sel by remember { mutableStateOf<Sel?>(null) }
    BackHandler(sel != null) { sel = null }
    when (val s = sel) {
        null -> ListPane { sel = it }
        is Sel.M -> MovieDetailScreen(s.v) { sel = null }
        is Sel.S -> SeriesDetailScreen(s.v) { sel = null }
    }
}

@Composable
private fun ListPane(onSelect: (Sel) -> Unit) {
    var tab by remember { mutableIntStateOf(0) }
    var q by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var vod by remember { mutableStateOf(Cache.vod) }
    var series by remember { mutableStateOf(Cache.series) }
    LaunchedEffect(Unit) {
        if (Cache.vod == null) runCatching { Xtream.vod() }.onSuccess { Cache.vod = it; vod = it }.onFailure { error = it.safe() }
        if (Cache.series == null) runCatching { Xtream.series() }.onSuccess { Cache.series = it; series = it }.onFailure { error = it.safe() }
    }
    Column(Modifier.fillMaxSize()) {
        TabRow(selectedTabIndex = tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Movies") })
            Tab(tab == 1, { tab = 1 }, text = { Text("TV Series") })
        }
        OutlinedTextField(q, { q = it }, label = { Text("Search") }, singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(8.dp))
        error?.let { Text(it, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp)) }
        if (tab == 0) {
            val list = vod?.filter { it.name.contains(q, true) }
            if (list == null) CircularProgressIndicator(Modifier.padding(16.dp))
            else LazyColumn { items(list, key = { it.id }) { v -> ListItem(headlineContent = { Text(v.name) }, modifier = Modifier.clickable { onSelect(Sel.M(v)) }) } }
        } else {
            val list = series?.filter { it.name.contains(q, true) }
            if (list == null) CircularProgressIndicator(Modifier.padding(16.dp))
            else LazyColumn { items(list, key = { it.id }) { s -> ListItem(headlineContent = { Text(s.name) }, modifier = Modifier.clickable { onSelect(Sel.S(s)) }) } }
        }
    }
}

private fun play(ctx: Context, kind: String, id: String, ext: String, title: String, tmdb: String?, year: String?,
                 seriesTitle: String?, season: Int?, episode: Int?) {
    ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
        .putExtra(PlayerActivity.X_KIND, kind).putExtra(PlayerActivity.X_ID, id).putExtra(PlayerActivity.X_EXT, ext)
        .putExtra(PlayerActivity.X_TITLE, title).putExtra(PlayerActivity.X_TMDB, tmdb).putExtra(PlayerActivity.X_YEAR, year)
        .putExtra(PlayerActivity.X_SERIES, seriesTitle).putExtra(PlayerActivity.X_SEASON, season ?: -1)
        .putExtra(PlayerActivity.X_EPISODE, episode ?: -1))
}

@Composable
private fun MovieDetailScreen(v: Vod, back: () -> Unit) {
    val ctx = LocalContext.current
    var info by remember { mutableStateOf<VodInfo?>(null) }
    var dl by remember { mutableStateOf<DlRequest?>(null) }
    LaunchedEffect(v.id) { info = runCatching { Xtream.vodInfo(v.id, v.ext) }.getOrNull() }
    val title = Xtream.cleanTitle(v.name)
    val year = info?.year ?: Xtream.yearIn(v.name)
    val ext = info?.ext ?: v.ext
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = back) { Text("← Back") }
        Text(v.name, style = MaterialTheme.typography.headlineSmall)
        info?.plot?.let { Text(it, Modifier.padding(vertical = 8.dp)) }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { play(ctx, "movie", v.id, ext, title, info?.tmdbId, year, null, null, null) }) { Text("Play") }
            OutlinedButton(onClick = { dl = DlRequest("movie", v.id, ext, title, null, null, null, info?.tmdbId, year) }) { Text("Download") }
        }
    }
    dl?.let { DownloadDialog(it) { dl = null } }
}

@Composable
private fun SeriesDetailScreen(s: Series, back: () -> Unit) {
    val ctx = LocalContext.current
    var d by remember { mutableStateOf<SeriesDetail?>(null) }
    var err by remember { mutableStateOf<String?>(null) }
    var dl by remember { mutableStateOf<DlRequest?>(null) }
    LaunchedEffect(s.id) { runCatching { Xtream.seriesInfo(s.id) }.onSuccess { d = it }.onFailure { err = it.safe() } }
    val seriesTitle = Xtream.cleanTitle(s.name)
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        TextButton(onClick = back) { Text("← Back") }
        Text(s.name, style = MaterialTheme.typography.headlineSmall)
        err?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        val det = d
        if (det == null && err == null) CircularProgressIndicator()
        det?.let {
            det.plot?.let { p -> Text(p, Modifier.padding(vertical = 8.dp), maxLines = 4) }
            LazyColumn {
                det.seasons.forEach { (season, eps) ->
                    item { Text("Season $season", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 12.dp)) }
                    items(eps, key = { it.id }) { e ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text("E${e.num}  ${e.title}", Modifier.weight(1f))
                            TextButton(onClick = { play(ctx, "series", e.id, e.ext, e.title, det.tmdbId, null, seriesTitle, e.season, e.num) }) { Text("Play") }
                            TextButton(onClick = { dl = DlRequest("series", e.id, e.ext, e.title, seriesTitle, e.season, e.num, det.tmdbId, null) }) { Text("Download") }
                        }
                    }
                }
            }
        }
    }
    dl?.let { DownloadDialog(it) { dl = null } }
}

// ---------- Download dialog ----------
@Composable
fun DownloadDialog(req: DlRequest, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val free = remember { Storage.freeBytes(ctx) }
    var size by remember { mutableLongStateOf(-2L) } // -2 loading, -1 unknown
    var existing by remember { mutableStateOf<com.yuta4k.companion.data.DownloadItem?>(null) }
    var wantSub by remember { mutableStateOf(false) }
    var lang by remember { mutableStateOf(App.store.subLang) }
    val permitted = App.store.downloadsPermitted
    val osOk = App.store.osConfigured()
    LaunchedEffect(req) {
        size = Xtream.contentLength(req.kind, req.streamId, req.ext)
        existing = withContext(Dispatchers.IO) { App.db.dao().findActiveOrDone("${req.kind}:${req.streamId}") }
    }
    val tooBig = size > 0 && size > free
    fun fmt(b: Long) = Formatter.formatFileSize(ctx, b)
    fun start(copy: Boolean) {
        scope.launch {
            Engine.enqueue(ctx, req, if (wantSub && osOk) lang else null, copy)
            onDismiss()
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (req.seriesTitle != null) "${req.seriesTitle} S${req.season}E${req.episode}" else req.title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Quality: ${req.ext.uppercase()} container (resolution not reported by the server)")
                Text("Estimated size: " + when (size) { -2L -> "checking…"; -1L -> "unknown"; else -> fmt(size) })
                Text("Free space: ${fmt(free)} (device storage)")
                Text("Destination: ${Storage.destinationLabel(ctx, App.store.destTree)}")
                if (osOk) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(wantSub, { wantSub = it }); Text("Also download a subtitle")
                    }
                    if (wantSub) LangPicker(lang, { lang = it })
                } else Text("Add your OpenSubtitles details in Settings to download subtitles too.", style = MaterialTheme.typography.bodySmall)
                if (!permitted) Text("Downloads are disabled. In Settings, confirm that your provider permits downloads.", color = MaterialTheme.colorScheme.error)
                if (tooBig) Text("Not enough free storage for this file.", color = MaterialTheme.colorScheme.error)
                existing?.let { Text("Already ${it.status.lowercase()} — see Downloads. You can still make another copy.") }
            }
        },
        confirmButton = {
            if (existing != null) TextButton(enabled = permitted && !tooBig, onClick = { start(true) }) { Text("Download another copy") }
            else TextButton(enabled = permitted && !tooBig && size != -2L, onClick = { start(false) }) { Text("Start Download") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
