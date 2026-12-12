package com.yuta4k.companion.dl

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import androidx.core.content.ContextCompat
import com.yuta4k.companion.App
import com.yuta4k.companion.data.DownloadItem
import com.yuta4k.companion.data.Status
import com.yuta4k.companion.net.*
import com.yuta4k.companion.subs.SubtitleStore
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

data class DlRequest(
    val kind: String, val streamId: String, val ext: String, val title: String,
    val seriesTitle: String?, val season: Int?, val episode: Int?, val tmdbId: String?, val year: String?
)

/**
 * Download queue: max 2 concurrent transfers, HTTP Range resume, optional SAF destination.
 * Status moves to COMPLETED only after the received size is verified against the server's length.
 */
object Engine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val permits = Semaphore(2)
    val speeds = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val active = MutableStateFlow(0)
    private val dao get() = App.db.dao()

    /** Returns existing item if the same content is already queued/downloading/done and copy == false. */
    suspend fun enqueue(ctx: Context, r: DlRequest, subLang: String?, copy: Boolean): Pair<Long, DownloadItem?> {
        val prefix = "${r.kind}:${r.streamId}"
        if (!copy) dao.findActiveOrDone(prefix)?.let { return -1L to it }
        val key = if (copy) "$prefix#${System.currentTimeMillis()}" else prefix
        val id = dao.insert(
            DownloadItem(
                dupKey = key, kind = r.kind, title = r.title, seriesTitle = r.seriesTitle, season = r.season,
                episode = r.episode, streamId = r.streamId, ext = r.ext, tmdbId = r.tmdbId, year = r.year,
                treeUri = App.store.destTree, subWanted = subLang
            )
        )
        if (id > 0) start(ctx, id)
        return id to null
    }

    fun start(ctx: Context, id: Long) {
        if (jobs[id]?.isActive == true) return
        active.update { it + 1 }
        jobs[id] = scope.launch {
            try {
                dao.setStatus(id, Status.QUEUED, null)
                permits.withPermit { run(ctx.applicationContext, id) }
            } finally {
                active.update { it - 1 }
                speeds.update { it - id }
                jobs.remove(id)
            }
        }
        runCatching { ContextCompat.startForegroundService(ctx, Intent(ctx, DownloadService::class.java)) }
    }

    fun pause(id: Long) { scope.launch { jobs[id]?.cancelAndJoin(); dao.setStatus(id, Status.PAUSED, null) } }

    fun cancel(ctx: Context, id: Long) = deleteItem(ctx, id)

    fun deleteItem(ctx: Context, id: Long) {
        scope.launch {
            jobs[id]?.cancelAndJoin()
            dao.get(id)?.let { i ->
                i.fileUri?.let { Storage.delete(ctx, Uri.parse(it)) }
                i.subUri?.let { Storage.delete(ctx, Uri.parse(it)) }
            }
            dao.delete(id)
        }
    }

    /** After an app/process restart: anything that was mid-transfer is resumed from its partial file. */
    fun recover(ctx: Context) {
        scope.launch { dao.interrupted().forEach { start(ctx, it.id) } }
    }

    private suspend fun run(ctx: Context, id: Long) {
        val item = dao.get(id) ?: return
        dao.setStatus(id, Status.DOWNLOADING, null)
        try {
            var target = item.fileUri?.let { Uri.parse(it) }
            if (target == null || !Storage.exists(ctx, target)) {
                target = Storage.createTarget(ctx, item.treeUri, Storage.fileBase(item) + "." + item.ext, Storage.videoMime(item.ext))
                    ?: throw IOException("target")
                dao.setFile(id, target.toString())
            }
            val tgt: Uri = target ?: throw IOException("target")
            while (true) {
                var offset = Storage.size(ctx, tgt)
                val rb = Request.Builder().url(Xtream.streamUrl(item.kind, item.streamId, item.ext)).header("User-Agent", App.UA)
                if (offset > 0) rb.header("Range", "bytes=$offset-")
                val call = App.http.newCall(rb.build())
                val onCancel = currentCoroutineContext().job.invokeOnCompletion { call.cancel() }
                var retry = false
                try {
                    call.execute().use { resp ->
                        if (resp.code == 416 && offset > 0) {
                            val known = dao.get(id)?.totalBytes ?: 0
                            if (known > 0 && known == offset) { dao.complete(id, offset, System.currentTimeMillis()); return@use }
                            Storage.truncate(ctx, tgt); retry = true; return@use
                        }
                        if (!resp.isSuccessful) throw HttpStatus(resp.code)
                        val append = resp.code == 206 && offset > 0
                        if (!append && offset > 0) { Storage.truncate(ctx, tgt); offset = 0 }
                        val len = resp.body!!.contentLength()
                        val total = if (len > 0) len + offset else -1L
                        if (total > 0 && total - offset > Storage.freeBytes(ctx)) throw NoSpace()

                        var done = offset
                        var lastT = SystemClock.elapsedRealtime(); var lastB = done
                        resp.body!!.byteStream().use { input ->
                            Storage.openOut(ctx, tgt, append).use { out ->
                                val buf = ByteArray(64 * 1024)
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    currentCoroutineContext().ensureActive()
                                    out.write(buf, 0, n); done += n
                                    val now = SystemClock.elapsedRealtime()
                                    if (now - lastT >= 1000) {
                                        val sp = (done - lastB) * 1000 / (now - lastT)
                                        speeds.update { it + (id to sp) }
                                        dao.progress(id, done, total)
                                        lastT = now; lastB = done
                                    }
                                }
                                out.flush()
                            }
                        }
                        val finalSize = Storage.size(ctx, tgt)
                        if (total > 0 && finalSize != total) throw IOException("incomplete")
                        dao.complete(id, finalSize, System.currentTimeMillis())
                    }
                } finally { onCancel.dispose() }
                if (!retry) break
            }
            if (dao.get(id)?.status == Status.COMPLETED && item.subWanted != null && App.store.osConfigured()) {
                runCatching { SubtitleStore.autoFetch(ctx, id, item.subWanted) } // best effort; video is already safe
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            currentCoroutineContext().ensureActive()
            dao.setStatus(id, Status.FAILED, e.safe()) // partial file kept so Retry resumes it
        }
    }
}
