package io.github.lackovicj.opensosactv.api

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.security.MessageDigest

const val CLIENT_VERSION = "19"
const val DEFAULT_SOSAC_DOMAIN = "kodi-api.sosac.to"
const val DEFAULT_STREAMING_PROVIDER = "www.streamuj.tv"
private const val AUTH_SALT = "EWs5yVD4QF2sshGm22EWVa"
private const val PAGE_SIZE = 40

fun md5(s: String): String =
    MessageDigest.getInstance("MD5").digest(s.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** Hash pro katalogové API: md5(md5("user:heslo") + sůl). */
fun sosacPasswordHash(username: String, password: String): String = md5(md5("$username:$password") + AUTH_SALT)

/** Hash pro Streamuj: md5(heslo). */
fun streamujPasswordHash(password: String): String = md5(password)

data class Credentials(val username: String, val passwordHash: String)

/** Klient katalogu (kodi-api.sosac.to), stejné endpointy jako Kodi plugin. */
class SosacApi(private val domain: String, private val credentials: Credentials?) {
    val isAuthenticated: Boolean get() = credentials != null

    private fun url(path: String, params: Map<String, Any?> = emptyMap()): HttpUrl =
        "https://$domain/".toHttpUrl().newBuilder().addPathSegments(path).apply {
            for ((k, v) in params) if (v != null) addQueryParameter(k, v.toString())
            credentials?.let {
                addQueryParameter("username", it.username)
                addQueryParameter("password", it.passwordHash)
            }
        }.build()

    private fun requireAuth(what: String) {
        if (credentials == null) throw ApiException(ApiException.Kind.Unauthorized, "$what vyžaduje přihlášení k Sosáči")
    }

    private suspend fun page(path: String, params: Map<String, Any?>, page: Int, map: (JSONObject) -> MediaItem): Page {
        val list = objects(Http.json(url(path, params + mapOf("pocet" to PAGE_SIZE, "stranka" to page))))
        return Page(list.map(map), page, list.size >= PAGE_SIZE)
    }

    /** Seznam podle zdroje: movie / serial / episode a typu (popular, queue, …). */
    suspend fun list(kind: Kind, type: String, page: Int = 1): Page {
        if (type in PERSONAL_LISTS) requireAuth("Seznam „$type“")
        return when (kind) {
            Kind.Movie -> page("movies/lists/$type", emptyMap(), page, ::normalizeMovie)
            Kind.Serial -> page("serials/lists/$type", emptyMap(), page, ::normalizeSerial)
            Kind.Episode -> page("episodes/lists/$type", emptyMap(), page) { normalizeEpisode(it) }
        }
    }

    suspend fun byGenre(kind: Kind, genre: String, page: Int = 1): Page = when (kind) {
        Kind.Serial -> page("serials/lists/by-genre", mapOf("g" to genre), page, ::normalizeSerial)
        else -> page("movies/lists/by-genre", mapOf("g" to genre), page, ::normalizeMovie)
    }

    suspend fun search(kind: Kind, query: String, page: Int = 1): Page = when (kind) {
        Kind.Serial -> page("serials/simple-search", mapOf("q" to query), page, ::normalizeSerial)
        else -> page("movies/simple-search", mapOf("q" to query), page, ::normalizeMovie)
    }

    suspend fun movie(id: Int): MediaItem = normalizeMovie(Http.json(url("movies/$id")) as? JSONObject ?: badShape())

    suspend fun episode(id: Int): MediaItem = normalizeEpisode(Http.json(url("episodes/$id")) as? JSONObject ?: badShape())

    suspend fun serialEpisodes(serialId: Int, serialTitle: String?): SerialDetail =
        normalizeSerialDetail(serialId, Http.json(url("serials/$serialId")), serialTitle)

    /**
     * Metadata seriálu podle ID. API na to endpoint nemá, ale `episodes/<id>`
     * první epizody nese názvy, popis, žánry, plakát a fanart seriálu.
     */
    suspend fun serialOverview(serialId: Int): Pair<MediaItem, SerialDetail> {
        val raw = Http.json(url("serials/$serialId"))
        val first = (raw as? JSONObject)?.let { obj ->
            obj.keys().asSequence().firstOrNull()?.let { obj.optJSONObject(it) }
                ?.let { eps -> eps.keys().asSequence().firstOrNull()?.let { eps.optJSONObject(it) } }
        }?.int("_id") ?: throw ApiException(ApiException.Kind.Http, "Seriál nemá žádné epizody")
        val ep = Http.json(url("episodes/$first")) as? JSONObject ?: badShape()
        for (k in listOf("ne", "ie", "s", "ep", "id", "l", "w", "dl")) ep.remove(k)
        ep.put("_id", serialId)
        val serial = normalizeSerial(ep)
        return serial to normalizeSerialDetail(serialId, raw, serial.title)
    }

    /** Uloží pozici přehrávání (sekundy), stejně jako player.py v Kodi. */
    suspend fun saveWatchingTime(kind: Kind, id: Int, seconds: Int) {
        requireAuth("Ukládání pozice")
        val media = if (kind == Kind.Movie) "movies" else "episodes"
        val body = JSONObject().put("time", seconds.coerceAtLeast(0)).toString().toRequestBody(Http.JSON)
        Http.bytes(url("$media/$id/watching-time", mapOf("d" to CLIENT_VERSION)), body)
    }

    suspend fun setQueued(kind: Kind, id: Int, queued: Boolean) {
        requireAuth("Chci vidět")
        val media = if (kind == Kind.Serial) "serials" else "movies"
        Http.bytes(url("$media/$id/${if (queued) "into-queue" else "off-queue"}"), Http.emptyBody())
    }

    suspend fun queueIds(kind: Kind): Set<Int> = list(kind, "queue").items.map { it.id }.toSet()

    /** Osobní seznam bez platného účtu vrací 401. */
    suspend fun verify() {
        requireAuth("Ověření")
        Http.json(url("movies/lists/queue", mapOf("pocet" to 1, "stranka" to 1)))
    }

    private fun badShape(): Nothing = throw ApiException(ApiException.Kind.Parse, "Neočekávaná odpověď Sosáče")

    companion object {
        val PERSONAL_LISTS = setOf("queue", "unfinished", "finished")
    }
}

data class ServiceSettings(
    val sosacDomain: String = DEFAULT_SOSAC_DOMAIN,
    val streamingProvider: String = DEFAULT_STREAMING_PROVIDER,
    /** Aktuální téma v češtině, např. „Vánoční filmy“. */
    val currentTopic: String? = null,
)

private val HOSTNAME = Regex("^[a-z0-9.-]+\\.[a-z]{2,}$", RegexOption.IGNORE_CASE)

/** Discovery: aktuální domény Sosáče a Streamuj. */
suspend fun discoverSettings(): ServiceSettings {
    val raw = Http.json("https://$DEFAULT_SOSAC_DOMAIN/settings".toHttpUrl()) as? JSONObject ?: return ServiceSettings()
    return parseSettings(raw)
}

fun parseSettings(raw: JSONObject): ServiceSettings {
    val domain = raw.str("domain")?.takeIf { HOSTNAME.matches(it) } ?: DEFAULT_SOSAC_DOMAIN
    val provider = raw.str("streaming_provider")?.takeIf { HOSTNAME.matches(it) } ?: DEFAULT_STREAMING_PROVIDER
    val topic = raw.str("current_topic")?.split('|')?.lastOrNull()?.trim()?.ifEmpty { null }
    return ServiceSettings(domain, provider, topic)
}
