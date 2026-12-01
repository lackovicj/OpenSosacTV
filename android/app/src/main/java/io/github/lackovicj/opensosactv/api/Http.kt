package io.github.lackovicj.opensosactv.api

import io.github.lackovicj.opensosactv.BuildConfig
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONTokener
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class ApiException(val kind: Kind, message: String, val status: Int? = null) : Exception(message) {
    enum class Kind { Network, Unauthorized, Http, Parse }
}

/** Tenký wrapper nad OkHttp. Hesla a hashe nikdy nepadají do chybových hlášek. */
object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .build()

    private val userAgent = "OpenSosacTV/${BuildConfig.VERSION_NAME} (Android)"
    val JSON = "application/json".toMediaType()

    suspend fun bytes(url: HttpUrl, body: RequestBody? = null, headers: Map<String, String> = emptyMap()): ByteArray {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).apply {
            for ((k, v) in headers) header(k, v)
            if (body != null) post(body)
        }.build()
        val response = try {
            client.newCall(request).await()
        } catch (e: IOException) {
            throw ApiException(ApiException.Kind.Network, "Síťová chyba: ${e.message ?: e.javaClass.simpleName}")
        }
        response.use { r ->
            if (r.code == 401) throw ApiException(ApiException.Kind.Unauthorized, "Neplatné přihlašovací údaje", 401)
            if (!r.isSuccessful) throw ApiException(ApiException.Kind.Http, "HTTP ${r.code} (${redact(url)})", r.code)
            return try {
                r.body?.bytes() ?: ByteArray(0)
            } catch (e: IOException) {
                throw ApiException(ApiException.Kind.Network, "Síťová chyba: ${e.message}")
            }
        }
    }

    suspend fun text(url: HttpUrl, body: RequestBody? = null): String = bytes(url, body).toString(Charsets.UTF_8).trim()

    /** JSONObject, JSONArray, nebo primitivum. */
    suspend fun json(url: HttpUrl): Any? {
        val text = text(url)
        return try {
            JSONTokener(text).nextValue()
        } catch (e: Exception) {
            throw ApiException(ApiException.Kind.Parse, "Neplatná odpověď z ${redact(url)}: ${text.take(120)}")
        }
    }

    fun emptyBody(): RequestBody = ByteArray(0).toRequestBody(null)

    fun redact(url: HttpUrl): String =
        url.toString().replace(Regex("(password|pass|login|username)=[^&]*", RegexOption.IGNORE_CASE), "$1=***")
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response)
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
