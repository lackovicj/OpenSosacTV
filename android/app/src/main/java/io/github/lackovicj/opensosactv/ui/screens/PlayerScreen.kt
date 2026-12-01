package io.github.lackovicj.opensosactv.ui.screens

import android.text.Html
import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.text.Cue
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import io.github.lackovicj.opensosactv.BuildConfig
import kotlinx.coroutines.runBlocking
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView
import androidx.tv.material3.Button
import androidx.tv.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.lackovicj.opensosactv.api.Kind
import io.github.lackovicj.opensosactv.api.MediaItem
import io.github.lackovicj.opensosactv.api.StreamOptions
import io.github.lackovicj.opensosactv.api.StreamVariant
import io.github.lackovicj.opensosactv.api.OpenSubtitles
import io.github.lackovicj.opensosactv.api.STREAM_QUALITIES
import io.github.lackovicj.opensosactv.api.SUBTITLE_LANGUAGES
import io.github.lackovicj.opensosactv.api.SubtitleSource
import io.github.lackovicj.opensosactv.api.qualityName
import io.github.lackovicj.opensosactv.api.SubCue
import io.github.lackovicj.opensosactv.api.SubtitleTrack
import io.github.lackovicj.opensosactv.api.activeCues
import io.github.lackovicj.opensosactv.api.parseSubtitles
import io.github.lackovicj.opensosactv.api.subtitleLanguageName
import io.github.lackovicj.opensosactv.api.findNextEpisode
import io.github.lackovicj.opensosactv.api.formatEpisodeCode
import io.github.lackovicj.opensosactv.api.normalizePosition
import io.github.lackovicj.opensosactv.api.pickSubtitle
import io.github.lackovicj.opensosactv.api.pickVariant
import io.github.lackovicj.opensosactv.api.resumePosition
import io.github.lackovicj.opensosactv.data.AppModel
import io.github.lackovicj.opensosactv.ui.Accent
import io.github.lackovicj.opensosactv.ui.Ink2
import io.github.lackovicj.opensosactv.ui.LocalApp
import io.github.lackovicj.opensosactv.ui.LocalNav
import io.github.lackovicj.opensosactv.ui.Route
import io.github.lackovicj.opensosactv.ui.components.Chip
import io.github.lackovicj.opensosactv.ui.components.Spinner
import io.github.lackovicj.opensosactv.ui.components.formatClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.media3.common.MediaItem as ExoItem

private sealed interface Phase {
    data object Preparing : Phase
    data object Ready : Phase
    data class Failed(val message: String) : Phase
}

/** Vše, co je potřeba k přehrávání jednoho titulu. */
private class Session(
    val item: MediaItem,
    val options: StreamOptions,
    var variant: StreamVariant,
    var url: String,
    val subtitle: SubtitleTrack?,
    val cues: List<SubCue>,
    val next: MediaItem?,
    /** Co hledat na OpenSubtitles (původní název, rok, díl). */
    val subtitleQueries: List<OpenSubtitles.Query>,
    /** Titulky se mají zapnout samy (cizí zvuk a automatické titulky). */
    val wantsSubtitles: Boolean,
)

