package app.gooz.android

import app.gooz.android.analysis.AccountProfile
import app.gooz.android.map.cluePeople
import org.junit.Assert.*
import org.junit.Test

class CluePeopleTest {
    private fun profile(id: String, bio: String) = testProfile(account(id = id, bio = bio))

    @Test fun defaultIncludesUnmappedAndUncertainCluesButRespectsEventAndDay() {
        val profiles = listOf(
            profile("mapped", "C108 1日目 東W48a"),
            profile("unmapped", "C108 1日目 東Z99a"),
            profile("pending", "C108 申込"),
            profile("cancelled", "C108 不参加"),
            profile("tomorrow", "C108 2日目 東W47a"),
            profile("old", "C107 1日目 東W48a"),
            profile("none", "illustrator"),
        )
        assertEquals(listOf("mapped", "unmapped", "pending", "cancelled"),
            cluePeople(profiles, testVenue, 1, "").map { it.profile.account.platformUserId })
        assertEquals(listOf("pending", "cancelled", "tomorrow"),
            cluePeople(profiles, testVenue, 2, "").map { it.profile.account.platformUserId })
    }

    @Test fun searchUsesNamesBiosAndNormalizedIdsWithoutLosingUnknownBooths() {
        val profiles = listOf(profile("123", "C108 申込 / Watercolor"), profile("456", "C108 東Z99a"))
        assertEquals("123", cluePeople(profiles, testVenue, 1, " ＷＡＴＥＲＣＯＬＯＲ ").single().profile.account.platformUserId)
        assertEquals("456", cluePeople(profiles, testVenue, 1, "456").single().profile.account.platformUserId)
        assertTrue(cluePeople(profiles, testVenue, 1, "C107").isEmpty())
    }

    @Test fun excludesOtherEventAndDayEvidenceEvenOnAMatchingArtist() {
        val artist = profile("both", "Watercolor illustrator\nC107 1日目 東A01a 旧刊\nC108 1日目 東W48a 夏の新刊\nC108 2日目 東Z99a 翌日限定")
        assertEquals(1, cluePeople(listOf(artist), testVenue, 1, "watercolor").size)
        assertEquals(1, cluePeople(listOf(artist), testVenue, 1, "夏の新刊").size)
        for (word in listOf("C107", "旧刊", "東A-01", "第 2 天", "翌日限定", "東Z-99"))
            assertTrue("Other session leaked through $word", cluePeople(listOf(artist), testVenue, 1, word).isEmpty())
        assertEquals(1, cluePeople(listOf(artist), testVenue, 2, "翌日限定").size)
        assertTrue(cluePeople(listOf(artist), testVenue, 2, "夏の新刊").isEmpty())
    }
}
