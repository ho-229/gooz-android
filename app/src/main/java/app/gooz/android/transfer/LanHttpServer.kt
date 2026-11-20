package app.gooz.android.transfer

import androidx.annotation.StringRes
import app.gooz.android.R
import app.gooz.android.i18n.UiText
import org.apache.hc.core5.http.ClassicHttpRequest
import org.apache.hc.core5.http.ContentType
import org.apache.hc.core5.http.HttpVersion
import org.apache.hc.core5.http.config.Http1Config
import org.apache.hc.core5.http.impl.io.DefaultBHttpServerConnection
import org.apache.hc.core5.http.io.entity.ByteArrayEntity
import org.apache.hc.core5.http.message.BasicClassicHttpResponse
import org.json.JSONObject
import java.io.Closeable
import java.io.DataInputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.Locale
import java.util.Timer
import kotlin.concurrent.schedule
import kotlin.concurrent.thread

class LanHttpError(val status: Int, val text: UiText) : Exception("HTTP $status") {
    constructor(status: Int, @StringRes resource: Int) : this(status, UiText(resource))
}

data class LanRequest(val method: String, val path: String, val headers: Map<String, String>, val body: ByteArray)

/** One active upload at a time. Closing the receiver also interrupts an unfinished read. */
class LanHttpServer(bindAddress: InetAddress, requestedPort: Int, private val resolve: (UiText) -> String,
    private val handler: (LanRequest) -> JSONObject) : Closeable {
    private val listener = ServerSocket().apply {
        try { reuseAddress = true; bind(InetSocketAddress(bindAddress, requestedPort), 4) }
        catch (error: Exception) { close(); throw error }
    }
    val port = listener.localPort
    val address = "${listener.inetAddress.hostAddress}:$port"
    private val deadlines = Timer("gooz-lan-deadline", true)
    @Volatile private var active: Socket? = null

    init {
        thread(name = "gooz-lan", isDaemon = true) {
            while (!listener.isClosed) {
                val socket = try { listener.accept() } catch (_: SocketException) { break }
                socket.use {
                    active = socket
                    try { if (!listener.isClosed) serve(socket) }
                    catch (_: Exception) { /* Peer disconnected or receiver closed. */ }
                    finally { active = null }
                }
            }
        }
    }

    private fun serve(socket: Socket) {
        socket.soTimeout = 8_000
        val http = DefaultBHttpServerConnection("http", httpConfig)
        http.bind(socket)
        val deadline = deadlines.schedule(30_000) { socket.close() }
        var origin: String? = null
        var status = 200
        val result = try {
            val head = http.receiveRequestHeader()
            val headers = head.headers.associate { it.name.lowercase(Locale.ROOT) to it.value }
            val size = head.method.length + head.requestUri.length + 13 + head.headers.sumOf { it.name.length + it.value.length + 4 }
            if (head.version != HttpVersion.HTTP_1_1 || size > 8192 || headers.size != head.headers.size || "transfer-encoding" in headers)
                throw LanHttpError(400, R.string.lan_error_bad_request)
            origin = headers["origin"]?.also {
                if (!extensionOrigin.matches(it)) throw LanHttpError(403, R.string.lan_error_forbidden_origin)
            }
            if (headers["host"] != address) throw LanHttpError(403, R.string.lan_error_wrong_host)
            if (head.method == "OPTIONS") JSONObject() else {
                val request = readRequest(http, head, headers)
                deadline.cancel()
                handler(request)
            }
        } catch (error: Exception) {
            val failure = when (error) {
                is LanHttpError -> error
                is SocketTimeoutException -> LanHttpError(408, R.string.lan_error_timeout)
                else -> LanHttpError(400, R.string.lan_error_bad_request)
            }
            status = failure.status
            JSONObject().put("error", resolve(failure.text))
        } finally { deadline.cancel(); deadlines.purge() }

        writeResponse(http, status, result, origin)
    }

    private fun readRequest(http: DefaultBHttpServerConnection, head: ClassicHttpRequest, headers: Map<String, String>): LanRequest {
        val length = headers["content-length"]?.let { it.toLongOrNull() ?: -1 } ?: if (head.method == "GET") 0 else -1
        if (length < 0) throw LanHttpError(411, R.string.lan_error_length_required)
        val limit = if (head.requestUri == "/v1/import") 45L * 1024 * 1024 else 8192L
        if (length > limit) throw LanHttpError(413, R.string.lan_error_too_large)
        if (head.method == "POST" && headers["content-type"]?.substringBefore(';')?.trim() != "application/json")
            throw LanHttpError(415, R.string.lan_error_content_type)
        val body = ByteArray(length.toInt())
        if (body.isNotEmpty()) {
            http.receiveRequestEntity(head)
            DataInputStream(head.entity.content).readFully(body)
        }
        return LanRequest(head.method, head.requestUri, headers, body)
    }

    private fun writeResponse(http: DefaultBHttpServerConnection, status: Int, result: JSONObject, origin: String?) {
        BasicClassicHttpResponse(status).use { response ->
            val entity = ByteArrayEntity(result.toString().toByteArray(), ContentType.APPLICATION_JSON)
            response.version = HttpVersion.HTTP_1_1
            response.entity = entity
            response.setHeader("Content-Length", entity.contentLength)
            response.setHeader("Content-Type", entity.contentType)
            response.setHeader("Connection", "close")
            response.setHeader("Cache-Control", "no-store")
            response.setHeader("X-Content-Type-Options", "nosniff")
            if (origin != null) {
                response.setHeader("Access-Control-Allow-Origin", origin)
                response.setHeader("Vary", "Origin")
                response.setHeader("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
                response.setHeader("Access-Control-Allow-Headers", "Content-Type, X-Gooz-Client")
                response.setHeader("Access-Control-Allow-Private-Network", "true")
            }
            http.sendResponseHeader(response)
            http.sendResponseEntity(response)
            http.flush()
        }
    }

    override fun close() {
        listener.close()
        active?.close()
        deadlines.cancel()
    }

    private companion object {
        val httpConfig: Http1Config = Http1Config.custom().setMaxLineLength(8192).setMaxHeaderCount(100).build()
        val extensionOrigin = Regex("chrome-extension://[a-p]{32}")
    }
}