@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(route: Route.Play) {
    val app = LocalApp.current
    val nav = LocalNav.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val stream = remember { StreamUrl() }
    val player = remember {
        // Video jde přes ChunkedDataSource (Streamuj neumí otevřené rozsahy),
        // titulky ze souboru přes DefaultDataSource.
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("OpenSosacTV/${BuildConfig.VERSION_NAME} (Android)")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)
        val data = DefaultDataSource.Factory(context, ChunkedDataSource.Factory(http, stream))
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(DefaultMediaSourceFactory(data))
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
            .apply {
                // Titulky kreslí obrazovka sama (kvůli posunu), vložené stopy z videa ne.
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
                    .build()
            }
    }
    /** Kde přehrávání skončilo, pro „Zkusit znovu“ po chybě. */
    var resumeAfterErrorMs by remember(route) { mutableLongStateOf(-1L) }
    var phase by remember(route) { mutableStateOf<Phase>(Phase.Preparing) }
    var session by remember(route) { mutableStateOf<Session?>(null) }
    var attempt by remember { mutableIntStateOf(0) }

    var isPlaying by remember { mutableStateOf(false) }
    /** Uživatel chce přehrávat (false = sám pozastavil). */
    var wantsPlay by remember { mutableStateOf(true) }
    var buffering by remember { mutableStateOf(true) }
    var positionMs by remember { mutableLongStateOf(0L) }
    var durationMs by remember { mutableLongStateOf(0L) }
    var overlay by remember { mutableStateOf(true) }
    var overlayToken by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf(false) }
    var seekTarget by remember { mutableStateOf<Long?>(null) }
    var warning by remember(route) { mutableStateOf<String?>(null) }
    val reporter = remember(route) { ProgressReporter(app, route.item) }
    val rootFocus = remember { FocusRequester() }

    var subtitle by remember(route) { mutableStateOf<SubtitleTrack?>(null) }
    var cues by remember(route) { mutableStateOf<List<SubCue>>(emptyList()) }
    /** Posun titulků: kladný = titulky později. */
    var subOffsetMs by remember(route) { mutableLongStateOf(app.subtitleOffset(route.item.key)) }
    var subtitleView by remember { mutableStateOf<SubtitleView?>(null) }
    /** Titulky z OpenSubtitles: null = ještě se hledají. */
    var onlineTracks by remember(route) { mutableStateOf<List<SubtitleTrack>?>(null) }
    var variant by remember(route) { mutableStateOf<StreamVariant?>(null) }

    fun showOverlay() {
        overlay = true
        overlayToken++
    }

    fun currentDurationSec(): Int {
        val d = player.duration
        return if (d != C.TIME_UNSET && d > 0) (d / 1000).toInt() else (session?.item?.duration ?: 0)
    }

    // ------------------------------------------------------------ příprava
    LaunchedEffect(route, attempt) {
        phase = Phase.Preparing
        try {
            val s = prepare(app, route)
            session = s
            subtitle = s.subtitle
            cues = s.cues
            variant = s.variant
            warning = s.options.warning
            stream.url = s.url
            stream.refresh = { runBlocking { app.streamuj.resolve(s.variant) } }
            val startMs = when {
                resumeAfterErrorMs >= 0 -> resumeAfterErrorMs
                route.fromStart -> 0L
                else -> resumePosition(s.item) * 1000L
            }
            player.setMediaItem(buildItem(s), startMs)
            player.prepare()
            player.playWhenReady = true
            phase = Phase.Ready
            showOverlay()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            phase = Phase.Failed(e.message ?: "Přehrávání se nepodařilo připravit")
        }
    }

    // ------------------------------------------------- stav přehrávače
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (!playing) {
                    reporter.flush(player.currentPosition, currentDurationSec())
                    showOverlay()
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                wantsPlay = playWhenReady
            }

            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_ENDED) {
                    reporter.flush(Long.MAX_VALUE, currentDurationSec())
                    val next = session?.next
                    if (next != null) nav.replace(Route.Play(next, fromStart = true)) else nav.pop()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                if (player.currentPosition > 0) resumeAfterErrorMs = player.currentPosition
                reporter.flush(player.currentPosition, currentDurationSec())
                phase = Phase.Failed(playbackErrorMessage(error, app.streamuj.hasAccount))
            }
        }
        player.addListener(listener)
        onDispose {
            reporter.flush(player.currentPosition, currentDurationSec(), force = true)
            player.removeListener(listener)
            player.release()
            app.invalidate("rows-")
        }
    }

    // Pozice pro UI a průběžné ukládání (max jednou za 30 s).
    LaunchedEffect(player) {
        while (isActive) {
            positionMs = player.currentPosition
            durationMs = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: ((session?.item?.duration ?: 0) * 1000L)
            if (player.isPlaying) reporter.tick(player.currentPosition, currentDurationSec())
            delay(if (overlay) 500 else 2000)
        }
    }

    // Další titulky z OpenSubtitles na pozadí, přehrávání na ně nečeká.
    LaunchedEffect(session) {
        val s = session ?: return@LaunchedEffect
        val found = try {
            var result = emptyList<SubtitleTrack>()
            for (q in s.subtitleQueries) {
                result = OpenSubtitles.search(q)
                if (result.isNotEmpty()) break
            }
            result
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
        onlineTracks = found
        // Streamuj titulky v požadovaném jazyce neměl: vzít nejlepší online.
        if (subtitle == null && s.wantsSubtitles) {
            pickSubtitle(found, s.variant, app.preferences.subtitleLanguage)?.let { t ->
                runCatching { loadCues(app, t) }.onSuccess {
                    cues = it
                    subtitle = t
                }
            }
        }
    }

    // Titulky podle pozice videa a posunu.
    LaunchedEffect(cues, subOffsetMs, subtitleView) {
        val view = subtitleView ?: return@LaunchedEffect
        view.setCues(emptyList())
        if (cues.isEmpty()) return@LaunchedEffect
        var shown: List<SubCue> = emptyList()
        while (isActive) {
            val now = activeCues(cues, player.currentPosition - subOffsetMs)
            if (now != shown) {
                shown = now
                view.setCues(if (now.isEmpty()) emptyList() else listOf(toCue(now)))
            }
            delay(100)
        }
    }

    // S otevřeným panelem titulky nad ním, ať jde vidět, jak sedí posun.
    // S ovládáním nad časovou osou, ať se nepřekrývají.
    val controlsShown = phase == Phase.Ready && overlay
    LaunchedEffect(panel, controlsShown, subtitleView) {
        subtitleView?.setBottomPaddingFraction(
            when {
                panel -> 0.62f
                controlsShown -> 0.2f
                else -> 0.06f
            },
        )
    }

    // Ovládání se samo schová, když video hraje.
    LaunchedEffect(overlayToken, isPlaying, panel) {
        if (panel) return@LaunchedEffect
        delay(4000)
        if (isPlaying && seekTarget == null) overlay = false
    }

    LaunchedEffect(warning) {
        if (warning != null) {
            delay(10_000)
            warning = null
        }
    }

    LaunchedEffect(phase) {
        if (phase == Phase.Ready || phase == Phase.Preparing) runCatching { rootFocus.requestFocus() }
    }

    BackHandler {
        when {
            panel -> {
                panel = false
                runCatching { rootFocus.requestFocus() }
            }
            else -> nav.pop()
        }
    }

    // --------------------------------------------------------------- akce
    fun seekBy(deltaMs: Long) {
        val base = seekTarget ?: player.currentPosition
        val max = (durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE) - 1000
        seekTarget = (base + deltaMs).coerceIn(0, max)
        showOverlay()
    }

    fun commitSeek() {
        seekTarget?.let {
            player.seekTo(it)
            positionMs = it
        }
        seekTarget = null
        showOverlay()
    }

    fun togglePlay() {
        if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
        player.playWhenReady = !player.playWhenReady
        showOverlay()
    }

    fun reload(change: suspend (Session) -> Unit) {
        val s = session ?: return
        scope.launch {
            val pos = player.currentPosition
            try {
                change(s)
                stream.url = s.url
                stream.refresh = { runBlocking { app.streamuj.resolve(s.variant) } }
                player.setMediaItem(buildItem(s), pos)
                player.prepare()
                player.playWhenReady = true
                variant = s.variant
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warning = e.message
            }
        }
    }

    fun selectSubtitle(t: SubtitleTrack?) {
        scope.launch {
            try {
                cues = if (t == null) emptyList() else loadCues(app, t)
                subtitle = t
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                warning = "Titulky se nepodařilo načíst: ${e.message}"
            }
        }
    }

    /** Titulky v jazyce: Streamuj k danému zvuku, jinak nejstahovanější. */
    fun selectSubtitleLanguage(code: String?) {
        val s = session ?: return
        if (code == null) return selectSubtitle(null)
        val all = s.options.subtitles + onlineTracks.orEmpty()
        val v = variant ?: s.variant
        val candidates = all.filter { it.code == code }
        val best = candidates.firstOrNull { it.source == SubtitleSource.Streamuj && it.language == v.language }
            ?: candidates.firstOrNull { it.source == SubtitleSource.Streamuj }
            ?: candidates.maxByOrNull { it.downloads }
        if (best == null) {
            warning = if (onlineTracks == null) "Titulky ${subtitleLanguageName(code)} se ještě hledají…" else "Titulky ${subtitleLanguageName(code)} se nenašly."
            return
        }
        selectSubtitle(best)
    }

    fun changeOffset(deltaMs: Long?) {
        subOffsetMs = if (deltaMs == null) 0 else (subOffsetMs + deltaMs).coerceIn(-600_000, 600_000)
        app.setSubtitleOffset(route.item.key, subOffsetMs)
    }

    fun onKey(event: androidx.compose.ui.input.key.KeyEvent): Boolean {
        if (phase != Phase.Ready || panel) return false
        val native = event.nativeKeyEvent
        val down = event.type == KeyEventType.KeyDown
        val repeat = native.repeatCount
        // Držení šipky zrychluje: 10 s, po chvíli 30 s, pak 60 s.
        val step = when {
            repeat < 6 -> 10_000L
            repeat < 20 -> 30_000L
            else -> 60_000L
        }
        return when (native.keyCode) {
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_SPACE -> {
                if (down && repeat == 0) togglePlay()
                true
            }
            KeyEvent.KEYCODE_MEDIA_PLAY -> {
                if (down) { player.play(); showOverlay() }
                true
            }
            KeyEvent.KEYCODE_MEDIA_PAUSE, KeyEvent.KEYCODE_MEDIA_STOP -> {
                if (down) { player.pause(); showOverlay() }
                true
            }
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (down) seekBy(-step) else commitSeek()
                true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (down) seekBy(step) else commitSeek()
                true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (down) showOverlay()
                true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                if (down && repeat == 0) {
                    panel = true
                    showOverlay()
                }
                true
            }
            KeyEvent.KEYCODE_MEDIA_NEXT -> {
                if (down) session?.next?.let { nav.replace(Route.Play(it, fromStart = true)) }
                true
            }
            else -> false
        }
    }

    // ----------------------------------------------------------------- UI
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .onPreviewKeyEvent(::onKey)
            .focusable(),
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    this.player = player
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    keepScreenOn = true
                    isFocusable = false
                    isFocusableInTouchMode = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        AndroidView(
            factory = { ctx ->
                SubtitleView(ctx).apply {
                    setStyle(
                        CaptionStyleCompat(
                            android.graphics.Color.WHITE,
                            android.graphics.Color.TRANSPARENT,
                            android.graphics.Color.TRANSPARENT,
                            CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                            android.graphics.Color.BLACK,
                            null,
                        ),
                    )
                    setFractionalTextSize(0.058f)
                    setBottomPaddingFraction(0.06f)
                    subtitleView = this
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        val item = session?.item ?: route.item
        when (val p = phase) {
            is Phase.Preparing -> Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                Spinner(size = 48.dp)
                Text(titleOf(item), style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 18.dp))
                Text("Připravuji přehrávání…", color = Ink2, style = MaterialTheme.typography.bodyMedium)
            }
            is Phase.Failed -> FailedBox(p.message, onRetry = { attempt++ }, onBack = { nav.pop() })
            is Phase.Ready -> {
                if (buffering && wantsPlay) Spinner(Modifier.align(Alignment.Center), size = 48.dp)
                AnimatedVisibility(overlay || panel, enter = fadeIn(), exit = fadeOut()) {
                    Controls(
                        item = item,
                        paused = !wantsPlay,
                        positionMs = seekTarget ?: positionMs,
                        durationMs = durationMs,
                        seeking = seekTarget != null,
                    )
                }
                if (panel) {
                    session?.let { s ->
                        OptionsPanel(
                            session = s,
                            variant = variant ?: s.variant,
                            modifier = Modifier.align(Alignment.BottomCenter),
                            onVariant = { v ->
                                if (v != (variant ?: s.variant)) {
                                    panel = false
                                    runCatching { rootFocus.requestFocus() }
                                    reload { it.variant = v; it.url = app.streamuj.resolve(v) }
                                }
                            },
                            subtitles = s.options.subtitles + onlineTracks.orEmpty(),
                            searching = onlineTracks == null,
                            subtitle = subtitle,
                            offsetMs = subOffsetMs,
                            onSubtitleLanguage = ::selectSubtitleLanguage,
                            onSubtitle = ::selectSubtitle,
                            onOffset = ::changeOffset,
                            onNext = { s.next?.let { nav.replace(Route.Play(it, fromStart = true)) } },
                        )
                    }
                }
            }
        }

        warning?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 24.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(10.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

private fun playbackErrorMessage(error: PlaybackException, hasAccount: Boolean): String = when {
    !hasAccount -> "Ukázka skončila. Celé filmy se přehrají s účtem Streamuj.tv s VIP (Profil → Změnit účty)."
    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
        error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
        "Spojení se serverem Streamuj se přerušilo. Zkus to znovu, přehrávání naváže na stejném místě."
    error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
        "Server Streamuj video odmítl. Zkus to znovu, případně zkontroluj VIP v Profilu."
    error.errorCode == PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE ->
        "Server Streamuj dál video nepustil (bez VIP jen ukázka). Zkontroluj účet v Profilu."
    else -> "Video se nepodařilo přehrát (${error.errorCodeName}). Zkus to znovu."
}

private fun titleOf(item: MediaItem) = if (item.kind == Kind.Episode) item.serialTitle ?: item.title else item.title

@Composable
private fun Controls(item: MediaItem, paused: Boolean, positionMs: Long, durationMs: Long, seeking: Boolean) {
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxWidth().height(140.dp).background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent))))
        Column(Modifier.padding(start = 48.dp, top = 32.dp)) {
            Text(titleOf(item), style = MaterialTheme.typography.headlineSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (item.kind == Kind.Episode) {
                Text("${formatEpisodeCode(item.season, item.episode)} · ${item.episodeTitle}", style = MaterialTheme.typography.bodyMedium, color = Ink2)
            }
        }
        if (paused && !seeking) {
            PlayBadge(Modifier.align(Alignment.Center))
        }
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(170.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))),
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 48.dp, vertical = 30.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val fraction = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
            Box(Modifier.fillMaxWidth().height(if (seeking) 8.dp else 5.dp).clip(RoundedCornerShape(4.dp)).background(Color(0x40FFFFFF))) {
                Box(Modifier.fillMaxWidth(fraction).height(8.dp).background(Accent))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(formatClock(positionMs / 1000), style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.weight(1f))
                Text(
                    "OK pauza   ◀ ▶ posun   ▼ zvuk, titulky, další díl",
                    style = MaterialTheme.typography.bodySmall,
                    color = Ink2,
                )
                Spacer(Modifier.weight(1f))
                Text(if (durationMs > 0) "-" + formatClock((durationMs - positionMs) / 1000) else "", style = MaterialTheme.typography.titleSmall)
            }
        }
    }
}

