package com.yuta4k.companion.ui

import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.yuta4k.companion.App
import com.yuta4k.companion.data.DownloadItem
import com.yuta4k.companion.net.*
import com.yuta4k.companion.subs.SubtitleStore
import com.yuta4k.companion.subs.SubtitleUtil
import kotlinx.coroutines.launch
import java.io.File

/**
 * Plays either a downloaded file (offline: local URI only, no server contact) or a live stream.
 * The stored subtitle is auto-loaded for downloads. "Subtitles" opens the online search dialog.
 */
class PlayerActivity : ComponentActivity() {
    companion object {
        const val X_KIND = "kind"; const val X_ID = "id"; const val X_EXT = "ext"; const val X_TITLE = "title"
        const val X_TMDB = "tmdb"; const val X_YEAR = "year"; const val X_SERIES = "series"
        const val X_SEASON = "season"; const val X_EPISODE = "episode"; const val X_DOWNLOAD_ID = "dl"
    }

    private var player: ExoPlayer? = null
    private lateinit var mediaUri: Uri
    private var downloadId = -1L
    private lateinit var query: SubQuery

    // current subtitle state (original text kept so ± sync is always relative and lossless)
    private var baseText: String? = null
    private var fmt = "srt"
    private var lang = "en"
    private var offsetMs by mutableLongStateOf(0L)
    private var subCounter = 0
    private var subFile: File? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        downloadId = intent.getLongExtra(X_DOWNLOAD_ID, -1L)
        lifecycleScope.launch {
            var startPos = 0L
            var item: DownloadItem? = null
            if (downloadId >= 0) {
                item = App.db.dao().get(downloadId)
                if (item?.fileUri == null) { finish(); return@launch }
                mediaUri = Uri.parse(item.fileUri)
                startPos = item.positionMs
                val isEp = item.kind == "series"
                query = SubQuery(Xtream.cleanTitle(if (isEp) item.seriesTitle ?: item.title else item.title),
                    item.year, item.tmdbId, item.season, item.episode, isEp)
            } else {
                val kind = intent.getStringExtra(X_KIND) ?: "movie"
                mediaUri = Uri.parse(Xtream.streamUrl(kind, intent.getStringExtra(X_ID)!!, intent.getStringExtra(X_EXT) ?: "mp4"))
                val season = intent.getIntExtra(X_SEASON, -1)
                val isEp = kind == "series"
                query = SubQuery(Xtream.cleanTitle(if (isEp) intent.getStringExtra(X_SERIES) ?: "" else intent.getStringExtra(X_TITLE) ?: ""),
                    intent.getStringExtra(X_YEAR), intent.getStringExtra(X_TMDB),
                    season.takeIf { it >= 0 }, intent.getIntExtra(X_EPISODE, -1).takeIf { it >= 0 }, isEp)
            }
            val p = ExoPlayer.Builder(this@PlayerActivity).build().also { player = it }
            // Auto-load the subtitle saved with the download (works fully offline).
            val saved = item?.subUri?.let { Uri.parse(it) }
            load(saved, item?.subFmt, item?.subLang)
            if (startPos > 0) p.seekTo(startPos)
            p.playWhenReady = true
            item?.subLang?.let { lang = it }

            setContent {
                MaterialTheme(colorScheme = darkColorScheme()) {
                    var showSubs by remember { mutableStateOf(false) }
                    Box(Modifier.fillMaxSize()) {
                        AndroidView(factory = { PlayerView(it).apply { this.player = p } }, modifier = Modifier.fillMaxSize())
                        Button(onClick = { showSubs = true }, modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)) { Text("Subtitles") }
                    }
                    if (showSubs) SubtitleDialog { showSubs = false }
                }
            }
        }
    }

    /** (Re)loads the media with an optional side-loaded subtitle, keeping position and play state. */
    private fun load(sub: Uri?, subFmt: String?, subLang: String?) {
        val p = player ?: return
        val pos = p.currentPosition; val play = p.playWhenReady
        val b = MediaItem.Builder().setUri(mediaUri)
        if (sub != null) {
            b.setSubtitleConfigurations(listOf(
                MediaItem.SubtitleConfiguration.Builder(sub)
                    .setMimeType(SubtitleUtil.playerMime(subFmt ?: "srt"))
                    .setLanguage(subLang).setSelectionFlags(C.SELECTION_FLAG_DEFAULT).build()))
        }
        p.setMediaItem(b.build(), pos)
        p.prepare(); p.playWhenReady = play
    }

    private fun applySubtitle() {
        val text = baseText ?: return
        val shifted = SubtitleUtil.shift(text, fmt, offsetMs)
        subFile?.delete()
        val f = File(cacheDir, "sub_${subCounter++}.$fmt").also { it.writeText(shifted); subFile = it }
        load(Uri.fromFile(f), fmt, lang)
        if (downloadId >= 0) App.scope.launch { SubtitleStore.save(applicationContext, downloadId, shifted, fmt, lang) }
    }

    @Composable
    private fun SubtitleDialog(onClose: () -> Unit) {
        val scope = rememberCoroutineScope()
        var l by remember { mutableStateOf(App.store.subLang) }
        var results by remember { mutableStateOf<List<SubResult>?>(null) }
        var busy by remember { mutableStateOf(false) }
        var msg by remember { mutableStateOf<String?>(null) }
        fun search() {
            if (!App.store.osConfigured()) { msg = "Add your OpenSubtitles API key and account in Settings first."; return }
            busy = true; msg = null
            scope.launch {
                runCatching { OpenSubtitles.search(query, l) }
                    .onSuccess { results = it; if (it.isEmpty()) msg = "No subtitles found." }
                    .onFailure { msg = "Search failed: ${it.safe()}" }
                busy = false
            }
        }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Search online subtitles") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(query.title + (query.year?.let { " ($it)" } ?: "") +
                        (if (query.isEpisode) "  S${query.season ?: "?"}E${query.episode ?: "?"}" else ""))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        LangPicker(l, { l = it; App.store.subLang = it })
                        Button(enabled = !busy, onClick = { search() }) { Text("Search") }
                    }
                    if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    msg?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    results?.let { list ->
                        LazyColumn(Modifier.heightIn(max = 260.dp)) {
                            items(list, key = { it.fileId }) { r ->
                                ListItem(
                                    headlineContent = { Text(r.release.ifEmpty { r.fileName }, maxLines = 2) },
                                    supportingContent = {
                                        Text(listOfNotNull(r.language, r.format.uppercase(), if (r.hd) "HD" else null,
                                            if (r.hearingImpaired) "HI" else null, if (r.trusted) "trusted" else null,
                                            "${r.downloads}↓", r.uploader).joinToString(" • "))
                                    },
                                    modifier = Modifier.clickable(enabled = !busy) {
                                        busy = true; msg = null
                                        scope.launch {
                                            runCatching { OpenSubtitles.download(r.fileId) }
                                                .onSuccess { f -> baseText = f.text; fmt = f.format; lang = r.language; offsetMs = 0; applySubtitle(); msg = "Applied." }
                                                .onFailure { e -> msg = e.message?.takeIf { e is java.io.IOException && e !is HttpStatus && it.startsWith("Daily") } ?: "Download failed: ${e.safe()}" }
                                            busy = false
                                        }
                                    })
                            }
                        }
                    }
                    HorizontalDivider()
                    Text("Sync: ${if (offsetMs >= 0) "+" else ""}${"%.1f".format(offsetMs / 1000.0)} s  (+ = later, − = earlier)")
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(-500L to "−0.5", -100L to "−0.1", 100L to "+0.1", 500L to "+0.5").forEach { (d, t) ->
                            OutlinedButton(enabled = baseText != null || downloadId >= 0, onClick = {
                                if (baseText == null) { // downloaded subtitle loaded from disk: take it as the base
                                    scope.launch { baseText = readSaved(); offsetMs += d; applySubtitle() }
                                } else { offsetMs += d; applySubtitle() }
                            }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text(t) }
                        }
                    }
                    TextButton(onClick = { baseText = null; subFile?.delete(); load(null, null, null) }) { Text("Turn subtitles off") }
                }
            },
            confirmButton = { TextButton(onClick = onClose) { Text("Close") } }
        )
    }

    private suspend fun readSaved(): String? {
        val i = App.db.dao().get(downloadId) ?: return null
        val u = i.subUri?.let { Uri.parse(it) } ?: return null
        fmt = i.subFmt ?: "srt"; i.subLang?.let { lang = it }
        return runCatching { contentResolver.openInputStream(u)?.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
    }

    override fun onStop() {
        super.onStop()
        val p = player ?: return
        if (downloadId >= 0) {
            val pos = p.currentPosition; val dur = p.duration
            val save = if (dur > 0 && dur - pos < 30_000) 0L else pos // finished -> restart next time
            App.scope.launch { App.db.dao().setPosition(downloadId, save) }
        }
        p.pause()
    }

    override fun onDestroy() {
        player?.release(); player = null
        subFile?.delete()
        super.onDestroy()
    }
}
