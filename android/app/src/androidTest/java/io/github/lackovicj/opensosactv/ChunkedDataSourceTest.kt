package io.github.lackovicj.opensosactv

import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.lackovicj.opensosactv.ui.screens.ChunkedDataSource
import io.github.lackovicj.opensosactv.ui.screens.StreamUrl
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Proti skutečnému serveru Streamuj (plný soubor, ne ukázka). Adresa se
 * předává argumentem: -Pandroid.testInstrumentationRunnerArguments.url=…
 */
@UnstableApi
@RunWith(AndroidJUnit4::class)
class ChunkedDataSourceTest {
    private val url: String? = InstrumentationRegistry.getArguments().getString("url")

    private fun read(source: DataSource, spec: DataSpec, count: Int): ByteArray {
        source.open(spec)
        val out = ByteArray(count)
        var done = 0
        while (done < count) {
            val n = source.read(out, done, count - done)
            if (n == C.RESULT_END_OF_INPUT) break
            done += n
        }
        source.close()
        return out.copyOf(done)
    }

    private fun http() = DefaultHttpDataSource.Factory().createDataSource()

    @Test
    fun serverIgnoresOpenRangeButChunkedReadsCorrectOffset() {
        assumeTrue("chybí argument url", url != null)
        val at5M = DataSpec.Builder().setUri(url!!).setPosition(5_000_000).build()

        // Obyčejný zdroj (otevřený rozsah): server vrátí začátek souboru → "ftyp".
        val plain = read(http(), at5M, 8)
        assertEquals("ftyp", String(plain, 4, 4))

        // Kouskový zdroj vrátí opravdu bajty od 5 000 000 (referenci dal curl).
        val chunked = read(ChunkedDataSource(http(), StreamUrl(), chunkSize = 1_000_000), at5M, 16)
        assertEquals("c113195c5059e54eb073cae2de62edd6", chunked.joinToString("") { "%02x".format(it) })
    }

    @Test
    fun readsAcrossChunkBoundaries() {
        assumeTrue("chybí argument url", url != null)
        val start = 5_000_000L
        val length = 2_500_000
        // Reference: jeden uzavřený rozsah (ty server obsluhuje správně).
        val reference = read(http(), DataSpec.Builder().setUri(url!!).setPosition(start).setLength(length.toLong()).build(), length)
        // Kouskový zdroj s malými kousky, takže čtení přejde přes tři hranice.
        val chunked = read(
            ChunkedDataSource(http(), StreamUrl(), chunkSize = 700_000),
            DataSpec.Builder().setUri(url).setPosition(start).build(),
            length,
        )
        assertEquals(length, chunked.size)
        assertArrayEquals(reference, chunked)
    }
}
