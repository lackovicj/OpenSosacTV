package io.github.lackovicj.opensosactv.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.nio.ByteBuffer
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Kvality od nejlepší. */
val STREAM_QUALITIES = listOf("UHD", "FHD", "HD", "SD")

data class StreamujAccount(
    val valid: Boolean,
    val vip: Boolean,
    /** Konec VIP, pokud ho API poslalo čitelně. */
    val vipUntil: String?,
    val message: String?,
)

data class StreamVariant(
    /** CZ, SK, EN… */
    val language: String,
    val quality: String,
    /** URL „kroku 2“: GET vrátí text s finální adresou videa (vázanou na IP). */
    val resolveUrl: String,
) {
    val label: String get() = "$language · ${qualityName(quality)}"
}

data class SubtitleTrack(val language: String, val label: String, val url: String)

data class StreamOptions(val variants: List<StreamVariant>, val subtitles: List<SubtitleTrack>, val warning: String?)

fun qualityName(q: String): String = when (q.uppercase()) {
    "UHD" -> "4K"
    "FHD" -> "Full HD"
    else -> q.uppercase()
}

/** json_api_player.php na streamuj.tv, stejně jako stream_api.py v Kodi pluginu. */
class StreamujApi(private val provider: String, private val credentials: Credentials?) {
    val hasAccount: Boolean get() = credentials != null

    private fun api(params: Map<String, Any?>): HttpUrl =
        "https://$provider/json_api_player.php".toHttpUrl().newBuilder().apply {
            for ((k, v) in params) if (v != null) addQueryParameter(k, v.toString())
        }.build()

    suspend fun checkUser(): StreamujAccount {
        val c = credentials ?: return StreamujAccount(false, false, null, "Chybí účet Streamuj")
        val raw = Http.json(api(mapOf("action" to "check-user", "login" to c.username, "password" to c.passwordHash, "passwordinmd5" to 1))) as? JSONObject
            ?: throw ApiException(ApiException.Kind.Parse, "Neočekávaná odpověď Streamuj")
        // result: 0 = špatné údaje, 1 = účet bez VIP, 2 = VIP.
        val result = raw.int("result") ?: 0
        return StreamujAccount(
            valid = result == 1 || result == 2,
            vip = result == 2,
            vipUntil = if (result == 2) formatExpiration(raw.opt("expiration")) else null,
            message = raw.str("errormessage")?.takeIf { it != "0" },
        )
    }

    /** Krok 1: jazyky, kvality a titulky pro link ID z katalogu. */
    suspend fun streamOptions(streamId: String, location: Int = 1): StreamOptions {
        val raw = Http.json(
            api(
                mapOf(
                    "action" to "get-video-links",
                    "d" to CLIENT_VERSION,
                    "link" to streamId,
                    "login" to credentials?.username,
                    "password" to credentials?.passwordHash,
                    "location" to location,
                ),
            ),
        ) as? JSONObject ?: throw ApiException(ApiException.Kind.Parse, "Neočekávaná odpověď Streamuj")
        val options = parseStreamOptions(raw)
        if (credentials == null && options.variants.isNotEmpty() && options.warning == null) {
            return options.copy(warning = "Bez účtu Streamuj se přehraje jen ukázka. Přidej účet v Profilu.")
        }
        return options
    }

    /** Krok 2: finální URL videa. Volat až těsně před přehráním. */
    suspend fun resolve(variant: StreamVariant): String {
        val url = variant.resolveUrl.toHttpUrlOrNull() ?: throw ApiException(ApiException.Kind.Parse, "Neplatný odkaz Streamuj")
        val text = Http.text(url)
        if (!Regex("^https?://", RegexOption.IGNORE_CASE).containsMatchIn(text)) {
            throw ApiException(ApiException.Kind.Parse, "Streamuj nevrátil adresu videa: ${text.take(160)}")
        }
        return text
    }

    /** Titulky jako UTF-8 text (české SRT bývají ve windows-1250). */
    suspend fun subtitleText(track: SubtitleTrack): String {
        val url = track.url.toHttpUrlOrNull() ?: throw ApiException(ApiException.Kind.Parse, "Neplatný odkaz na titulky")
        return decodeSubtitles(Http.bytes(url))
    }
}

