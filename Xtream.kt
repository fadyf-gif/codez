package com.yuta4k.companion.net

import com.yuta4k.companion.App
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class HttpStatus(val code: Int) : IOException("HTTP $code")
class NoSpace : IOException("No space")

/** Error text that is safe to show or store: OkHttp messages can contain URLs that include credentials. */
fun Throwable.safe(): String = when (this) {
    is HttpStatus -> "Server returned HTTP $code"
    is NoSpace -> "Not enough free storage"
    is UnknownHostException -> "Server not reachable"
    is SocketTimeoutException -> "Connection timed out"
    is SSLException -> "TLS/certificate error"
    is IOException -> "Network or storage error"
    else -> javaClass.simpleName
}

data class Vod(val id: String, val name: String, val ext: String)
data class Series(val id: String, val name: String)
data class VodInfo(val tmdbId: String?, val year: String?, val plot: String?, val ext: String)
data class Episode(val id: String, val season: Int, val num: Int, val title: String, val ext: String)
data class SeriesDetail(val tmdbId: String?, val plot: String?, val seasons: Map<Int, List<Episode>>)

/**
 * Minimal client for the standard Xtream-Codes `player_api.php` protocol, which the original app also speaks.
 * Does NOT touch the original app's session; it signs in on its own with credentials the user enters here.
 * VERIFY on your server: the stream path format in [streamUrl].
 */
object Xtream {
    private fun base(): HttpUrl = App.store.serverUrl.toHttpUrl()

    private fun api(vararg params: Pair<String, String>): HttpUrl {
        val b = base().newBuilder().addPathSegment("player_api.php")
            .addQueryParameter("username", App.store.username)
            .addQueryParameter("password", App.store.password)
        params.forEach { b.addQueryParameter(it.first, it.second) }
        return b.build()
    }

    private suspend fun getJson(url: HttpUrl): Any = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(url).header("User-Agent", App.UA).build()
        App.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw HttpStatus(r.code)
            JSONTokener(r.body!!.string()).nextValue()
        }
    }

    suspend fun login(server: String, user: String, pass: String): Boolean {
        App.store.serverUrl = server; App.store.username = user; App.store.password = pass
        val ok = runCatching {
            val o = getJson(api()) as JSONObject
            o.optJSONObject("user_info")?.optString("auth") == "1"
        }.getOrDefault(false)
        if (!ok) App.store.logout()
        return ok
    }

    suspend fun vod(): List<Vod> {
        val a = getJson(api("action" to "get_vod_streams")) as JSONArray
        return (0 until a.length()).map { a.getJSONObject(it) }.map {
            Vod(it.optString("stream_id"), it.optString("name"), it.optString("container_extension").ifEmpty { "mp4" })
        }
    }

    suspend fun series(): List<Series> {
        val a = getJson(api("action" to "get_series")) as JSONArray
        return (0 until a.length()).map { a.getJSONObject(it) }.map { Series(it.optString("series_id"), it.optString("name")) }
    }

    suspend fun vodInfo(id: String, fallbackExt: String): VodInfo {
        val o = getJson(api("action" to "get_vod_info", "vod_id" to id)) as JSONObject
        val info = o.optJSONObject("info")
        val date = info?.optString("releasedate").orEmpty().ifEmpty { info?.optString("release_date").orEmpty() }
        return VodInfo(
            tmdbId = info?.optString("tmdb_id")?.takeIf { it.isNotEmpty() && it != "0" },
            year = date.take(4).takeIf { it.length == 4 && it.all(Char::isDigit) },
            plot = info?.optString("plot")?.takeIf { it.isNotEmpty() },
            ext = o.optJSONObject("movie_data")?.optString("container_extension")?.takeIf { it.isNotEmpty() } ?: fallbackExt
        )
    }

    suspend fun seriesInfo(id: String): SeriesDetail {
        val o = getJson(api("action" to "get_series_info", "series_id" to id)) as JSONObject
        val info = o.optJSONObject("info")
        val eps = o.opt("episodes")
        val out = sortedMapOf<Int, List<Episode>>()
        fun parse(arr: JSONArray, defSeason: Int?) {
            for (i in 0 until arr.length()) {
                val e = arr.getJSONObject(i)
                val s = e.optString("season").toIntOrNull() ?: defSeason ?: 1
                val ep = Episode(e.optString("id"), s, e.optString("episode_num").toIntOrNull() ?: (i + 1),
                    e.optString("title"), e.optString("container_extension").ifEmpty { "mp4" })
                out[s] = (out[s] ?: emptyList()) + ep
            }
        }
        when (eps) {
            is JSONObject -> eps.keys().forEach { k -> parse(eps.getJSONArray(k), k.toIntOrNull()) }
            is JSONArray -> for (i in 0 until eps.length()) eps.optJSONArray(i)?.let { parse(it, i + 1) }
        }
        return SeriesDetail(
            tmdbId = (info?.optString("tmdb") ?: info?.optString("tmdb_id"))?.takeIf { it.isNotEmpty() && it != "0" },
            plot = info?.optString("plot")?.takeIf { it.isNotEmpty() },
            seasons = out.mapValues { (_, v) -> v.sortedBy { it.num } }
        )
    }

    /** Standard Xtream layout: /movie/{user}/{pass}/{id}.{ext} and /series/{user}/{pass}/{id}.{ext}. */
    fun streamUrl(kind: String, id: String, ext: String): String =
        base().newBuilder()
            .addPathSegment(if (kind == "movie") "movie" else "series")
            .addPathSegment(App.store.username).addPathSegment(App.store.password)
            .addPathSegment("$id.$ext").build().toString()

    /** Size estimate via a 1-byte ranged GET (many IPTV servers reject HEAD). Returns -1 if unknown. */
    suspend fun contentLength(kind: String, id: String, ext: String): Long = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder().url(streamUrl(kind, id, ext)).header("Range", "bytes=0-0")
                .header("User-Agent", App.UA).build()
            App.http.newCall(req).execute().use { r ->
                val cr = r.header("Content-Range")
                if (r.code == 206 && cr != null) cr.substringAfter('/').toLongOrNull() ?: -1L
                else if (r.isSuccessful) r.header("Content-Length")?.toLongOrNull()?.takeIf { it > 1 } ?: -1L
                else -1L
            }
        }.getOrDefault(-1L)
    }

    private val tag = Regex("""\s*[\[(][^\])]*[\])]""")
    private val prefix = Regex("""^[A-Za-z]{2,3}\s*[-|:]\s*""")
    fun cleanTitle(raw: String): String = raw.replace(tag, "").replace(prefix, "").trim().ifEmpty { raw }
    fun yearIn(raw: String): String? = Regex("""[(\[](19|20)\d{2}[)\]]""").find(raw)?.value?.trim('(', ')', '[', ']')
}
