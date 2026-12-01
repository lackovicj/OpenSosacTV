package io.github.lackovicj.opensosactv.api

import org.json.JSONArray
import org.json.JSONObject

/*
 * Převod jednopísmenných klíčů Sosáč API na MediaItem.
 * Stejná pravidla jako src/api/normalize.ts ve webové verzi.
 */

private val TITLE_PREFERENCE = listOf("cs", "sk", "en", "us", "uk")
private val ORIGINAL_PREFERENCE = listOf("en", "us", "uk")

internal fun JSONObject.str(key: String): String? {
    if (!has(key) || isNull(key)) return null
    return when (val v = opt(key)) {
        is String -> v.ifEmpty { null }
        is Number -> v.toString()
        is JSONArray -> if (v.length() > 0) v.optString(0).ifEmpty { null } else null
        else -> null
    }
}

internal fun JSONObject.int(key: String): Int? {
    if (!has(key) || isNull(key)) return null
    return when (val v = opt(key)) {
        is Number -> v.toInt()
        is String -> v.trim().toDoubleOrNull()?.toInt()
        else -> null
    }
}

internal fun JSONObject.strList(key: String): List<String> = when (val v = opt(key)) {
    is JSONArray -> (0 until v.length()).mapNotNull { (v.opt(it) as? String)?.ifEmpty { null } }
    is String -> if (v.isNotEmpty()) listOf(v) else emptyList()
    else -> emptyList()
}

/** Objekty z pole i z mapy (API někdy vrací prázdný seznam jako `{}`). */
internal fun objects(raw: Any?): List<JSONObject> = when (raw) {
    is JSONArray -> (0 until raw.length()).mapNotNull { raw.optJSONObject(it) }
    is JSONObject -> raw.keys().asSequence().mapNotNull { raw.optJSONObject(it) }.toList()
    else -> emptyList()
}

fun normalizeNames(raw: JSONObject?): Map<String, List<String>> {
    if (raw == null) return emptyMap()
    val out = LinkedHashMap<String, List<String>>()
    for (key in raw.keys()) {
        val list = when (val v = raw.opt(key)) {
            is JSONArray -> (0 until v.length()).mapNotNull { (v.opt(it) as? String)?.ifEmpty { null } }
            is String -> if (v.isNotEmpty()) listOf(v) else emptyList()
            else -> emptyList()
        }
        if (list.isNotEmpty()) out[key] = list
    }
    return out
}

fun pickName(names: Map<String, List<String>>, preference: List<String> = TITLE_PREFERENCE): String? {
    for (key in preference) names[key]?.firstOrNull()?.let { return it }
    return names.values.firstOrNull()?.firstOrNull()
}

/** http → https, výchozí placeholdery ("defaultnis.jpg") zahodit. */
fun secureUrl(url: String?): String? {
    if (url.isNullOrBlank()) return null
    if (Regex("/defaultni[a-z]*\\.(jpg|png)$", RegexOption.IGNORE_CASE).containsMatchIn(url)) return null
    return url.replaceFirst(Regex("^http://", RegexOption.IGNORE_CASE), "https://")
}

fun parseLanguage(raw: String): LanguageTrack {
    val parts = raw.split('+')
    val audio = parts.getOrNull(0)?.ifEmpty { null } ?: raw
    val extra = parts.getOrNull(1)
    val sub = if (extra != null && extra.endsWith("tit")) extra.dropLast(3).ifEmpty { null } else null
    return LanguageTrack(audio, sub, raw)
}

private fun ratings(raw: JSONObject): Ratings {
    val c = raw.int("c")?.takeIf { it > 0 }
    val m = raw.int("m")?.takeIf { it > 0 }
    return Ratings(csfd = c, imdb = m?.let { it / 10.0 })
}