/** Pozastaveno: velká ikona Přehrát uprostřed. */
@Composable
private fun PlayBadge(modifier: Modifier) {
    Box(modifier.size(84.dp).background(Color(0x99000000), RoundedCornerShape(42.dp)), contentAlignment = Alignment.Center) {
        Icon(Icons.Filled.PlayArrow, contentDescription = "Pozastaveno", tint = Color.White, modifier = Modifier.size(48.dp))
    }
}

@Composable
private fun OptionsPanel(
    session: Session,
    variant: StreamVariant,
    modifier: Modifier,
    onVariant: (StreamVariant) -> Unit,
    subtitles: List<SubtitleTrack>,
    searching: Boolean,
    subtitle: SubtitleTrack?,
    offsetMs: Long,
    onSubtitleLanguage: (String?) -> Unit,
    onSubtitle: (SubtitleTrack) -> Unit,
    onOffset: (Long?) -> Unit,
    onNext: () -> Unit,
) {
    val first = remember { FocusRequester() }
    val variants = session.options.variants
    Column(
        modifier
            .fillMaxWidth()
            .background(Color(0xF0101014))
            .padding(horizontal = 48.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Zvuk: jazyky, které stream má. Kvalita: varianty zvoleného jazyka.
        val languages = variants.map { it.language }.distinct()
        OptionRow("Zvuk") {
            items(languages) { lang ->
                val selected = lang == variant.language
                Chip(lang, selected = selected, modifier = if (selected) Modifier.focusRequester(first) else Modifier, onClick = {
                    pickVariant(variants.filter { it.language == lang }, listOf(lang), variant.quality)?.let(onVariant)
                })
            }
        }
        val qualities = variants.filter { it.language == variant.language }
            .sortedBy { STREAM_QUALITIES.indexOf(it.quality).let { i -> if (i < 0) 99 else i } }
        OptionRow("Kvalita") {
            items(qualities, key = { it.resolveUrl }) { v ->
                Chip(qualityName(v.quality), selected = v == variant, onClick = { onVariant(v) })
            }
        }

        // Titulky: jazyk, pak konkrétní zdroj (když jedny nesedí, zkusit jiné).
        val codes = (SUBTITLE_LANGUAGES + subtitles.map { it.code }).distinct()
        OptionRow("Titulky") {
            item { Chip("Vypnuté", selected = subtitle == null, onClick = { onSubtitleLanguage(null) }) }
            items(codes) { code ->
                val count = subtitles.count { it.code == code }
                val name = subtitleLanguageName(code)
                Chip(if (count > 1) "$name · $count" else name, selected = subtitle?.code == code, onClick = { onSubtitleLanguage(code) })
            }
            if (searching) item { Text("hledám další…", color = Ink2, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 10.dp)) }
        }
        if (subtitle != null) {
            val sources = subtitles.filter { it.code == subtitle.code }
            if (sources.size > 1) {
                OptionRow("Zdroj") {
                    itemsIndexed(sources, key = { _, t -> t.url }) { i, t ->
                        Chip(sourceLabel(t, i), selected = t == subtitle, onClick = { onSubtitle(t) })
                    }
                }
            }
            OptionRow("Posun ${formatOffset(offsetMs)}") {
                item { Chip("−5 s", selected = false, onClick = { onOffset(-5_000) }) }
                item { Chip("−0,5 s", selected = false, onClick = { onOffset(-500) }) }
                item { Chip("−0,1 s", selected = false, onClick = { onOffset(-100) }) }
                item { Chip("+0,1 s", selected = false, onClick = { onOffset(100) }) }
                item { Chip("+0,5 s", selected = false, onClick = { onOffset(500) }) }
                item { Chip("+5 s", selected = false, onClick = { onOffset(5_000) }) }
                item { Chip("Vynulovat", selected = offsetMs == 0L, onClick = { onOffset(null) }) }
            }
        }
        session.next?.let { next ->
            Button(onClick = onNext) { Text("Další díl: ${formatEpisodeCode(next.season, next.episode)} ${next.episodeTitle.orEmpty()}") }
        }
    }
    LaunchedEffect(Unit) { withFrameNanos { }; runCatching { first.requestFocus() } }
}

