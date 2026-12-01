package io.github.lackovicj.opensosactv.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.lackovicj.opensosactv.api.Credentials
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.ServiceSettings
import io.github.lackovicj.opensosactv.api.SosacApi
import io.github.lackovicj.opensosactv.api.StreamujApi
import io.github.lackovicj.opensosactv.api.discoverSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

data class Session(val sosac: Credentials?, val streamuj: Credentials?)

data class Preferences(
    /** Jazyky zvuku podle priority. */
    val languages: List<String> = listOf("CZ", "SK", "EN"),
    /** UHD / FHD / HD / SD. */
    val quality: String = "FHD",
    val autoSubtitles: Boolean = true,
    /** Jazyk titulků: CZ / SK / EN. */
    val subtitleLanguage: String = "CZ",
)

/**
 * Stav celé aplikace: účty, nastavení, klienti API a krátká cache seznamů.
 * Hesla se neukládají, jen jejich hashe (stejně jako Kodi plugin a web).
 */
class AppModel(context: Context) {
    private val prefs = context.getSharedPreferences("opensosactv", Context.MODE_PRIVATE)

    /** Pro zápisy, které musí doběhnout i po zavření obrazovky (pozice přehrávání). */
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var settings by mutableStateOf(loadSettings())
        private set
    var session by mutableStateOf(loadSession())
        private set
    var preferences by mutableStateOf(loadPreferences())
        private set

    /** Fronta „Chci vidět“ (ID filmů a seriálů) kvůli stavu tlačítka v detailu. */
    var queued by mutableStateOf<Map<Kind, Set<Int>>>(emptyMap())

    val sosac: SosacApi get() = SosacApi(settings.sosacDomain, session.sosac)
    val streamuj: StreamujApi get() = StreamujApi(settings.streamingProvider, session.streamuj)
    val isLoggedIn: Boolean get() = session.sosac != null

    /** Byl už někdy otevřený přihlašovací dialog (první spuštění). */
    var onboarded: Boolean
        get() = prefs.getBoolean("onboarded", false)
        set(v) = prefs.edit().putBoolean("onboarded", v).apply()

    private val cache = HashMap<String, Any>()

    @Suppress("UNCHECKED_CAST")
    fun <T> cached(key: String): T? = cache[key] as T?

    fun putCache(key: String, value: Any) {
        cache[key] = value
    }

    fun invalidate(prefix: String = "") {
        if (prefix.isEmpty()) cache.clear() else cache.keys.removeAll { it.startsWith(prefix) }
    }

    fun refreshSettings() {
        scope.launch {
            runCatching { discoverSettings() }.onSuccess {
                settings = it
                prefs.edit()
                    .putString("sosacDomain", it.sosacDomain)
                    .putString("streamingProvider", it.streamingProvider)
                    .putString("currentTopic", it.currentTopic)
                    .apply()
            }
        }
    }

    fun saveSession(s: Session) {
        session = s
        prefs.edit()
            .putString("sosacUser", s.sosac?.username)
            .putString("sosacHash", s.sosac?.passwordHash)
            .putString("streamujUser", s.streamuj?.username)
            .putString("streamujHash", s.streamuj?.passwordHash)
            .apply()
        queued = emptyMap()
        invalidate()
    }

    fun savePreferences(p: Preferences) {
        preferences = p
        prefs.edit()
            .putString("languages", p.languages.joinToString(","))
            .putString("quality", p.quality)
            .putBoolean("autoSubtitles", p.autoSubtitles)
            .putString("subtitleLanguage", p.subtitleLanguage)
            .apply()
    }

    fun loadQueue() {
        if (!isLoggedIn) return
        scope.launch {
            val api = sosac
            val movies = runCatching { api.queueIds(Kind.Movie) }.getOrNull()
            val serials = runCatching { api.queueIds(Kind.Serial) }.getOrNull()
            queued = mapOf(Kind.Movie to (movies ?: emptySet()), Kind.Serial to (serials ?: emptySet()))
        }
    }

    private fun loadSettings() = ServiceSettings(
        sosacDomain = prefs.getString("sosacDomain", null) ?: ServiceSettings().sosacDomain,
        streamingProvider = prefs.getString("streamingProvider", null) ?: ServiceSettings().streamingProvider,
        currentTopic = prefs.getString("currentTopic", null),
    )

    private fun loadSession(): Session {
        fun creds(user: String, hash: String): Credentials? {
            val u = prefs.getString(user, null) ?: return null
            val h = prefs.getString(hash, null) ?: return null
            return Credentials(u, h)
        }
        return Session(creds("sosacUser", "sosacHash"), creds("streamujUser", "streamujHash"))
    }

    private fun loadPreferences() = Preferences(
        languages = prefs.getString("languages", null)?.split(',')?.filter { it.isNotBlank() } ?: Preferences().languages,
        quality = prefs.getString("quality", null) ?: Preferences().quality,
        autoSubtitles = prefs.getBoolean("autoSubtitles", true),
        subtitleLanguage = prefs.getString("subtitleLanguage", null) ?: Preferences().subtitleLanguage,
    )

    /** Posun titulků v ms pro titul (podle ID), dokud aplikace běží. */
    fun subtitleOffset(itemKey: String): Long = cached<Long>("suboffset-$itemKey") ?: 0L

    fun setSubtitleOffset(itemKey: String, ms: Long) = putCache("suboffset-$itemKey", ms)
}