private fun base(raw: JSONObject, names: Map<String, List<String>>, kind: Kind): MediaItem {
    val id = raw.int("_id") ?: 0
    val title = pickName(names) ?: "#$id"
    val original = pickName(names, ORIGINAL_PREFERENCE)
    val duration = raw.int("dl")
    val position = if (raw.has("w") && !raw.isNull("w")) raw.int("w") else null
    return MediaItem(
        id = id,
        kind = kind,
        title = title,
        originalTitle = original?.takeIf { it != title },
        year = raw.int("y"),
        description = raw.str("p"),
        poster = secureUrl(raw.str("i")),
        backdrop = secureUrl(raw.str("b")),
        quality = raw.str("q"),
        languages = raw.strList("d").map(::parseLanguage),
        // "HTML5" je technický příznak katalogu, ne žánr.
        genres = raw.strList("g").filter { !it.equals("HTML5", ignoreCase = true) },
        countries = raw.strList("o"),
        ratings = ratings(raw),
        ageRating = raw.int("a")?.takeIf { it != 99 && it > 0 },
        duration = duration,
        watch = Watch(position, duration),
    )
}

fun normalizeMovie(raw: JSONObject): MediaItem = base(raw, normalizeNames(raw.optJSONObject("n")), Kind.Movie).copy(
    streamId = raw.str("l"),
    directors = raw.strList("s"),
    cast = raw.strList("f"),
)

fun normalizeSerial(raw: JSONObject): MediaItem = base(raw, normalizeNames(raw.optJSONObject("n")), Kind.Serial).copy(
    seasonCount = raw.int("z"),
    episodeCount = raw.int("v"),
    directors = raw.strList("s"),
    cast = raw.strList("f"),
)

/**
 * Epizoda. V seznamech je `n` název seriálu a `ne` název epizody, v detailu
 * seriálu (`serials/<id>`) `ne` chybí a `n` je název epizody.
 */
fun normalizeEpisode(raw: JSONObject, serialId: Int? = null, serialTitle: String? = null): MediaItem {
    val separate = raw.has("ne")
    val serialNames = if (separate) normalizeNames(raw.optJSONObject("n")) else emptyMap()
    val episodeNames = normalizeNames(if (separate) raw.optJSONObject("ne") else raw.optJSONObject("n"))
    val sTitle = pickName(serialNames) ?: serialTitle
    val season = raw.int("s") ?: 0
    val episode = raw.int("ep") ?: 0
    val epTitle = pickName(episodeNames) ?: "Epizoda $episode"
    val b = base(raw, if (separate) serialNames else episodeNames, Kind.Episode)
    return b.copy(
        title = if (sTitle != null) "$sTitle ${formatEpisodeCode(season, episode)}" else epTitle,
        streamId = raw.str("l"),
        season = season,
        episode = episode,
        episodeTitle = epTitle,
        serialTitle = sTitle,
        serialId = raw.int("id") ?: serialId,
        thumbnail = secureUrl(raw.str("ie")) ?: if (separate) null else b.poster,
    )
}

/** `serials/<id>` → `{ "<série>": { "<epizoda>": {...} } }`. */
fun normalizeSerialDetail(serialId: Int, raw: Any?, serialTitle: String?): SerialDetail {
    val obj = raw as? JSONObject ?: return SerialDetail(serialId, emptyList())
    val seasons = obj.keys().asSequence().mapNotNull { seasonKey ->
        val number = seasonKey.toIntOrNull() ?: return@mapNotNull null
        val eps = obj.optJSONObject(seasonKey) ?: return@mapNotNull null
        val episodes = eps.keys().asSequence().mapNotNull { epKey ->
            val ep = eps.optJSONObject(epKey) ?: return@mapNotNull null
            if (!ep.has("s")) ep.put("s", number)
            if (!ep.has("ep")) epKey.toIntOrNull()?.let { ep.put("ep", it) }
            normalizeEpisode(ep, serialId, serialTitle)
        }.sortedBy { it.episode }.toList()
        Season(number, episodes)
    }.sortedBy { it.number }.toList()
    val info = obj.optJSONObject("info")?.let { runCatching { normalizeSerial(it) }.getOrNull() }
    return SerialDetail(serialId, seasons, info)
}
