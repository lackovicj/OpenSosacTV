package io.github.lackovicj.opensosactv.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Border
import androidx.tv.material3.Card
import androidx.tv.material3.CardDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import coil.request.ImageRequest
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.api.formatEpisodeCode
import io.github.lackovicj.opensosactv.ui.Accent
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.LocalFocusMemory
import io.github.lackovicj.opensosactv.ui.PanelHigh

/** Vodorovný okraj obsahu: vlevo místo pro sbalené boční menu. */
val ContentStart = 84.dp
val ContentEnd = 40.dp

/**
 * Posun seznamu jako na Netflixu: fokusovaná karta drží pozici u levého
 * okraje (řady), fokusovaná řada drží pozici nahoře (sloupec řad).
 */
@OptIn(ExperimentalFoundationApi::class)
private class PivotSpec(private val pivotPx: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - pivotPx
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun PivotScroll(pivot: Dp, content: @Composable () -> Unit) {
    val px = with(LocalDensity.current) { pivot.toPx() }
    val spec = remember(px) { PivotSpec(px) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides spec, content = content)
}

/**
 * Přihlásí prvek o fokus, když se obrazovka vrací (FocusMemory) a tenhle
 * prvek byl naposledy vybraný, nebo je výchozí.
 */
@Composable
fun Modifier.rememberFocus(key: String, isDefault: Boolean): Modifier {
    val memory = LocalFocusMemory.current
    val requester = remember { FocusRequester() }
    LaunchedEffect(key) {
        val target = memory.lastKey
        if (memory.restorePending && (key == target || (target == null && isDefault))) {
            memory.restorePending = false
            // Počkat snímek: prvek musí nejdřív začít sledovat svůj stav,
            // jinak má fokus, ale nevypadá vybraně.
            withFrameNanos { }
            runCatching { requester.requestFocus() }
        }
    }
    return this
        .focusRequester(requester)
        .onFocusChanged { if (it.isFocused) memory.lastKey = key }
}

@Composable
private fun poster(url: String?, widthPx: Int): ImageRequest =
    ImageRequest.Builder(LocalContext.current).data(url).size(widthPx, widthPx * 3 / 2).build()

private val CardShape = RoundedCornerShape(10.dp)

@Composable
fun PosterCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 128.dp,
    isDefault: Boolean = false,
    onFocus: (() -> Unit)? = null,
) {
    Card(
        onClick = onClick,
        modifier = modifier
            .width(width)
            .aspectRatio(2f / 3f)
            .rememberFocus(item.key, isDefault)
            .onFocusChanged { if (it.isFocused) onFocus?.invoke() },
        shape = CardDefaults.shape(CardShape),
        scale = CardDefaults.scale(focusedScale = 1.08f),
        border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = CardShape)),
        colors = CardDefaults.colors(containerColor = PanelHigh),
    ) {
        Box(Modifier.fillMaxSize()) {
            Text(
                item.title,
                style = MaterialTheme.typography.titleSmall,
                color = Ink2,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(10.dp),
            )
            if (item.poster != null) {
                AsyncImage(
                    model = poster(item.poster, 300),
                    contentDescription = item.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Progress(item, Modifier.align(Alignment.BottomCenter))
        }
    }
}

/** Karta na šířku (rozkoukané, epizody): obrázek, pod ním název. */
@Composable
fun WideCard(
    item: MediaItem,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp = 236.dp,
    title: String? = null,
    subtitle: String? = null,
    isDefault: Boolean = false,
    onFocus: (() -> Unit)? = null,
) {
    Column(modifier.width(width)) {
        Card(
            onClick = onClick,
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .rememberFocus(item.key, isDefault)
                .onFocusChanged { if (it.isFocused) onFocus?.invoke() },
            shape = CardDefaults.shape(CardShape),
            scale = CardDefaults.scale(focusedScale = 1.06f),
            border = CardDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = CardShape)),
            colors = CardDefaults.colors(containerColor = PanelHigh),
        ) {
            Box(Modifier.fillMaxSize()) {
                item.wideImage?.let {
                    AsyncImage(
                        model = ImageRequest.Builder(LocalContext.current).data(it).size(480, 270).build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                Progress(item, Modifier.align(Alignment.BottomCenter))
            }
        }
        Text(
            title ?: wideTitle(item),
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp, start = 2.dp),
        )
        (subtitle ?: wideSubtitle(item))?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = Ink2, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 2.dp))
        }
    }
}

private fun wideTitle(item: MediaItem): String = if (item.kind == Kind.Episode) item.serialTitle ?: item.title else item.title

private fun wideSubtitle(item: MediaItem): String? = when (item.kind) {
    Kind.Episode -> "${formatEpisodeCode(item.season, item.episode)} · ${item.episodeTitle}"
    else -> remainingLabel(item) ?: item.year?.toString()
}

@Composable
private fun Progress(item: MediaItem, modifier: Modifier) {
    val p = item.watch.progress
    if (p <= 0f) return
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .height(4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0x55FFFFFF)),
    ) {
        Box(Modifier.fillMaxWidth(p).height(4.dp).background(Accent))
    }
}

/** Řada s nadpisem. */
@Composable
fun MediaRow(
    title: String,
    items: List<MediaItem>,
    wide: Boolean,
    onClick: (MediaItem) -> Unit,
    modifier: Modifier = Modifier,
    defaultFirst: Boolean = false,
    onFocusItem: ((MediaItem) -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(start = ContentStart, bottom = 4.dp))
        PivotScroll(ContentStart) {
            LazyRow(
                state = rememberLazyListState(),
                contentPadding = PaddingValues(start = ContentStart, end = ContentEnd, top = 12.dp, bottom = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(items, key = { _, it -> it.key }) { index, item ->
                    val isDefault = defaultFirst && index == 0
                    val focus = onFocusItem?.let { { it(item) } }
                    if (wide) {
                        WideCard(item, onClick = { onClick(item) }, isDefault = isDefault, onFocus = focus)
                    } else {
                        PosterCard(item, onClick = { onClick(item) }, isDefault = isDefault, onFocus = focus)
                    }
                }
            }
        }
    }
}

/**
 * Pozadí přes obrazovku s přechodem do černé zleva a zespodu. Přechody se
 * kreslí přímo na obrázek v jednom průchodu (slabé TV mají málo výkonu
 * na překreslování celé plochy).
 */
@Composable
fun Backdrop(url: String?, modifier: Modifier = Modifier, widthFraction: Float = 0.75f, heightFraction: Float = 0.8f) {
    Box(modifier.fillMaxSize()) {
        if (url != null) {
            AsyncImage(
                model = ImageRequest.Builder(LocalContext.current).data(url).size(960, 540).build(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth(widthFraction)
                    .fillMaxHeight(heightFraction)
                    .align(Alignment.TopEnd)
                    .drawWithCache {
                        val left = Brush.horizontalGradient(0f to Color(0xFF050505), 0.35f to Color(0xB3050505), 0.7f to Color.Transparent)
                        val bottom = Brush.verticalGradient(0.45f to Color.Transparent, 1f to Color(0xFF050505))
                        onDrawWithContent {
                            drawContent()
                            drawRect(left)
                            drawRect(bottom)
                        }
                    },
            )
        }
    }
}
