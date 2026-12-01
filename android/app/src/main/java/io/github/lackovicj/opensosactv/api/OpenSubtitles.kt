package io.github.lackovicj.opensosactv.api

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.Charset
import java.util.zip.GZIPInputStream

/**
 * Další titulky z OpenSubtitles.org (veřejné REST API, bez účtu), když
 * Streamuj žádné nemá nebo jsou špatně načasované. Hledá se podle
 * původního názvu a roku, u epizod podle série a dílu.
 */
object OpenSubtitles {
    private const val API = "https://rest.opensubtitles.org/search"

    // Veřejný testovací User-Agent OpenSubtitles pro klienty bez registrace.
    private val headers = mapOf("X-User-Agent" to "TemporaryUserAgent", "User-Agent" to "TemporaryUserAgent")

    private val LANGS = mapOf("CZ" to "cze", "SK" to "slo", "EN" to "eng")

    /** Co hledat: film (název, rok), nebo epizoda (název seriálu, série, díl). */
    data class Query(val title: String, val year: Int?, val season: Int = 0, val episode: Int = 0) {
        val isEpisode: Boolean get() = season > 0 && episode > 0
    }

    /** Každý jazyk zvlášť (API víc jazyků v jednom dotazu odmítne), souběžně. */
    suspend fun search(query: Query, languages: List<String> = SUBTITLE_LANGUAGES): List<SubtitleTrack> = coroutineScope {
        languages.mapNotNull { LANGS[it] }
            .map { id -> async { runCatching { searchLanguage(query, id) }.getOrDefault(emptyList()) } }
            .awaitAll()
            .flatten()
    }

    private suspend fun searchLanguage(query: Query, languageId: String): List<SubtitleTrack> {
        val q = query.title.lowercase().trim()
        if (q.isEmpty()) return emptyList()
        val url = API.toHttpUrl().newBuilder().apply {
            if (query.isEpisode) addPathSegment("episode-${query.episode}")
            addPathSegment("query-$q")
            if (query.isEpisode) addPathSegment("season-${query.season}")
            addPathSegment("sublanguageid-$languageId")
        }.build()
        val text = Http.bytes(url, headers = headers).toString(Charsets.UTF_8)
        val raw = runCatching { JSONArray(text) }.getOrNull() ?: return emptyList()
        return parseOpenSubtitles(raw, query)
    }

    /** Stáhne .gz a převede do UTF-8. */
    suspend fun download(track: SubtitleTrack): String {
        val url = track.url.toHttpUrlOrNull() ?: throw ApiException(ApiException.Kind.Parse, "Neplatný odkaz na titulky")
        val gz = Http.bytes(url, headers = headers)
        return withContext(Dispatchers.Default) {
            val bytes = runCatching { GZIPInputStream(gz.inputStream()).use { it.readBytes() } }.getOrElse { gz }
            val charset = track.encoding?.let { runCatching { Charset.forName(it) }.getOrNull() }
            // UTF-8 se ověří, jiné kódování podle zdroje, jinak odhad.
            if (charset == null || charset == Charsets.UTF_8) decodeSubtitles(bytes)
            else String(bytes, charset).removePrefix("\uFEFF")
        }
    }
}

/** Výsledky hledání → titulky pro daný titul, nejstahovanější první. */
fun parseOpenSubtitles(raw: JSONArray, query: OpenSubtitles.Query): List<SubtitleTrack> {
    val wanted = normalizeTitle(query.title)
    val out = mutableListOf<SubtitleTrack>()
    for (i in 0 until raw.length()) {
        val o = raw.optJSONObject(i) ?: continue
        val format = o.optString("SubFormat").lowercase()
        if (format != "srt" && format != "vtt") continue
        val link = o.optString("SubDownloadLink").ifEmpty { null } ?: continue
        val code = when (o.optString("SubLanguageID")) {
            "cze" -> "CZ"
            "slo" -> "SK"
            "eng" -> "EN"
            else -> continue
        }
        if (query.isEpisode) {
            if (o.optString("MovieKind") != "episode") continue
            if (o.optString("SeriesSeason").toIntOrNull() != query.season) continue
            if (o.optString("SeriesEpisode").toIntOrNull() != query.episode) continue
            // MovieName epizody: "\"Breaking Bad\" Pilot".
            val series = o.optString("MovieName").substringAfter('"').substringBefore('"')
            if (!sameTitle(series, wanted)) continue
        } else {
            if (o.optString("MovieKind") != "movie") continue
            if (!sameTitle(o.optString("MovieName"), wanted) && !sameTitle(o.optString("MovieNameEng"), wanted)) continue
            val year = o.optString("MovieYear").toIntOrNull()
            if (query.year != null && year != null && kotlin.math.abs(year - query.year) > 1) continue
        }
        if (o.optString("SubBad") == "1") continue
        out += SubtitleTrack(
            language = code,
            label = code,
            url = link,
            source = SubtitleSource.OpenSubtitles,
            langCode = code,
            detail = releaseName(o),
            downloads = o.optString("SubDownloadsCnt").toIntOrNull() ?: 0,
            encoding = o.optString("SubEncoding").ifEmpty { null },
        )
    }
    return out.distinctBy { it.url }.sortedByDescending { it.downloads }
}

private fun releaseName(o: JSONObject): String? =
    (o.optString("MovieReleaseName").ifEmpty { null } ?: o.optString("SubFileName").ifEmpty { null })
        ?.trim()?.removeSuffix(".srt")?.take(48)

/** Shoda názvu: stejný, nebo jeden začíná druhým (rok pak odliší pokračování). */
private fun sameTitle(name: String, wanted: String): Boolean {
    val n = normalizeTitle(name)
    if (n.isEmpty() || wanted.isEmpty()) return false
    return n == wanted || n.startsWith("$wanted ") || wanted.startsWith("$n ")
}

/** "The Lord of the Rings: The Two Towers" i "the lord of the rings - the two towers" → stejné. */
private fun normalizeTitle(s: String): String =
    java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("\\p{M}+"), "")
        .replace("&", "and")
        .replace(Regex("[^a-z0-9]+"), " ")
        .trim()
