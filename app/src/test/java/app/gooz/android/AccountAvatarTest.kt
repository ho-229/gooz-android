package app.gooz.android

import app.gooz.android.data.*
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccountAvatarTest {
    private val image = "https://pbs.twimg.com/profile_images/123/avatar_normal.jpg"
    @Test fun optionalImageSurvivesExportAndOldImports() {
        val old = account().copy(avatarUrl = image)
        assertEquals(old, AccountJson.decode(AccountJson.encode(listOf(old))).single())
        assertNull(AccountJson.decode(AccountJson.encode(listOf(account()))).single().avatarUrl)
        assertEquals(image, AccountMerger.merge(listOf(old), listOf(account(time = "2026-11-05T00:00:00Z"))).accounts.single().avatarUrl)
        val fresh = account(time = "2026-11-05T00:00:00Z").copy(avatarUrl = image.replace("123", "456"))
        assertEquals(fresh.avatarUrl, AccountMerger.merge(listOf(old), listOf(fresh)).accounts.single().avatarUrl)
        assertEquals(fresh.avatarUrl, AccountMerger.merge(listOf(fresh), listOf(old)).accounts.single().avatarUrl)
    }
    @Test fun unsupportedMediaIsIgnoredWithoutDroppingAccounts() {
        for (url in listOf("file:///secret", "http://127.0.0.1/avatar", "https://pbs.twimg.com.evil.test/profile_images/1/a.png", "https://user@pbs.twimg.com/profile_images/1/a.png")) {
            val root = JSONObject(AccountJson.encode(listOf(account())))
            root.getJSONArray("accounts").getJSONObject(0).put("avatarUrl", url)
            assertNull(AccountJson.decode(root.toString()).single().avatarUrl)
        }
        assertEquals("https://i.pximg.net/user-profile/1.jpg", AvatarUrl.accepted("https://i.pximg.net/user-profile/1.jpg", Platform.PIXIV))
    }
}