/** Řádek panelu: popisek vlevo, volby vedle. */
@Composable
private fun OptionRow(label: String, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.titleSmall, color = Ink2, maxLines = 1, modifier = Modifier.width(128.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 3.dp), content = content)
    }
}

/** „Streamuj“, nebo „OpenSubtitles 2 · 40k · Avatar.2009.BluRay…“. */
private fun sourceLabel(t: SubtitleTrack, index: Int): String {
    if (t.source == SubtitleSource.Streamuj) return "Streamuj"
    val downloads = when {
        t.downloads >= 1000 -> "${t.downloads / 1000}k"
        else -> t.downloads.toString()
    }
    val detail = t.detail?.let { " · " + it.take(26) }.orEmpty()
    return "OS ${index + 1} · $downloads↓$detail"
}

@Composable
private fun FailedBox(message: String, onRetry: () -> Unit, onBack: () -> Unit) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(message, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 520.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Button(onClick = onRetry, modifier = Modifier.focusRequester(focus)) { Text("Zkusit znovu") }
                Button(onClick = onBack) { Text("Zpět") }
            }
        }
    }
    LaunchedEffect(message) { withFrameNanos { }; runCatching { focus.requestFocus() } }
}

// ------------------------------------------------------------- logika

private suspend fun prepare(app: AppModel, route: Route.Play): Session {
    val item = route.item
    // Čerstvá data kvůli aktuální pozici (mohla se změnit na jiném zařízení).
    val fresh = if (app.isLoggedIn) {
        runCatching { if (item.kind == Kind.Movie) app.sosac.movie(item.id) else app.sosac.episode(item.id) }.getOrNull()
            ?.let { it.copy(serialTitle = it.serialTitle ?: item.serialTitle, serialId = it.serialId ?: item.serialId) }
            ?: item
    } else {
        item
    }
    val streamId = fresh.streamId ?: item.streamId ?: throw IllegalStateException("Titul nemá přiřazený stream.")
    // Bez účtu Streamuj pustí jen ukázku, upozornění přijde ve StreamOptions.warning.

    val prefs = app.preferences
    val options = app.streamuj.streamOptions(streamId)
    val variant = pickVariant(options.variants, prefs.languages, prefs.quality)
        ?: throw IllegalStateException(options.warning ?: "Žádný dostupný stream.")
    val url = app.streamuj.resolve(variant)
    val wantsSubtitles = prefs.autoSubtitles
    val subtitle = if (wantsSubtitles) pickSubtitle(options.subtitles, variant, prefs.subtitleLanguage) else null
    val cues = subtitle?.let { runCatching { loadCues(app, it) }.getOrNull() }

    val detail = if (fresh.kind == Kind.Episode) {
        fresh.serialId?.let { sid -> runCatching { app.sosac.serialEpisodes(sid, fresh.serialTitle) }.getOrNull() }
    } else {
        null
    }
    val next = detail?.let { findNextEpisode(it, fresh) }
    // OpenSubtitles zná hlavně původní (anglické) názvy, český je záloha.
    val queries = if (fresh.kind == Kind.Episode) {
        val info = detail?.info
        listOfNotNull(info?.originalTitle, info?.title, fresh.serialTitle).distinct()
            .map { OpenSubtitles.Query(it, info?.year, fresh.season, fresh.episode) }
    } else {
        listOfNotNull(fresh.originalTitle, fresh.title).distinct().map { OpenSubtitles.Query(it, fresh.year) }
    }
    return Session(fresh, options, variant, url, subtitle.takeIf { cues != null }, cues.orEmpty(), next, queries, wantsSubtitles && variant.language != prefs.subtitleLanguage)
}

