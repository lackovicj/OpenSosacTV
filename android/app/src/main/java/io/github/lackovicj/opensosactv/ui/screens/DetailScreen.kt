package io.github.lackovicj.opensosactv.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.ButtonDefaults
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.api.SerialDetail
import io.github.lackovicj.opensosactv.api.findContinueEpisode
import io.github.lackovicj.opensosactv.api.formatEpisodeCode
import io.github.lackovicj.opensosactv.api.resumePosition
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.Ink3
import io.github.lackovicj.opensosactv.ui.LocalApp
import io.github.lackovicj.opensosactv.ui.LocalNav
import io.github.lackovicj.opensosactv.ui.Route
import io.github.lackovicj.opensosactv.ui.components.Backdrop
import io.github.lackovicj.opensosactv.ui.components.Chip
import io.github.lackovicj.opensosactv.ui.components.ContentEnd
import io.github.lackovicj.opensosactv.ui.components.ContentStart
import io.github.lackovicj.opensosactv.ui.components.Load
import io.github.lackovicj.opensosactv.ui.components.PivotScroll
import io.github.lackovicj.opensosactv.ui.components.Spinner
import io.github.lackovicj.opensosactv.ui.components.WideCard
import io.github.lackovicj.opensosactv.ui.components.metaLine
import io.github.lackovicj.opensosactv.ui.components.rememberFocus
import io.github.lackovicj.opensosactv.ui.components.rememberLoad
import io.github.lackovicj.opensosactv.ui.components.remainingLabel
import kotlinx.coroutines.launch

@Composable
fun DetailScreen(initial: MediaItem) {
    val nav = LocalNav.current
    BackHandler { nav.pop() }
    if (initial.kind == Kind.Serial) SerialDetailScreen(initial) else MovieDetailScreen(initial)
}

