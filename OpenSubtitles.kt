package com.yuta4k.companion.net

import com.yuta4k.companion.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException

data class SubQuery(
    val title: String, val year: String?, val tmdbId: String?,
    val season: Int?, val episode: Int?, val isEpisode: Boolean
)

data class SubResult(
    val fileId: Long, val language: String, val release: String, val fileName: String,
    val format: String, val downloads: Int, val hearingImpaired: Boolean, val hd: Boolean,
    val trusted: Boolean, val uploader: String?
)

data class SubFile(val text: String, val format: String)

/**
 * OpenSubtitles.com REST API v1 client using the USER'S OWN API key and account (Settings screen).
 * No key is embedded in this app. The User-Agent identifies this app as the API terms require.
 * Downloads count against the user's own OpenSubtitles quota.
 */
object OpenSubtitles {
    private const val BASE = "https://api.opensubtitles.com/api/v1"
    private val JSON = "application/json".toMediaType()
    @Volatile private var token: String? = null
    @Volatile private var apiBase: String = BASE

    private fun req(url: String) = Request.Builder().url(url)
        .header("Api-Key", App.store.osApiKey)
        .header("User-Agent", App.UA)
        .header("Accept", "application/json")

    private suspend fun login(force: Boolean = false): String = withContext(Dispatchers.IO) {
        token?.takeIf { !force }?.let { return@withContext it }
        val body = JSONObject().put("username", App.store.osUser).put("password", App.store.osPass)
            .toString().toRequestBody(JSON)
        val r = req("$BASE/login").post(body).build()
        App.http.newCall(r).execute().use {
            if (!it.isSuccessful) throw HttpStatus(it.code)
            val o = JSONObject(it.body!!.string())
            token = o.getString("token")
            o.optString("base_url").takeIf { b -> b.isNotEmpty() }?.let { b -> apiBase = "https://$b/api/v1" }
            token!!
        }
    }

    suspend fun search(q: SubQuery, lang: String): List<SubResult> {
        suspend fun run(useIds: Boolean): List<SubResult> = withContext(Dispatchers.IO) {
            // API requires lowercase, alphabetically ordered parameters.
            val p = sortedMapOf("languages" to lang.lowercase())
            if (q.isEpisode) {
                p["type"] = "episode"
                q.season?.let { p["season_number"] = it.toString() }
                q.episode?.let { p["episode_number"] = it.toString() }
                if (useIds && q.tmdbId != null) p["parent_tmdb_id"] = q.tmdbId else p["query"] = q.title.lowercase()
            } else {
                p["type"] = "movie"
                if (useIds && q.tmdbId != null) p["tmdb_id"] = q.tmdbId
                else { p["query"] = q.title.lowercase(); q.year?.let { p["year"] = it } }
            }
            val url = "$BASE/subtitles".toHttpUrl().newBuilder().apply { p.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
            App.http.newCall(req(url.toString()).build()).execute().use { r ->
                if (!r.isSuccessful) throw HttpStatus(r.code)
                val data = JSONObject(r.body!!.string()).optJSONArray("data") ?: return@use emptyList()
                (0 until data.length()).mapNotNull { i ->
                    val a = data.getJSONObject(i).optJSONObject("attributes") ?: return@mapNotNull null
                    val f = a.optJSONArray("files")?.optJSONObject(0) ?: return@mapNotNull null
                    val name = f.optString("file_name")
                    SubResult(
                        fileId = f.optLong("file_id"), language = a.optString("language"),
                        release = a.optString("release"), fileName = name,
                        format = name.substringAfterLast('.', "srt").lowercase(),
                        downloads = a.optInt("download_count"),
                        hearingImpaired = a.optBoolean("hearing_impaired"), hd = a.optBoolean("hd"),
                        trusted = a.optBoolean("from_trusted"),
                        uploader = a.optJSONObject("uploader")?.optString("name")?.takeIf { it.isNotEmpty() }
                    )
                }
            }
        }
        var res = run(true)
        if (res.isEmpty() && q.tmdbId != null) res = run(false)
        return res.sortedWith(compareByDescending<SubResult> { it.trusted }.thenByDescending { it.downloads })
    }

    suspend fun download(fileId: Long): SubFile {
        val tk = login()
        return withContext(Dispatchers.IO) {
            val body = JSONObject().put("file_id", fileId).toString().toRequestBody(JSON)
            var attempt = 0
            var link: String
            while (true) {
                val r = req("$apiBase/download").header("Authorization", "Bearer $tk").post(body).build()
                val resp = App.http.newCall(r).execute()
                val code = resp.code
                val text = resp.use { it.body!!.string() }
                if (code == 401 && attempt++ == 0) { login(true); continue }
                if (code == 406) throw IOException("Daily subtitle download quota reached")
                if (code !in 200..299) throw HttpStatus(code)
                link = JSONObject(text).getString("link"); break
            }
            App.http.newCall(Request.Builder().url(link).header("User-Agent", App.UA).build()).execute().use {
                if (!it.isSuccessful) throw HttpStatus(it.code)
                val t = it.body!!.string()
                SubFile(t, com.yuta4k.companion.subs.SubtitleUtil.detect(t))
            }
        }
    }
}
