package io.github.lackovicj.opensosactv.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.api.formatEpisodeCode
import io.github.lackovicj.opensosactv.api.qualityName
import io.github.lackovicj.opensosactv.ui.Accent
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.LocalApp
import kotlinx.coroutines.CancellationException

sealed interface Load<out T> {
    data object Loading : Load<Nothing>
    data class Ok<T>(val value: T) : Load<T>
    data class Failed(val message: String) : Load<Nothing>
}

/**
 * Načte data a uloží je do cache aplikace. Při návratu na obrazovku se hned
 * ukáže uložená verze a na pozadí se obnoví (stale-while-revalidate).
 */
@Composable
fun <T : Any> rememberLoad(cacheKey: String?, vararg keys: Any?, block: suspend () -> T): Pair<Load<T>, () -> Unit> {
    val app = LocalApp.current
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(*keys) {
        mutableStateOf<Load<T>>(cacheKey?.let { app.cached<T>(it) }?.let { Load.Ok(it) } ?: Load.Loading)
    }
    LaunchedEffect(*keys, attempt) {
        try {
            val value = block()
            cacheKey?.let { app.putCache(it, value) }
            state = Load.Ok(value)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (state !is Load.Ok) state = Load.Failed(e.message ?: "Něco se nepovedlo")
        }
    }
    return state to {
        state = Load.Loading
        attempt++
    }
}

@Composable
fun Spinner(modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val transition = rememberInfiniteTransition(label = "spinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart),
        label = "angle",
    )
    Canvas(modifier.size(size)) {
        val stroke = 4.dp.toPx()
        drawArc(
            color = Accent,
            startAngle = angle,
            sweepAngle = 100f,
            useCenter = false,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(this.size.width - stroke, this.size.height - stroke),
            style = Stroke(width = stroke, cap = StrokeCap.Round),
        )
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Spinner() }
}

@Composable
fun ErrorBox(message: String, onRetry: (() -> Unit)?, modifier: Modifier = Modifier) {
    val focus = remember { FocusRequester() }
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(message, style = MaterialTheme.typography.bodyLarge, color = Ink2, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 480.dp))
            if (onRetry != null) {
                Button(onClick = onRetry, modifier = Modifier.focusRequester(focus)) {
                    Icon(Icons.Filled.Refresh, contentDescription = null)
                    Text("  Zkusit znovu")
                }
                LaunchedEffect(Unit) { withFrameNanos { }; runCatching { focus.requestFocus() } }
            }
        }
    }
}

/** 9660 → „2 h 41 min“. */
fun formatDuration(seconds: Int?): String? {
    if (seconds == null || seconds < 60) return null
    val m = (seconds + 30) / 60
    val h = m / 60
    return if (h > 0) "$h h ${m % 60} min" else "$m min"
}

/** 3725 → „1:02:05“. */
fun formatClock(seconds: Long): String {
    val s = seconds.coerceAtLeast(0)
    val h = s / 3600
    val m = (s / 60) % 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun remainingLabel(item: MediaItem): String? {
    val pos = item.watch.position ?: return null
    val dur = item.duration ?: return null
    if (pos <= 0 || item.watch.finished) return null
    return formatDuration(dur - pos)?.let { "zbývá $it" }
}

private val LANG = mapOf("cz" to "CZ", "cs" to "CZ", "sk" to "SK", "en" to "EN")

fun languagesLabel(item: MediaItem): String? {
    if (item.languages.isEmpty()) return null
    return item.languages.take(3).joinToString(", ") { t ->
        val a = LANG[t.audio.lowercase()] ?: t.audio.uppercase()
        if (t.subtitles != null) "$a + ${LANG[t.subtitles.lowercase()] ?: t.subtitles.uppercase()} tit." else a
    }
}

/** Řádek pod názvem: rok · druh · délka · kvalita · hodnocení · jazyky. */
fun metaLine(item: MediaItem): String = buildList {
    when (item.kind) {
        Kind.Episode -> add(formatEpisodeCode(item.season, item.episode))
        Kind.Serial -> item.seasonCount?.let { add(if (it == 1) "1 série" else if (it in 2..4) "$it série" else "$it sérií") }
        Kind.Movie -> {}
    }
    item.year?.let { add(it.toString()) }
    formatDuration(item.duration)?.let { add(it) }
    item.quality?.let { add(qualityName(it)) }
    item.ratings.csfd?.let { add("ČSFD $it %") }
    if (item.ratings.csfd == null) item.ratings.imdb?.let { add("IMDb %.1f".format(it)) }
    languagesLabel(item)?.let { add(it) }
}.joinToString("  ·  ")
