package io.github.lackovicj.opensosactv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.api.Page
import io.github.lackovicj.opensosactv.ui.LocalApp
import io.github.lackovicj.opensosactv.ui.LocalNav
import io.github.lackovicj.opensosactv.ui.components.Chip
import io.github.lackovicj.opensosactv.ui.components.ContentEnd
import io.github.lackovicj.opensosactv.ui.components.ContentStart
import io.github.lackovicj.opensosactv.ui.components.ErrorBox
import io.github.lackovicj.opensosactv.ui.components.LoadingBox
import io.github.lackovicj.opensosactv.ui.components.PivotScroll
import io.github.lackovicj.opensosactv.ui.components.PosterCard
import kotlinx.coroutines.CancellationException

private val GENRES = listOf(
    "action" to "Akční", "comedy" to "Komedie", "drama" to "Drama", "thriller" to "Thrillery",
    "sci-fi" to "Sci-fi", "crime" to "Krimi", "horror" to "Horory", "animation" to "Animované",
    "family" to "Rodinné", "fantasy" to "Fantasy", "romance" to "Romantické", "documentary" to "Dokumenty",
    "adventure" to "Dobrodružné", "war" to "Válečné", "history" to "Historické", "fairytales" to "Pohádky",
    "cartoons" to "Kreslené", "biography" to "Životopisné", "mystery" to "Mysteriózní", "psychological" to "Psychologické",
    "music" to "Hudební", "sport" to "Sportovní", "western" to "Westerny", "disaster" to "Katastrofické",
    "krimi" to "Kriminálky", "realitytv" to "Reality TV", "talkshow" to "Talk show",
)

private data class Filter(val id: String, val label: String, val genre: Boolean)

private fun filters(kind: Kind): List<Filter> = buildList {
    add(Filter("popular", "Populární", false))
    add(Filter("top-rated", "Nejlépe hodnocené", false))
    if (kind == Kind.Movie) add(Filter("news-with-dubbing", "Novinky s dabingem", false))
    add(Filter("last-added", "Nově přidané", false))
    GENRES.forEach { (id, label) -> add(Filter(id, label, true)) }
}

/** Filmy / Seriály: kategorie a žánry nahoře, mřížka plakátů s dalšími stránkami. */
@Composable
fun BrowseScreen(kind: Kind) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val all = remember(kind) { filters(kind) }
    var filterId by rememberSaveable(kind) { mutableStateOf("popular") }
    val filter = all.first { it.id == filterId }

    val items = remember(kind, filterId) { mutableStateListOf<MediaItem>().apply { app.cached<Page>("browse-$kind-$filterId")?.let { addAll(it.items) } } }
    var page by remember(kind, filterId) { mutableIntStateOf(if (items.isEmpty()) 0 else 1) }
    var hasMore by remember(kind, filterId) { mutableStateOf(true) }
    var loading by remember(kind, filterId) { mutableStateOf(false) }
    var error by remember(kind, filterId) { mutableStateOf<String?>(null) }
    var request by remember(kind, filterId) { mutableIntStateOf(if (items.isEmpty()) 1 else 0) }

    LaunchedEffect(kind, filterId, request) {
        if (request == 0 || loading || !hasMore) return@LaunchedEffect
        loading = true
        error = null
        try {
            val next = page + 1
            val api = app.sosac
            val result = if (filter.genre) api.byGenre(kind, filter.id, next) else api.list(kind, filter.id, next)
            val known = items.mapTo(HashSet()) { it.key }
            items.addAll(result.items.filter { it.key !in known })
            page = next
            hasMore = result.hasMore
            if (next == 1) app.putCache("browse-$kind-$filterId", result)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
        Text(
            if (kind == Kind.Movie) "Filmy" else "Seriály",
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.padding(start = ContentStart),
        )
        PivotScroll(ContentStart) {
            LazyRow(
                state = rememberLazyListState(),
                contentPadding = PaddingValues(start = ContentStart, end = ContentEnd, top = 12.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                items(all, key = { it.id }) { f ->
                    Chip(f.label, selected = f.id == filterId, onClick = { filterId = f.id })
                }
            }
        }
        Box(Modifier.fillMaxSize()) {
            when {
                items.isEmpty() && error != null -> ErrorBox(error!!, onRetry = { request++ })
                items.isEmpty() && (loading || hasMore) -> LoadingBox()
                items.isEmpty() -> ErrorBox("Nic tu není.", null)
                else -> PivotScroll(16.dp) {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(6),
                        state = rememberLazyGridState(),
                        contentPadding = PaddingValues(start = ContentStart, end = ContentEnd, top = 16.dp, bottom = 48.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalArrangement = Arrangement.spacedBy(20.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        itemsIndexed(items, key = { _, it -> it.key }) { index, item ->
                            PosterCard(
                                item,
                                onClick = { openItem(nav, item, play = false) },
                                width = 128.dp,
                                isDefault = index == 0,
                                onFocus = { if (index >= items.size - 12 && hasMore && !loading) request++ },
                            )
                        }
                    }
                }
            }
        }
    }
}
