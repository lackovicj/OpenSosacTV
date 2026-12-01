package io.github.lackovicj.opensosactv.api

enum class Kind { Movie, Serial, Episode }

data class Ratings(val csfd: Int? = null, val imdb: Double? = null)

/** "en+cztit" → audio "en", titulky "cz". */
data class LanguageTrack(val audio: String, val subtitles: String?, val raw: String)

data class Watch(val position: Int?, val duration: Int?) {
    val progress: Float get() = if (position != null && duration != null && duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f

    /** Plugin považuje > 80 % za dokoukané. */
    val finished: Boolean get() = progress > 0.8f
}

/**
 * Film, seriál nebo epizoda. Jedna třída místo hierarchie: UI s nimi zachází
 * skoro stejně a pole, která danému druhu nedávají smysl, jsou prázdná.
 */
data class MediaItem(
    val id: Int,
    val kind: Kind,
    val title: String,
    val originalTitle: String? = null,
    val year: Int? = null,
    val description: String? = null,
    val poster: String? = null,
    val backdrop: String? = null,
    val quality: String? = null,
    val languages: List<LanguageTrack> = emptyList(),
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val ratings: Ratings = Ratings(),
    val ageRating: Int? = null,
    val duration: Int? = null,
    val watch: Watch = Watch(null, null),
    /** Link ID pro Streamuj (filmy a epizody). */
    val streamId: String? = null,
    val directors: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    // Seriál
    val seasonCount: Int? = null,
    val episodeCount: Int? = null,
    // Epizoda
    val season: Int = 0,
    val episode: Int = 0,
    val episodeTitle: String? = null,
    val serialTitle: String? = null,
    val serialId: Int? = null,
    val thumbnail: String? = null,
) {
    val key: String get() = "${kind.name}-$id"
    val playable: Boolean get() = kind != Kind.Serial

    /** Obrázek na šířku: náhled epizody, fanart, nebo plakát. */
    val wideImage: String? get() = thumbnail ?: backdrop ?: poster
}

data class Season(val number: Int, val episodes: List<MediaItem>)

data class SerialDetail(
    val serialId: Int,
    val seasons: List<Season>,
    /** Metadata seriálu (názvy, rok) z klíče `info`, pokud je API poslalo. */
    val info: MediaItem? = null,
) {
    val allEpisodes: List<MediaItem> get() = seasons.flatMap { it.episodes }
}

data class Page(val items: List<MediaItem>, val page: Int, val hasMore: Boolean)

fun formatEpisodeCode(season: Int, episode: Int): String =
    "S${season.toString().padStart(2, '0')}E${episode.toString().padStart(2, '0')}"