private suspend fun loadCues(app: AppModel, track: SubtitleTrack): List<SubCue> {
    val text = app.streamuj.subtitleText(track)
    return withContext(Dispatchers.Default) { parseSubtitles(text) }
}

/** Současně viditelné titulky jako jeden blok (kurzíva a tučné z HTML značek). */
@OptIn(UnstableApi::class)
private fun toCue(cues: List<SubCue>): Cue {
    val html = cues.joinToString("<br>") { it.text.replace("\n", "<br>") }
    return Cue.Builder().setText(Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY)).build()
}

private fun formatOffset(ms: Long): String {
    if (ms == 0L) return "0 s"
    val sign = if (ms > 0) "+" else "−"
    val abs = kotlin.math.abs(ms)
    return sign + "%d,%d s".format(abs / 1000, (abs % 1000) / 100)
}

private fun buildItem(s: Session): ExoItem = ExoItem.Builder().setUri(s.url).build()

/**
 * Ukládá pozici na Sosáč jako Kodi plugin: během přehrávání max jednou za
 * 30 s, hned při pauze a odchodu. Zápis běží v rozsahu aplikace, takže
 * doběhne i po zavření přehrávače.
 */
private class ProgressReporter(private val app: AppModel, private val item: MediaItem) {
    private var lastSentAt = 0L
    private var lastSent = -1

    fun tick(positionMs: Long, durationSec: Int) {
        if (System.currentTimeMillis() - lastSentAt < 30_000) return
        flush(positionMs, durationSec)
    }

    fun flush(positionMs: Long, durationSec: Int, force: Boolean = false) {
        if (!app.isLoggedIn || positionMs < 0) return
        val sec = if (positionMs == Long.MAX_VALUE) durationSec else (positionMs / 1000).toInt()
        if (sec < 5 && !force) return
        val value = normalizePosition(sec, durationSec)
        if (kotlin.math.abs(value - lastSent) < 5) return
        lastSentAt = System.currentTimeMillis()
        lastSent = value
        val api = app.sosac
        val kind = if (item.kind == Kind.Movie) Kind.Movie else Kind.Episode
        app.scope.launch {
            runCatching { api.saveWatchingTime(kind, item.id, value) }.onFailure {
                lastSent = -1
                lastSentAt = 0
            }
        }
    }
}
