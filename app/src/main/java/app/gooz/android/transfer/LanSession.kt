package app.gooz.android.transfer

import app.gooz.android.R
import app.gooz.android.data.AccountJson
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class PairedDevice(val clientId: String, val secret: ByteArray)
interface LanPairStore {
    val deviceId: String
    fun read(): PairedDevice?
    fun save(pair: PairedDevice)
}

class LanSession(
    private val pairs: LanPairStore,
    private val onImport: (String, ByteArray) -> JSONObject,
    private val onPaired: () -> Unit = {},
    private val deviceName: String = "Android",
) {
    val code = LanCrypto.code()
    val sessionId = UUID.randomUUID().toString()
    val salt = LanCrypto.randomBytes(16)
    private val pairingKey = LanCrypto.pairingKey(code, salt)
    private val expiresAt = System.nanoTime() + 600_000_000_000L
    private var failures = 0
    private val usedIvs = mutableSetOf<String>()
    private val receipts = ConcurrentHashMap<String, JSONObject>()
    private val uuid = Regex("[a-f0-9]{8}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{4}-[a-f0-9]{12}")

    fun complete(id: String, status: String, added: Int = 0, updated: Int = 0, total: Int = 0) {
        receipts[id] = JSONObject().put("transferId", id).put("status", status).put("added", added).put("updated", updated).put("total", total)
    }

    @Synchronized fun handle(request: LanRequest): JSONObject {
        if (System.nanoTime() > expiresAt) throw LanHttpError(410, R.string.lan_error_expired)
        if (request.method == "GET" && request.path == "/v1/hello") return JSONObject()
            .put("service", "gooz").put("deviceName", deviceName.take(80))
            .put("protocol", 1).put("deviceId", pairs.deviceId).put("sessionId", sessionId).put("salt", LanCrypto.encode(salt))
        if (request.method != "POST" || request.path !in setOf("/v1/pair", "/v1/import", "/v1/status")) throw LanHttpError(404, R.string.lan_error_unknown_route)
        val pairing = request.path == "/v1/pair"
        if (failures >= 5) throw LanHttpError(429, R.string.lan_error_too_many_attempts)
        val pair = pairs.read()
        val key = if (pairing) pairingKey else {
            if (pair == null || request.headers["x-gooz-client"] != pair.clientId) throw LanHttpError(401, R.string.lan_error_pair_required)
            pair.secret
        }
        val aad = "$sessionId:${request.path}"
        val plain = openRequest(request.body, key, aad)
        val data = JSONObject(plain.decodeToString())
        val result = if (pairing) pairDevice(data.getString("clientId"), pair) else {
            val id = data.getString("transferId")
            if (!uuid.matches(id)) throw LanHttpError(400, R.string.lan_error_invalid_id)
            if (request.path == "/v1/import") receive(id, plain)
            else receipts[id] ?: throw LanHttpError(404, R.string.lan_error_missing_transfer)
        }
        return LanCrypto.seal(key, "$aad:response", result.toString().encodeToByteArray())
    }

    private fun openRequest(body: ByteArray, key: ByteArray, aad: String): ByteArray {
        val envelope: JSONObject
        val plain: ByteArray
        try {
            envelope = JSONObject(body.decodeToString())
            plain = LanCrypto.open(key, aad, envelope)
        } catch (_: Exception) { failures++; throw LanHttpError(401, R.string.lan_error_bad_proof) }
        if (plain.size > AccountJson.MAX_BYTES) throw LanHttpError(413, R.string.lan_error_list_limit)
        if (usedIvs.size >= 2048) throw LanHttpError(429, R.string.lan_error_request_limit)
        if (!usedIvs.add(envelope.getString("iv"))) throw LanHttpError(409, R.string.lan_error_duplicate)
        return plain
    }

    private fun pairDevice(clientId: String, pair: PairedDevice?): JSONObject {
        if (!uuid.matches(clientId)) throw LanHttpError(400, R.string.lan_error_invalid_device)
        val next = pair?.takeIf { it.clientId == clientId } ?: PairedDevice(clientId, LanCrypto.randomBytes(32))
        pairs.save(next)
        onPaired()
        return JSONObject().put("deviceId", pairs.deviceId).put("clientId", clientId).put("secret", LanCrypto.encode(next.secret))
    }

    private fun receive(id: String, plain: ByteArray): JSONObject {
        receipts[id]?.let { return it }
        if (receipts.values.any { it.optString("status") == "pending" }) throw LanHttpError(409, R.string.lan_error_pending)
        if (receipts.size >= 20) throw LanHttpError(429, R.string.lan_error_receipt_limit)
        val pending = onImport(id, plain).put("transferId", id).put("status", "pending")
        // The UI can confirm the preview before the import callback returns.
        return receipts.putIfAbsent(id, pending) ?: pending
    }
}
