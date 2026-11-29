package io.github.lackovicj.opensosactv

import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lackovicj.opensosactv.ui.screens.ChunkedDataSource
import io.github.lackovicj.opensosactv.ui.screens.StreamUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Přehrání plného souboru Streamuj s posunem mimo načtený úsek. */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class SeekPlaybackTest {
    private val url: String? = InstrumentationRegistry.getArguments().getString("url")

    /**
     * Přehraje soubor, postupně ho posune na zadané pozice a počká, až se na
     * každé rozběhne. Vrací chybu přehrávače, nebo null.
     */
    private fun seekResult(factory: DataSource.Factory, vararg seeksMs: Long): PlaybackException? {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val done = CountDownLatch(1)
        var error: PlaybackException? = null
        var player: ExoPlayer? = null
        var step = -1
        instrumentation.runOnMainSync {
            val p = ExoPlayer.Builder(instrumentation.targetContext)
                .setMediaSourceFactory(DefaultMediaSourceFactory(factory))
                .build()
            player = p
            p.volume = 0f
            p.addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state != Player.STATE_READY) return
                    if (step >= 0 && kotlin.math.abs(p.currentPosition - seeksMs[step]) > 2000) return
                    step++
                    if (step < seeksMs.size) p.seekTo(seeksMs[step]) else done.countDown()
                }

                override fun onPlayerError(e: PlaybackException) {
                    error = e
                    done.countDown()
                }
            })
            p.setMediaItem(MediaItem.fromUri(url!!))
            p.prepare()
            p.playWhenReady = true
        }
        val finished = done.await(90, TimeUnit.SECONDS)
        instrumentation.runOnMainSync { player?.release() }
        assertTrue("přehrávač se nerozběhl ani neskončil chybou (krok $step)", finished)
        return error
    }

    /** Dopředu mimo načtený úsek a pak zpátky: oba posuny potřebují nový požadavek. */
    @Test
    fun chunkedSourcePlaysAfterSeeks() {
        assumeTrue(url != null)
        val e = seekResult(ChunkedDataSource.Factory(DefaultHttpDataSource.Factory(), StreamUrl()), 85_000, 5_000, 60_000)
        assertEquals(null, e?.errorCodeName)
    }
}
