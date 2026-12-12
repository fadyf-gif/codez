package com.yuta4k.companion.subs

import android.content.Context
import android.net.Uri
import com.yuta4k.companion.App
import com.yuta4k.companion.dl.Storage
import com.yuta4k.companion.net.OpenSubtitles
import com.yuta4k.companion.net.SubQuery
import com.yuta4k.companion.net.Xtream

/** Saves subtitles next to a downloaded video and records the association in the database. */
object SubtitleStore {
    private val dao get() = App.db.dao()

    /** Writes (or overwrites) the subtitle for a download. Language + format are remembered for offline playback. */
    suspend fun save(ctx: Context, downloadId: Long, text: String, fmt: String, lang: String): Uri? {
        val cur = dao.get(downloadId) ?: return null
        var uri = cur.subUri?.let { Uri.parse(it) }
        if (uri != null && (cur.subFmt != fmt || !Storage.exists(ctx, uri))) { Storage.delete(ctx, uri); uri = null }
        if (uri == null) {
            uri = Storage.createTarget(ctx, cur.treeUri, "${Storage.fileBase(cur)}.$lang.$fmt", SubtitleUtil.fileMime(fmt)) ?: return null
        }
        Storage.write(ctx, uri, text.toByteArray(Charsets.UTF_8))
        dao.setSubtitle(downloadId, uri.toString(), fmt, lang)
        return uri
    }

    /** Picks the most trusted/popular non-hearing-impaired result for the requested language. */
    suspend fun autoFetch(ctx: Context, downloadId: Long, lang: String) {
        val i = dao.get(downloadId) ?: return
        val isEp = i.kind == "series"
        val q = SubQuery(
            title = Xtream.cleanTitle(if (isEp) i.seriesTitle ?: i.title else i.title),
            year = i.year, tmdbId = i.tmdbId, season = i.season, episode = i.episode, isEpisode = isEp
        )
        val results = OpenSubtitles.search(q, lang)
        val best = results.firstOrNull { !it.hearingImpaired } ?: results.firstOrNull() ?: return
        val f = OpenSubtitles.download(best.fileId)
        save(ctx, downloadId, f.text, f.format, lang)
    }
}
