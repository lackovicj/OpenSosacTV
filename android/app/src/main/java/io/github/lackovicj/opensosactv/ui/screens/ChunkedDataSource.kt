package io.github.lackovicj.opensosactv.ui.screens

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource

/**
 * Čte video po uzavřených rozsazích (`Range: bytes=a-b`).
 *
 * Servery Streamuj (lighttpd + mod_h264_streaming) otevřený rozsah
 * `bytes=a-` ignorují a vrátí data od začátku souboru (s hlavičkou
 * `Content-Range: bytes 0-…`), navíc nejvýš 25 MB na jeden požadavek.
 * ExoPlayer otevřený rozsah posílá při každém posunu a obnovení spojení,
 * dostane začátek souboru místo požadovaného místa a MP4 parser skončí
 * chybou ERROR_CODE_PARSING_CONTAINER_MALFORMED. Uzavřené rozsahy server
 * obslouží správně, proto se tady čte po kouscích a kousky se navazují.
 */
/**
 * Aktuální adresa videa a jak získat novou. Odkaz Streamuj má v cestě čas
 * vytvoření a po čase přestane platit, film ale může běžet hodiny.
 */
class StreamUrl {
    @Volatile var url: String? = null
    @Volatile var refresh: (() -> String)? = null
}

@UnstableApi
class ChunkedDataSource(
    private val upstream: HttpDataSource,
    private val stream: StreamUrl,
    private val chunkSize: Long = 8L * 1024 * 1024,
) : BaseDataSource(true) {

    private var started = false

    private var spec: DataSpec? = null
    private var position = 0L
    /** Kolik zbývá do konce požadovaného rozsahu, C.LENGTH_UNSET = do konce souboru. */
    private var remaining = C.LENGTH_UNSET.toLong()
    private var chunkLeft = 0L
    /** Celková velikost souboru z Content-Range, pokud ji server poslal. */
    private var total = C.LENGTH_UNSET.toLong()
    private var upstreamOpen = false

    override fun open(dataSpec: DataSpec): Long {
        spec = dataSpec
        position = dataSpec.position
        remaining = dataSpec.length
        transferInitializing(dataSpec)
        openChunk()
        transferStarted(dataSpec)
        started = true
        return when {
            dataSpec.length != C.LENGTH_UNSET.toLong() -> dataSpec.length
            total != C.LENGTH_UNSET.toLong() -> (total - dataSpec.position).coerceAtLeast(0)
            else -> C.LENGTH_UNSET.toLong()
        }
    }

    /** Otevře další kousek od aktuální pozice. Vrací false na konci dat. */
    private fun openChunk(): Boolean {
        closeUpstream()
        val base = spec ?: return false
        var length = chunkSize
        if (remaining != C.LENGTH_UNSET.toLong()) length = minOf(length, remaining)
        if (total != C.LENGTH_UNSET.toLong()) length = minOf(length, total - position)
        if (length <= 0) return false

        val opened = try {
            upstream.open(chunkSpec(base, length))
        } catch (e: HttpDataSource.InvalidResponseCodeException) {
            // Prošlý nebo neplatný odkaz: vyžádat nový a zkusit to jednou znovu.
            val refresh = stream.refresh
            if (e.responseCode !in setOf(403, 404, 410) || refresh == null) throw e
            stream.url = refresh()
            upstream.open(chunkSpec(base, length))
        }
        upstreamOpen = true
        if (total == C.LENGTH_UNSET.toLong()) total = parseTotal()
        chunkLeft = if (opened != C.LENGTH_UNSET.toLong()) minOf(opened, length) else length
        return chunkLeft > 0
    }

    private fun chunkSpec(base: DataSpec, length: Long): DataSpec {
        val uri = stream.url?.let(Uri::parse) ?: base.uri
        return base.buildUpon().setUri(uri).setPosition(position).setLength(length).build()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (remaining == 0L) return C.RESULT_END_OF_INPUT
        if (chunkLeft <= 0 && !openChunk()) return C.RESULT_END_OF_INPUT

        val n = upstream.read(buffer, offset, minOf(length.toLong(), chunkLeft).toInt())
        if (n == C.RESULT_END_OF_INPUT) {
            // Kousek skončil dřív: buď konec souboru, nebo server víc nedá
            // (bez účtu jen ukázka). Zkusit další kousek, jinak konec.
            chunkLeft = 0
            val more = total == C.LENGTH_UNSET.toLong() || position < total
            return if (more && openChunk()) read(buffer, offset, length) else C.RESULT_END_OF_INPUT
        }
        position += n
        chunkLeft -= n
        if (remaining != C.LENGTH_UNSET.toLong()) remaining -= n
        bytesTransferred(n)
        return n
    }

    /** `Content-Range: bytes 0-8388607/2403225565` → 2403225565. */
    private fun parseTotal(): Long {
        val header = upstream.responseHeaders.entries
            .firstOrNull { it.key.equals("Content-Range", ignoreCase = true) }
            ?.value?.firstOrNull() ?: return C.LENGTH_UNSET.toLong()
        return header.substringAfterLast('/').trim().toLongOrNull() ?: C.LENGTH_UNSET.toLong()
    }

    override fun getUri(): Uri? = upstream.uri ?: spec?.uri

    override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

    private fun closeUpstream() {
        if (upstreamOpen) {
            upstreamOpen = false
            upstream.close()
        }
    }

    override fun close() {
        spec = null
        closeUpstream()
        if (started) {
            started = false
            transferEnded()
        }
    }

    class Factory(private val upstream: HttpDataSource.Factory, private val stream: StreamUrl) : DataSource.Factory {
        override fun createDataSource(): DataSource = ChunkedDataSource(upstream.createDataSource(), stream)
    }
}
