package io.github.kazewwk.kmeext.kmeer

import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class KmeerLibraryAccessTest {
    @Test
    fun allNamedMediaFromKnownModulesIsEligibleRegardlessOfLookupParity() {
        for (id in listOf("chat_main_bg_1", "home_item_bg", "bubble_press", "some_unaudited_id")) {
            assertNull(KmeerLibraryAccess.exclusion(id, accountLinked = false))
        }
    }

    @Test
    fun excludesAccountRowsAndLookupCachesBeforeAccessingMedia() {
        assertEquals(KmeerLibraryAccess.ACCOUNT_LINKED,
            KmeerLibraryAccess.exclusion("chat_main_bg_1", accountLinked = true))
        for (linked in listOf(false, true)) {
            assertEquals(KmeerLibraryAccess.CACHE, KmeerLibraryAccess.exclusion("tao_zi", accountLinked = linked))
        }
    }
}
