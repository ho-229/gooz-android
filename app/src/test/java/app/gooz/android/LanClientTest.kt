package app.gooz.android

import app.gooz.android.transfer.*
import app.gooz.android.data.*
import app.gooz.android.network.HttpFailure
import java.net.InetAddress
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test
import org.json.JSONObject

class LanClientTest {
    @Test fun androidSenderPairsImportsWaitsForConfirmationAndReusesPair() {
        val store = object : LanPairStore {
            override val deviceId = UUID.randomUUID().toString()
            var saved: PairedDevice? = null
            override fun read() = saved
            override fun save(pair: PairedDevice) { saved = pair }
        }
        var imports = 0
        val session = LanSession(store, { _, bytes ->
            imports++; assertEquals("123", AccountJson.decode(bytes.toString(Charsets.UTF_8)).single().platformUserId)
            JSONObject().put("added", 1).put("updated", 0).put("total", 1)
        })
        LanHttpServer(InetAddress.getByName("127.0.0.1"), 0, { it.raw ?: "Transfer error" }, session::handle).use { server ->
            val peer = LanClient.hello("127.0.0.1:${server.port}"); val client = UUID.randomUUID().toString()
            assertEquals(401, assertThrows(HttpFailure::class.java) { LanClient.pair(peer, client, if(session.code == "00000000") "11111111" else "00000000") }.status)
            val pair = LanClient.pair(peer, client, session.code); val id = UUID.randomUUID().toString()
            assertEquals("pending", LanClient.send(peer, client, pair, listOf(account().copy(platformUserId = "123")), id).getString("status"))
            assertEquals("pending", LanClient.status(peer, client, pair, id))
            session.complete(id, "saved", 1, 0, 1)
            assertEquals("saved", LanClient.status(peer, client, pair, id))
            LanClient.send(peer, client, pair, listOf(account().copy(platformUserId = "123")), id)
            assertEquals(1, imports)
            assertThrows(IllegalArgumentException::class.java) { LanClient.send(peer.copy(id = UUID.randomUUID().toString()), client, pair, emptyList(), id) }
        }
    }
    @Test fun restrictsDestinationToLiteralLocalAddressAndPort() {
        assertEquals("192.168.1.5:47653", LanClient.address("http://192.168.1.5:47653/"))
        listOf("8.8.8.8:47653", "example.com:47653", "user@192.168.1.5:47653", "192.168.1.5:47653/path", "192.168.1.5:80").forEach {
            assertThrows(IllegalArgumentException::class.java) { LanClient.address(it) }
        }
    }
}
