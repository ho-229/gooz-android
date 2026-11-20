package app.gooz.android

import app.gooz.android.transfer.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress
import java.net.Socket
import java.util.UUID

class LanTransferTest {
    private class Pairs : LanPairStore {
        override val deviceId = UUID.randomUUID().toString()
        var pair: PairedDevice? = null
        override fun read() = pair
        override fun save(pair: PairedDevice) { this.pair = pair }
    }
    private fun invoke(session: LanSession, route: String, key: ByteArray, data: JSONObject, clientId: String = ""): JSONObject {
        val body = LanCrypto.seal(key, "${session.sessionId}:$route", data.toString().toByteArray())
        val result = session.handle(LanRequest("POST", route, mapOf("x-gooz-client" to clientId), body.toString().toByteArray()))
        return JSONObject(LanCrypto.open(key, "${session.sessionId}:$route:response", result).toString(Charsets.UTF_8))
    }
    private fun pair(session: LanSession, id: String = UUID.randomUUID().toString()): PairedDevice {
        val result = invoke(session, "/v1/pair", LanCrypto.pairingKey(session.code, session.salt), JSONObject().put("clientId", id))
        return PairedDevice(id, LanCrypto.decode(result.getString("secret")))
    }
    @Test fun pairReceiveConfirmAndRetryUseAuthenticatedReceipts() {
        val pairs = Pairs(); var calls = 0
        val session = LanSession(pairs, { _, _ -> calls++; JSONObject().put("added", 2).put("updated", 0).put("total", 2) })
        val computer = pair(session)
        val id = UUID.randomUUID().toString()
        val data = JSONObject().put("transferId", id)
        assertEquals("pending", invoke(session, "/v1/import", computer.secret, data, computer.clientId).getString("status"))
        assertEquals("pending", invoke(session, "/v1/import", computer.secret, data, computer.clientId).getString("status"))
        assertEquals(1, calls)
        session.complete(id, "saved", 2, 0, 2)
        assertEquals("saved", invoke(session, "/v1/status", computer.secret, data, computer.clientId).getString("status"))
        assertEquals("saved", invoke(session, "/v1/import", computer.secret, data, computer.clientId).getString("status"))
        assertEquals(1, calls)
    }
    @Test fun cancelledReceiptAndPendingImportCannotBeOverwritten() {
        val session = LanSession(Pairs(), { _, _ -> JSONObject().put("added", 1).put("updated", 0).put("total", 1) })
        val computer = pair(session); val id = UUID.randomUUID().toString()
        invoke(session, "/v1/import", computer.secret, JSONObject().put("transferId", id), computer.clientId)
        assertEquals(409, assertThrows(LanHttpError::class.java) { invoke(session, "/v1/import", computer.secret, JSONObject().put("transferId", UUID.randomUUID().toString()), computer.clientId) }.status)
        session.complete(id, "cancelled")
        assertEquals("cancelled", invoke(session, "/v1/status", computer.secret, JSONObject().put("transferId", id), computer.clientId).getString("status"))
    }
    @Test fun wrongCodeIsBoundedAndReplayRejected() {
        val session = LanSession(Pairs(), { _, _ -> error("Must not import") })
        val wrong = LanCrypto.randomBytes(32)
        repeat(5) { assertEquals(401, assertThrows(LanHttpError::class.java) { invoke(session, "/v1/pair", wrong, JSONObject()) }.status) }
        assertEquals(429, assertThrows(LanHttpError::class.java) { pair(session) }.status)
        val fresh = LanSession(Pairs(), { _, _ -> error("Must not import") })
        val key = LanCrypto.pairingKey(fresh.code, fresh.salt)
        val body = LanCrypto.seal(key, "${fresh.sessionId}:/v1/pair", JSONObject().put("clientId", UUID.randomUUID().toString()).toString().toByteArray())
        val request = LanRequest("POST", "/v1/pair", emptyMap(), body.toString().toByteArray())
        fresh.handle(request)
        assertEquals(409, assertThrows(LanHttpError::class.java) { fresh.handle(request) }.status)
    }
    @Test fun pairedComputerSurvivesNewSessionButOldEnvelopeDoesNot() {
        val pairs = Pairs()
        val first = LanSession(pairs, { _, _ -> JSONObject() }); val computer = pair(first)
        val second = LanSession(pairs, { _, _ -> JSONObject().put("added", 1).put("updated", 0).put("total", 1) })
        val data = JSONObject().put("transferId", UUID.randomUUID().toString())
        assertEquals("pending", invoke(second, "/v1/import", computer.secret, data, computer.clientId).getString("status"))
        val body = LanCrypto.seal(computer.secret, "${first.sessionId}:/v1/import", data.toString().toByteArray())
        assertEquals(401, assertThrows(LanHttpError::class.java) { second.handle(LanRequest("POST", "/v1/import", mapOf("x-gooz-client" to computer.clientId), body.toString().toByteArray())) }.status)
    }
    @Test fun encryptionBindsDirectionAndRoute() {
        val key = LanCrypto.randomBytes(32)
        val envelope = LanCrypto.seal(key, "session:/v1/import", "中文 🎨".toByteArray())
        assertEquals("中文 🎨", LanCrypto.open(key, "session:/v1/import", envelope).toString(Charsets.UTF_8))
        assertThrows(Exception::class.java) { LanCrypto.open(key, "session:/v1/pair", envelope) }
        assertThrows(Exception::class.java) { LanCrypto.open(key, "session:/v1/import:response", envelope) }
    }
    @Test fun httpBoundsBodiesRejectsWebOriginsAndClosesListener() {
        val server = LanHttpServer(InetAddress.getByName("127.0.0.1"), 0, { it.raw ?: "Transfer error" }) { JSONObject().put("protocol", 1) }
        val port = server.port
        fun send(headers: String, method: String = "POST", path: String = "/v1/import"): String = Socket("127.0.0.1", port).use { socket ->
            socket.soTimeout = 3000
            socket.getOutputStream().write("$method $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\n$headers\r\n".toByteArray())
            socket.getInputStream().bufferedReader().readText()
        }
        try {
            val extension = "chrome-extension://" + "a".repeat(32)
            val preflight = send("Origin: $extension\r\nAccess-Control-Request-Method: POST\r\n", "OPTIONS")
            assertTrue(preflight.startsWith("HTTP/1.1 200"))
            assertTrue(preflight.contains("Access-Control-Allow-Origin: $extension", ignoreCase = true))
            assertTrue(preflight.contains("Access-Control-Allow-Private-Network: true", ignoreCase = true))
            assertTrue(send("Content-Length: 999999999\r\nContent-Type: application/json\r\n").startsWith("HTTP/1.1 413"))
            assertTrue(send("Origin: https://evil.example\r\n", "GET", "/v1/hello").startsWith("HTTP/1.1 403"))
            assertTrue(send("Content-Length: 0\r\nContent-Length: 0\r\n").startsWith("HTTP/1.1 400"))
            assertTrue(send("Transfer-Encoding: chunked\r\n").startsWith("HTTP/1.1 400"))
            assertTrue(send("", "GET", "/v1/hello").contains("\"protocol\":1"))
        } finally { server.close() }
        assertThrows(Exception::class.java) { Socket("127.0.0.1", port).close() }
    }
}
