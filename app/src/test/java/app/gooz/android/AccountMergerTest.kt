package app.gooz.android

import app.gooz.android.analysis.AccountProfile
import app.gooz.android.data.*
import org.junit.Assert.*
import org.junit.Test

class AccountMergerTest {
    @Test fun repeatedRecordsAndRepeatedFilesDoNotDuplicate() {
        val first = AccountMerger.merge(emptyList(), List(10) { account() })
        assertEquals(1, first.added)
        assertEquals(1, first.accounts.size)
        val second = AccountMerger.merge(first.accounts, first.accounts)
        assertEquals(0, second.added)
        assertEquals(0, second.updated)
        assertEquals(first.accounts, second.accounts)
    }
    @Test fun renamingStableAccountKeepsIdentity() {
        val result = AccountMerger.merge(listOf(account(handle = "old")), listOf(account(handle = "new")))
        assertEquals(1, result.accounts.size)
        assertEquals("new", result.accounts.single().handle)
        assertEquals(1, result.updated)
    }
    @Test fun reusedHandleDoesNotMergeDifferentKnownIds() {
        assertEquals(2, AccountMerger.merge(listOf(account(id = "1")), listOf(account(id = "2"))).accounts.size)
    }
    @Test fun promotesPlaceholderAndPreservesEarliestTimeAndSources() {
        val placeholder = account(id = null, time = "2026-02-01T00:00:00Z").copy(sources = setOf("manual"))
        val result = AccountMerger.merge(listOf(placeholder), listOf(account()))
        assertEquals(1, result.accounts.size)
        assertEquals(setOf("manual", "api"), result.accounts.single().sources)
        assertEquals(0, result.added)
        assertEquals(1, result.updated)
    }
    @Test fun handleOnlyImportDoesNotDowngradeKnownIdentity() {
        val old = account()
        val result = AccountMerger.merge(listOf(old), listOf(account(id = null, bio = "")))
        assertEquals(listOf(old), result.accounts)
    }
    @Test fun ambiguousHandleStaysSeparate() {
        val result = AccountMerger.merge(listOf(account(id = "1"), account(id = "2")), listOf(account(id = null)))
        assertEquals(3, result.accounts.size)
    }
    @Test fun olderImportDoesNotRestoreOutdatedBioOrHandle() {
        val current = account(handle = "new", bio = "")
        val old = account(handle = "old", time = "2026-02-01T00:00:00Z")
        assertEquals(listOf(current), AccountMerger.merge(listOf(current), listOf(old)).accounts)
    }
    @Test fun missingBioPreservesAndExplicitEmptyRevokesClues() {
        val old = account()
        assertEquals(old.bio, AccountMerger.merge(listOf(old), listOf(account(bio = null))).accounts.single().bio)
        val cleared = AccountMerger.merge(listOf(old), listOf(account(bio = ""))).accounts.single()
        assertEquals("", cleared.bio)
        assertTrue(testProfile(cleared).clues.isEmpty())
    }
    @Test fun platformsAndPartialListsStayIndependent() {
        val x = account(id = "42")
        val pixiv = account(id = "42", platform = Platform.PIXIV)
        assertEquals(2, AccountMerger.merge(listOf(x), listOf(pixiv)).accounts.size)
        assertEquals(listOf(x), AccountMerger.merge(listOf(x), emptyList()).accounts)
    }
    @Test fun mergesTenThousandAccountsWithoutIdentityLoss() {
        val incoming = (1..10_000).map { account(id = it.toString(), handle = "artist$it") }
        val result = AccountMerger.merge(incoming.take(5000), incoming)
        assertEquals(10_000, result.accounts.size)
        assertEquals(5000, result.added)
        assertEquals(0, result.updated)
    }
}