@Composable
private fun MovieDetailScreen(initial: MediaItem) {
    val app = LocalApp.current
    val nav = LocalNav.current
    // Čerstvá data kvůli pozici přehrávání (mohla se změnit v přehrávači).
    val (state, _) = rememberLoad(null, initial.key, app.session) { app.sosac.movie(initial.id) }
    val item = (state as? Load.Ok)?.value ?: initial
    val resume = resumePosition(item)

    Box(Modifier.fillMaxSize()) {
        Backdrop(item.backdrop ?: item.poster, widthFraction = 0.8f, heightFraction = 1f)
        Column(Modifier.fillMaxSize().padding(start = ContentStart, top = 56.dp, end = ContentEnd)) {
            Info(item, descriptionLines = 5)
            Spacer(Modifier.padding(top = 22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                // Tlačítka až s čerstvými daty: jinak by „Přehrát“ přeskočilo
                // na „Pokračovat“ a fokus by se vykreslil špatně.
                if (state is Load.Loading) {
                    Spinner()
                } else if (resume > 0) {
                    ActionButton("Pokračovat" + (remainingLabel(item)?.let { " · $it" } ?: ""), Icons.Filled.PlayArrow, "play", isDefault = true) {
                        nav.push(Route.Play(item))
                    }
                    ActionButton("Od začátku", Icons.Filled.Refresh, "restart") { nav.push(Route.Play(item, fromStart = true)) }
                } else {
                    ActionButton("Přehrát", Icons.Filled.PlayArrow, "play", isDefault = true) { nav.push(Route.Play(item, fromStart = true)) }
                }
                if (state !is Load.Loading) QueueButton(item)
            }
            People(item)
        }
    }
}

@Composable
private fun SerialDetailScreen(initial: MediaItem) {
    val app = LocalApp.current
    val nav = LocalNav.current
    // Seriál otevřený jen podle ID nemá metadata: dotáhnou se z první epizody.
    val needsOverview = initial.description == null && initial.poster == null
    val (state, _) = rememberLoad(null, initial.key, app.session) {
        if (needsOverview) app.sosac.serialOverview(initial.id)
        else initial to app.sosac.serialEpisodes(initial.id, initial.title)
    }
    val loaded = (state as? Load.Ok)?.value
    val serial = loaded?.first ?: initial
    val detail: SerialDetail? = loaded?.second
    val next = detail?.let { findContinueEpisode(it) }
    var season by rememberSaveable(initial.key) { mutableStateOf<Int?>(null) }
    val activeSeason = season ?: next?.season ?: detail?.seasons?.firstOrNull()?.number

    Box(Modifier.fillMaxSize()) {
        Backdrop(serial.backdrop ?: serial.poster, widthFraction = 0.8f, heightFraction = 1f)
        Column(Modifier.fillMaxSize().padding(top = 44.dp)) {
            Column(Modifier.padding(start = ContentStart, end = ContentEnd)) {
                Info(serial, descriptionLines = 3)
                Spacer(Modifier.padding(top = 16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    if (next != null) {
                        val started = (next.watch.position ?: 0) > 0 || detail.allEpisodes.any { it.watch.finished }
                        val label = (if (started) "Pokračovat " else "Přehrát ") + formatEpisodeCode(next.season, next.episode)
                        ActionButton(label, Icons.Filled.PlayArrow, "play", isDefault = true) {
                            nav.push(Route.Play(next.copy(serialTitle = next.serialTitle ?: serial.title)))
                        }
                    } else if (state is Load.Loading) {
                        Spinner()
                    }
                    QueueButton(serial)
                }
            }
            if (detail != null && detail.seasons.isNotEmpty()) {
                if (detail.seasons.size > 1) {
                    PivotScroll(ContentStart) {
                        LazyRow(
                            state = rememberLazyListState(),
                            contentPadding = PaddingValues(start = ContentStart, end = ContentEnd, top = 18.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            items(detail.seasons, key = { it.number }) { s ->
                                Chip("${s.number}. série", selected = s.number == activeSeason, onClick = { season = s.number })
                            }
                        }
                    }
                }
                val episodes = detail.seasons.firstOrNull { it.number == activeSeason }?.episodes.orEmpty()
                PivotScroll(ContentStart) {
                    LazyRow(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(start = ContentStart, end = ContentEnd, top = 14.dp, bottom = 24.dp),
                        horizontalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        itemsIndexed(episodes, key = { _, e -> e.key }) { _, ep ->
                            WideCard(
                                ep,
                                width = 210.dp,
                                title = "${ep.episode}. ${ep.episodeTitle}",
                                subtitle = remainingLabel(ep) ?: if (ep.watch.finished) "Zhlédnuto" else null,
                                onClick = { nav.push(Route.Play(ep.copy(serialTitle = ep.serialTitle ?: serial.title))) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Info(item: MediaItem, descriptionLines: Int) {
    Column(Modifier.fillMaxWidth(0.62f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(item.title, style = MaterialTheme.typography.displaySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
        item.originalTitle?.let { Text(it, style = MaterialTheme.typography.titleMedium, color = Ink3, maxLines = 1) }
        Text(metaLine(item), style = MaterialTheme.typography.labelMedium, color = Ink2, maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (item.genres.isNotEmpty()) {
            Text(item.genres.take(4).joinToString(" · "), style = MaterialTheme.typography.labelMedium, color = Ink3, maxLines = 1)
        }
        item.description?.let { Text(it, style = MaterialTheme.typography.bodyLarge, color = Ink2, maxLines = descriptionLines, overflow = TextOverflow.Ellipsis) }
    }
}

@Composable
private fun People(item: MediaItem) {
    Column(Modifier.fillMaxWidth(0.62f).padding(top = 22.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        if (item.directors.isNotEmpty()) Text("Režie: " + item.directors.take(3).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Ink3, maxLines = 1)
        if (item.cast.isNotEmpty()) Text("Hrají: " + item.cast.take(6).joinToString(", "), style = MaterialTheme.typography.bodySmall, color = Ink3, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ActionButton(label: String, icon: ImageVector, focusKey: String, isDefault: Boolean = false, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.rememberFocus(focusKey, isDefault),
        contentPadding = ButtonDefaults.ButtonWithIconContentPadding,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
        Text(label)
    }
}

@Composable
private fun QueueButton(item: MediaItem) {
    val app = LocalApp.current
    if (!app.isLoggedIn) return
    val scope = rememberCoroutineScope()
    val queuedNow = app.queued[item.kind]?.contains(item.id) == true
    var busy by remember { mutableStateOf(false) }
    ActionButton(if (queuedNow) "V seznamu" else "Chci vidět", if (queuedNow) Icons.Filled.Check else Icons.Filled.Add, "queue") {
        if (busy) return@ActionButton
        busy = true
        scope.launch {
            runCatching { app.sosac.setQueued(item.kind, item.id, !queuedNow) }.onSuccess {
                val set = app.queued[item.kind].orEmpty()
                app.queued = app.queued + (item.kind to if (queuedNow) set - item.id else set + item.id)
                app.invalidate("rows-")
            }
            busy = false
        }
    }
    Spacer(Modifier.width(0.dp))
}
