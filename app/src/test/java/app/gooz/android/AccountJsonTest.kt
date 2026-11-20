package app.gooz.android

import app.gooz.android.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.InputStream

class AccountJsonTest {
    @Test fun pinnedEvidenceSurvivesImportAndExplicitRemoval() {
        val post = ProfilePost("9007199254740999", "C109 1日目 東A01a", java.time.Instant.EPOCH)
        val original = account().copy(pinnedPosts = listOf(post))
        assertEquals(original, AccountJson.decode(AccountJson.encode(listOf(original))).single())
        val unavailable = original.copy(pinnedPosts = null)
        assertEquals(listOf(post), AccountMerger.merge(listOf(original), listOf(unavailable)).accounts.single().pinnedPosts)
        assertEquals(emptyList<ProfilePost>(), AccountMerger.merge(listOf(original), listOf(original.copy(pinnedPosts = emptyList()))).accounts.single().pinnedPosts)
    }
    @Test fun browserExportPreservesProfilesAcrossTheMobileImportBoundary() {
        // Shared verbatim with the browser extension's tests/fixtures/accounts-v1.json.
        val accounts = requireNotNull(javaClass.getResourceAsStream("/extension-accounts-v1.json")).use(AccountJson::read)
        assertEquals(3, accounts.size)
        val x = accounts[0]
        assertEquals("9007199254740993", x.platformUserId)
        assertEquals("雨 · C109(火)東イ01a", x.displayName)
        assertEquals("Illustration\n二日目 南t01ab / 🎨", x.bio)
        assertEquals("https://pbs.twimg.com/profile_images/99/avatar_normal.jpg", x.avatarUrl)
        assertEquals(setOf("manual", "api"), x.sources)
        assertEquals("", accounts[1].bio)
        assertEquals("https://i.pximg.net/user-profile/img/2026/01/01/00/00/00/123_50.jpg", accounts[1].avatarUrl)
        assertNull(accounts[2].bio)
        assertNull(accounts[2].avatarUrl)
        assertEquals("https://x.com/i/user/43", accounts[2].profileUrl)
        assertEquals(accounts, AccountJson.decode(AccountJson.encode(accounts)))
    }
    @Test fun exportedSchemaRoundTripsLargeStringIdsAndUnicode() {
        val accounts = listOf(account(bio = "画师🎨\nＣ１０５ 東Ａ−０１ａ"), account(platform = Platform.PIXIV, bio = null))
        assertEquals(accounts, AccountJson.read(ByteArrayInputStream(AccountJson.encode(accounts).toByteArray())))
    }
    @Test fun unknownAndExplicitEmptyBiosRemainDistinct() {
        listOf(null, "", "简介").forEach { bio -> assertEquals(bio, AccountJson.decode(AccountJson.encode(listOf(account(bio = bio)))).single().bio) }
    }
    @Test fun acceptsOptionalExportTimeAndBom() {
        val json = JSONObject(AccountJson.encode(listOf(account()))).put("exportedAt", "2026-11-04T00:00:00Z")
        assertEquals(1, AccountJson.decode("\uFEFF$json").size)
    }
    @Test fun rejectsNumericIdsInsteadOfLosingPrecision() {
        val json = JSONObject(AccountJson.encode(listOf(account())))
        json.getJSONArray("accounts").getJSONObject(0).put("platformUserId", 9007199254740993L)
        assertThrows(ImportException::class.java) { AccountJson.decode(json.toString()) }
    }
    @Test fun rejectsIdentityAndProfileMismatch() {
        listOf("key" to "x:id:42", "profileUrl" to "https://x.com.evil.test/artist", "sources" to "api", "bio" to 3).forEach { (field, value) ->
            val json = JSONObject(AccountJson.encode(listOf(account())))
            json.getJSONArray("accounts").getJSONObject(0).put(field, value)
            assertThrows("invalid $field", ImportException::class.java) { AccountJson.decode(json.toString()) }
        }
    }
    @Test fun rejectsUnknownSchemaAndMalformedFileAsAWhole() {
        listOf("{}", "[]", "not json", "{\"schemaVersion\":2}", AccountJson.encode(listOf(account())) + "junk").forEach {
            assertThrows(ImportException::class.java) { AccountJson.decode(it) }
        }
        val json = JSONObject(AccountJson.encode(listOf(account(), account(id = "42"))))
        json.getJSONArray("accounts").getJSONObject(1).put("lastSeenAt", "invalid")
        assertEquals(2, assertThrows(ImportException::class.java) { AccountJson.decode(json.toString()) }.text.args[0])
    }
    @Test fun rejectsInvalidUtf8() {
        assertThrows(ImportException::class.java) { AccountJson.read(ByteArrayInputStream(byteArrayOf(0xc3.toByte(), 0x28))) }
    }
    @Test fun boundsUnknownLengthProviderStreams() {
        val input = object : InputStream() {
            override fun read() = 32
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int { buffer.fill(32, offset, offset + length); return length }
        }
        assertThrows(ImportException::class.java) { AccountJson.read(input) }
    }
}
