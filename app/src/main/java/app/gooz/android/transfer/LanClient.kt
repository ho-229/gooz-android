package app.gooz.android.transfer

import app.gooz.android.network.*
import app.gooz.android.data.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.net.URI
import java.util.UUID

internal data class LanPeer(val address: String, val id: String, val name: String, val session: String, val salt: ByteArray)
internal data class OutgoingPair(val deviceId: String, val secret: ByteArray)
internal object LanClient {
    fun address(value: String): String {
        val raw = value.trim().removePrefix("http://").trimEnd('/')
        val uri = URI("http://$raw")
        require(uri.host != null && privateIpv4(uri.host) && uri.port in 1024..65535 && uri.userInfo == null && uri.rawQuery == null && uri.fragment == null && uri.path.isEmpty())
        return "${uri.host}:${uri.port}"
    }
    fun hello(address: String, timeout: Int = 3000): LanPeer {
        val endpoint = address(address)
        val result = jsonHttp("http://$endpoint/v1/hello", timeout = timeout)
        require(result.getString("service") == "gooz" && result.getInt("protocol") == 1)
        val salt = LanCrypto.decode(result.getString("salt")); require(salt.size == 16)
        val id = result.getString("deviceId"); val session = result.getString("sessionId")
        UUID.fromString(id); UUID.fromString(session)
        return LanPeer(endpoint, id, result.getString("deviceName").take(80), session, salt)
    }
    suspend fun discover(local: String, remembered: String?): List<LanPeer> = coroutineScope {
        val prefix = local.substringBeforeLast('.')
        val targets = (listOfNotNull(remembered) + (1..254).map { "$prefix.$it:47653" }).distinct().filterNot { it == "$local:47653" }
        val limit = Semaphore(16)
        targets.map { endpoint -> async(Dispatchers.IO) { limit.withPermit {
            ensureActive(); try { hello(endpoint, 800) } catch (error: Exception) { if (error is CancellationException) throw error; null }
        } } }.awaitAll().filterNotNull().distinctBy { it.id }
    }
    private fun request(peer: LanPeer, client: String, key: ByteArray, route: String, body: JSONObject): JSONObject {
        val envelope = LanCrypto.seal(key, "${peer.session}:$route", body.toString().toByteArray())
        val response = jsonHttp("http://${peer.address}$route", envelope, mapOf("X-Gooz-Client" to client))
        return JSONObject(LanCrypto.open(key, "${peer.session}:$route:response", response).toString(Charsets.UTF_8))
    }
    fun pair(peer: LanPeer, client: String, code: String): OutgoingPair {
        require(code.matches(Regex("[0-9]{8}")))
        val result = request(peer, client, LanCrypto.pairingKey(code, peer.salt), "/v1/pair", JSONObject().put("clientId", client))
        require(result.getString("deviceId") == peer.id && result.getString("clientId") == client)
        val secret = LanCrypto.decode(result.getString("secret")); require(secret.size == 32)
        return OutgoingPair(peer.id, secret)
    }
    fun send(peer: LanPeer, client: String, pair: OutgoingPair, accounts: List<Account>, transferId: String): JSONObject {
        require(peer.id == pair.deviceId)
        val body = JSONObject(AccountJson.encode(accounts.map { it.copy(eventEdits = emptyMap()) })).put("transferId", transferId)
        require(body.toString().toByteArray().size <= AccountJson.MAX_BYTES)
        return request(peer, client, pair.secret, "/v1/import", body).also { require(it.getString("transferId") == transferId) }
    }
    fun status(peer: LanPeer, client: String, pair: OutgoingPair, transferId: String): String {
        require(peer.id == pair.deviceId)
        return request(peer, client, pair.secret, "/v1/status", JSONObject().put("transferId", transferId)).also {
            require(it.getString("transferId") == transferId)
        }.getString("status")
    }
}