fun parseStreamOptions(raw: JSONObject): StreamOptions {
    val variants = mutableListOf<StreamVariant>()
    val subtitles = mutableListOf<SubtitleTrack>()
    val urls = raw.optJSONObject("URL")
    if (urls != null) {
        for (language in urls.keys()) {
            val entries = urls.optJSONObject(language) ?: continue
            for (key in entries.keys()) {
                if (key == "subtitles") {
                    val subs = entries.optJSONObject("subtitles") ?: continue
                    for (label in subs.keys()) subs.optString(label).ifEmpty { null }?.let { subtitles += SubtitleTrack(language, label, it) }
                    continue
                }
                val value = entries.opt(key) as? String ?: continue
                if (value.isNotEmpty()) variants += StreamVariant(language.uppercase(), key.uppercase(), value)
            }
        }
    }
    val message = raw.str("errormessage")?.takeIf { it != "0" }
    if (variants.isEmpty() && message == null) return StreamOptions(variants, subtitles, "Pro tento titul nejsou dostupné žádné streamy.")
    return StreamOptions(variants, subtitles, message)
}

/** Jazyky podle priority, v rámci jazyka přesná kvalita, pak nejbližší horší, pak lepší. */
fun pickVariant(variants: List<StreamVariant>, languages: List<String>, quality: String): StreamVariant? {
    if (variants.isEmpty()) return null
    val target = STREAM_QUALITIES.indexOf(quality.uppercase()).coerceAtLeast(0)
    fun rank(q: String): Int {
        val i = STREAM_QUALITIES.indexOf(q.uppercase())
        if (i == -1) return 1000
        return if (i >= target) i - target else 100 + (target - i)
    }
    val order = languages.map { it.uppercase() }.toMutableList()
    for (v in variants) if (v.language !in order) order += v.language
    for (lang in order) {
        val candidates = variants.filter { it.language == lang }
        if (candidates.isNotEmpty()) return candidates.minByOrNull { rank(it.quality) }
    }
    return variants.first()
}

/** Titulky jen když audio není v prvním preferovaném jazyce. */
fun pickSubtitle(options: StreamOptions, variant: StreamVariant, languages: List<String>): SubtitleTrack? {
    val primary = languages.firstOrNull()?.uppercase() ?: return null
    if (variant.language == primary) return null
    val forVariant = options.subtitles.filter { it.language == variant.language }
    val pool = forVariant.ifEmpty { options.subtitles }
    val wanted = primary.lowercase()
    return pool.firstOrNull { it.label.lowercase().contains(wanted) || it.label.lowercase().startsWith("cz") } ?: pool.firstOrNull()
}

/** Neresumovat, když zbývá méně než 60 s nebo je zhlédnuto méně než 10 s. */
fun resumePosition(item: MediaItem): Int {
    val pos = item.watch.position ?: 0
    val dur = item.duration ?: 0
    if (pos < 10) return 0
    if (dur > 0 && pos > dur - 60) return 0
    return pos
}

/** Posledních 60 s se ukládá jako celá délka (= dokoukáno), stejně jako plugin. */
fun normalizePosition(position: Int, duration: Int): Int {
    val pos = position.coerceAtLeast(0)
    return if (duration > 0 && pos >= duration - 60) duration else pos
}

fun findNextEpisode(detail: SerialDetail, current: MediaItem): MediaItem? {
    val all = detail.allEpisodes
    val idx = all.indexOfFirst { it.season == current.season && it.episode == current.episode }
    return if (idx >= 0) all.getOrNull(idx + 1) else null
}

/** Rozkoukaná epizoda, jinak první po poslední dokoukané. */
fun findContinueEpisode(detail: SerialDetail): MediaItem? {
    val all = detail.allEpisodes
    all.firstOrNull { (it.watch.position ?: 0) > 0 && !it.watch.finished }?.let { return it }
    val lastFinished = all.indexOfLast { it.watch.finished }
    return all.getOrNull(lastFinished + 1) ?: all.firstOrNull()
}

fun decodeSubtitles(bytes: ByteArray): String {
    val text = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes)).toString()
    } catch (_: Exception) {
        String(bytes, Charset.forName("windows-1250"))
    }
    return text.removePrefix("\uFEFF")
}

private fun formatExpiration(v: Any?): String? {
    val s = v?.toString()?.trim().orEmpty()
    if (s.isEmpty() || s == "0") return null
    val n = s.toLongOrNull()
    if (n != null) {
        if (n <= 0) return null
        val ms = if (n < 1_000_000_000_000L) n * 1000 else n
        return SimpleDateFormat("d. M. yyyy", Locale("cs")).format(Date(ms))
    }
    return s
}
