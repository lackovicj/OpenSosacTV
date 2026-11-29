package io.github.lackovicj.opensosactv.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.LocalApp
import io.github.lackovicj.opensosactv.ui.LocalFocusMemory
import io.github.lackovicj.opensosactv.ui.LocalNav
import io.github.lackovicj.opensosactv.ui.components.ContentStart
import io.github.lackovicj.opensosactv.ui.components.MediaRow
import io.github.lackovicj.opensosactv.ui.components.PivotScroll
import io.github.lackovicj.opensosactv.ui.components.Spinner
import io.github.lackovicj.opensosactv.ui.components.TvTextField
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay

@Composable
fun SearchScreen() {
    val app = LocalApp.current
    val nav = LocalNav.current
    val memory = LocalFocusMemory.current
    var query by rememberSaveable { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pair<String, List<MediaItem>>>>(app.cached("search-results") ?: emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val fieldFocus = remember { FocusRequester() }

    // Pole dostane fokus, jen když se na obrazovku přichází poprvé (ne z detailu).
    LaunchedEffect(Unit) {
        if (memory.restorePending && memory.lastKey == null) {
            memory.restorePending = false
            withFrameNanos { }
            runCatching { fieldFocus.requestFocus() }
        }
    }

    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            message = null
            return@LaunchedEffect
        }
        delay(500)
        loading = true
        message = null
        try {
            val api = app.sosac
            val found = coroutineScope {
                val movies = async { runCatching { api.search(Kind.Movie, q).items }.getOrDefault(emptyList()) }
                val serials = async { runCatching { api.search(Kind.Serial, q).items }.getOrDefault(emptyList()) }
                listOf("Filmy" to movies.await(), "Seriály" to serials.await()).filter { it.second.isNotEmpty() }
            }
            results = found
            app.putCache("search-results", found)
            if (found.isEmpty()) message = "Nic nenalezeno."
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            message = e.message
        } finally {
            loading = false
        }
    }

    Column(Modifier.fillMaxSize().padding(top = 28.dp)) {
        Text("Hledat", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(start = ContentStart))
        Box(Modifier.padding(start = ContentStart, top = 14.dp, bottom = 8.dp).widthIn(max = 520.dp)) {
            TvTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = "Název filmu nebo seriálu",
                imeAction = ImeAction.Search,
                modifier = Modifier.focusRequester(fieldFocus),
            )
        }
        when {
            loading && results.isEmpty() -> Box(Modifier.padding(start = ContentStart, top = 24.dp)) { Spinner() }
            message != null -> Text(message!!, color = Ink2, modifier = Modifier.padding(start = ContentStart, top = 24.dp))
            else -> PivotScroll(46.dp) {
                LazyColumn(state = rememberLazyListState(), contentPadding = PaddingValues(top = 12.dp, bottom = 160.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(results, key = { it.first }) { (title, items) ->
                        MediaRow(title, items, wide = false, onClick = { openItem(nav, it, play = false) })
                    }
                }
            }
        }
    }
}
