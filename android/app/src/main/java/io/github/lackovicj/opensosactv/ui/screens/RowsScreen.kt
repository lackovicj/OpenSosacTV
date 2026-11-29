package io.github.lackovicj.opensosactv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.LocalApp
import io.github.lackovicj.opensosactv.ui.LocalNav
import io.github.lackovicj.opensosactv.ui.Route
import io.github.lackovicj.opensosactv.ui.components.Backdrop
import io.github.lackovicj.opensosactv.ui.components.ContentStart
import io.github.lackovicj.opensosactv.ui.components.ErrorBox
import io.github.lackovicj.opensosactv.ui.components.Load
import io.github.lackovicj.opensosactv.ui.components.LoadingBox
import io.github.lackovicj.opensosactv.ui.components.MediaRow
import io.github.lackovicj.opensosactv.ui.components.PivotScroll
import io.github.lackovicj.opensosactv.ui.components.metaLine
import io.github.lackovicj.opensosactv.ui.components.rememberLoad
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

data class RowDef(
    val id: String,
    val title: String,
    val kind: Kind,
    val list: String,
    val wide: Boolean = false,
    /** Klik rovnou pustí video (rozkoukané filmy, nové epizody). */
    val play: Boolean = false,
    val requiresLogin: Boolean = false,
)

fun homeRows(currentTopic: String?, loggedIn: Boolean): List<RowDef> = buildList {
    add(RowDef("continue-movies", "Pokračovat ve sledování", Kind.Movie, "unfinished", wide = true, play = true, requiresLogin = true))
    add(RowDef("continue-serials", "Rozkoukané seriály", Kind.Serial, "unfinished", requiresLogin = true))
    add(RowDef("new-episodes", "Nové epizody", Kind.Episode, "last-added", wide = true, play = true))
    add(RowDef("queue-movies", "Chci vidět", Kind.Movie, "queue", requiresLogin = true))
    if (currentTopic != null) add(RowDef("current-topic", currentTopic, Kind.Movie, "current-topic"))
    add(RowDef("news-dubbing", "Novinky s dabingem", Kind.Movie, "news-with-dubbing"))
    add(RowDef("popular-movies", "Populární filmy", Kind.Movie, "popular"))
    add(RowDef("popular-serials", "Populární seriály", Kind.Serial, "popular"))
    add(RowDef("top-movies", "Nejlépe hodnocené", Kind.Movie, "top-rated"))
    add(RowDef("top-serials", "Nejlépe hodnocené seriály", Kind.Serial, "top-rated"))
    add(RowDef("last-added", "Naposledy přidané", Kind.Movie, "last-added"))
}.filter { !it.requiresLogin || loggedIn }

val myListRows = listOf(
    RowDef("my-continue", "Pokračovat ve sledování", Kind.Movie, "unfinished", wide = true, play = true),
    RowDef("my-serials", "Rozkoukané seriály", Kind.Serial, "unfinished"),
    RowDef("my-queue-movies", "Chci vidět – filmy", Kind.Movie, "queue"),
    RowDef("my-queue-serials", "Chci vidět – seriály", Kind.Serial, "queue"),
    RowDef("my-finished", "Dokoukané filmy", Kind.Movie, "finished"),
    RowDef("my-finished-serials", "Dokoukané seriály", Kind.Serial, "finished"),
)

fun openItem(nav: io.github.lackovicj.opensosactv.ui.Navigator, item: MediaItem, play: Boolean) {
    if (play && item.playable) nav.push(Route.Play(item)) else nav.push(Route.Detail(item))
}

/**
 * Obrazovka z řad (Domů, Můj seznam). Nahoře billboard vybraného titulu
 * s fanartem, pod ním řady. Všechny řady se načtou najednou, aby výchozí
 * fokus vždy padl na první neprázdnou.
 */
@Composable
fun RowsScreen(screenKey: String, defs: List<RowDef>, emptyText: String) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val (state, retry) = rememberLoad("rows-$screenKey-${defs.joinToString { it.id }}", defs, app.session) {
        coroutineScope {
            val api = app.sosac
            val results = defs.map { d -> async { runCatching { api.list(d.kind, d.list).items } } }.awaitAll()
            if (results.isNotEmpty() && results.all { it.isFailure }) throw results.first().exceptionOrNull()!!
            defs.zip(results.map { it.getOrDefault(emptyList()) }).filter { it.second.isNotEmpty() }
        }
    }

    when (state) {
        is Load.Loading -> LoadingBox()
        is Load.Failed -> ErrorBox(state.message, retry)
        is Load.Ok -> {
            val rows = state.value
            if (rows.isEmpty()) {
                ErrorBox(emptyText, retry)
                return
            }
            var focused by remember { mutableStateOf(rows.first().second.first()) }
            // Billboard se přepne až když se fokus na kartě zastaví, ne při
            // každém kroku držené šipky (šetří slabé TV).
            var hero by remember { mutableStateOf(focused) }
            LaunchedEffect(focused) {
                delay(220)
                hero = focused
            }
            Box(Modifier.fillMaxSize()) {
                Backdrop(hero.backdrop ?: hero.wideImage)
                Column(Modifier.fillMaxSize()) {
                    Hero(hero, Modifier.height(210.dp))
                    PivotScroll(46.dp) {
                        LazyColumn(
                            state = rememberLazyListState(),
                            contentPadding = PaddingValues(bottom = 200.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            itemsIndexed(rows, key = { _, r -> r.first.id }) { index, (def, items) ->
                                MediaRow(
                                    title = def.title,
                                    items = items,
                                    wide = def.wide,
                                    defaultFirst = index == 0,
                                    onClick = { openItem(nav, it, def.play) },
                                    onFocusItem = { focused = it },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Hero(item: MediaItem, modifier: Modifier = Modifier) {
    Column(
        modifier
            .fillMaxWidth(0.6f)
            .padding(start = ContentStart, top = 36.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        val title = if (item.kind == Kind.Episode) item.serialTitle ?: item.title else item.title
        Text(title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (item.kind == Kind.Episode) {
            Text(item.episodeTitle.orEmpty(), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(metaLine(item), style = MaterialTheme.typography.labelMedium, color = Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis)
        item.description?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = Ink2, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
    }
}
