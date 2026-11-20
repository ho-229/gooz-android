package app.gooz.android.network

import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException

internal class HttpFailure(val status: Int, val errorCode: String = "", val detail: String = "", val retryAfterSeconds: Long? = null) : Exception("HTTP $status")

private val http = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
    .retryOnConnectionFailure(false).build()
private val jsonType = "application/json; charset=utf-8".toMediaType()

private fun jsonCall(url: String, body: JSONObject?, headers: Map<String, String>, timeout: Int): Call {
    val client = http.newBuilder().connectTimeout(minOf(timeout, 8000).toLong(), TimeUnit.MILLISECONDS)
        .readTimeout(timeout.toLong(), TimeUnit.MILLISECONDS).writeTimeout(timeout.toLong(), TimeUnit.MILLISECONDS).build()
    val request = Request.Builder().url(url).header("Accept", "application/json")
    headers.forEach { (key, value) -> request.header(key, value) }
    body?.let { request.post(it.toString().toRequestBody(jsonType)) }
    return client.newCall(request.build())
}

private fun Response.readJson(): JSONObject = use {
    if (!isSuccessful) {
        val error = runCatching { JSONObject(peekBody(8192).string()) }.getOrNull()
        val fields = error?.optJSONObject("error") ?: error
        val retry = header("Retry-After")?.let { value -> value.toLongOrNull() ?: runCatching {
            java.time.Duration.between(java.time.Instant.now(), java.time.ZonedDateTime.parse(value, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant()).seconds
        }.getOrNull() }?.coerceAtLeast(0)
        throw HttpFailure(code, fields?.optString("code").orEmpty().ifBlank { fields?.optString("type").orEmpty() },
            fields?.optString("message").orEmpty(), retry)
    }
    val source = requireNotNull(body).source()
    require(!source.request(1024L * 1024 + 1)) { "JSON response exceeds 1 MiB" }
    JSONObject(source.readUtf8())
}

internal fun jsonHttp(url: String, body: JSONObject? = null, headers: Map<String, String> = emptyMap(), timeout: Int = 45000) =
    jsonCall(url, body, headers, timeout).execute().readJson()

internal suspend fun postJson(url: String, body: JSONObject, headers: Map<String, String>, timeout: Int): JSONObject =
    suspendCancellableCoroutine { result ->
        val call = jsonCall(url, body, headers, timeout)
        result.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = result.resumeWithException(e)
            override fun onResponse(call: Call, response: Response) {
                result.resumeWith(runCatching { response.readJson() })
            }
        })
    }

internal fun privateIpv4(host: String): Boolean {
    val parts = host.split('.').map { it.toIntOrNull() ?: return false }
    if (parts.size != 4 || parts.any { it !in 0..255 } || parts.joinToString(".") != host) return false
    return parts[0] == 10 || parts[0] == 127 || (parts[0] == 172 && parts[1] in 16..31) || (parts[0] == 192 && parts[1] == 168)
}
