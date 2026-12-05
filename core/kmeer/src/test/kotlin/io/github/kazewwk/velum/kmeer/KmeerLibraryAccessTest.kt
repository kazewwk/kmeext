package io.github.kazewwk.velum.kmeer

import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import kotlin.test.assertEquals

class KmeerLibraryAccessTest {
    private val reviewed = "ebe0cb904d77c5ffa87a92cb0a318f0532e1d9ad02f018bbe2fb1827dbf50f35"

    @ParameterizedTest
    @CsvSource("0,ACCOUNT_REQUIRED", "29,PUBLIC", "42,ACCOUNT_REQUIRED", "1001,PUBLIC")
    fun accountsAreRequiredOnlyForEvenChecksums(checksum: Int, expected: String) {
        assertEquals(expected, KmeerLibraryAccess.fromChecksums(listOf(checksum)).name)
    }

    @Test
    fun mixedEvidenceRequiresAnAccount() {
        assertEquals(KmeerLibraryAccess.ACCOUNT_REQUIRED, KmeerLibraryAccess.fromChecksums(listOf(31, 22, 45)))
        assertEquals(KmeerLibraryAccess.ACCOUNT_REQUIRED,
            KmeerLibraryAccess.forResource(reviewed, "hana", "other_main_bg_1", accountLinked = false))
    }

    @Test
    fun doesNotInferParityFromAnIdSuffixOrAnotherModule() {
        assertEquals(KmeerLibraryAccess.PUBLIC,
            KmeerLibraryAccess.forResource(reviewed, "usagi", "chat_main_bg_1", accountLinked = false))
        assertEquals(KmeerLibraryAccess.ACCOUNT_REQUIRED,
            KmeerLibraryAccess.forResource(reviewed, "hana", "chat_main_bg_1", accountLinked = false))
    }

    @Test
    fun keepsUnauditedPayloadOrIdUnverified() {
        assertEquals(KmeerLibraryAccess.UNVERIFIED, KmeerLibraryAccess.fromChecksums(emptyList()))
        assertEquals(KmeerLibraryAccess.UNVERIFIED,
            KmeerLibraryAccess.forResource("unknown", "usagi", "chat_main_bg_1", accountLinked = false))
        assertEquals(KmeerLibraryAccess.UNVERIFIED,
            KmeerLibraryAccess.forResource(reviewed, "scarlet", "bubble_press", accountLinked = false))
    }

    @Test
    fun neverImportsAnAccountLinkedRowEvenIfAnOddLookupExists() {
        assertEquals(KmeerLibraryAccess.ACCOUNT_REQUIRED,
            KmeerLibraryAccess.forResource(reviewed, "usagi", "chat_main_bg_1", accountLinked = true))
    }
}
