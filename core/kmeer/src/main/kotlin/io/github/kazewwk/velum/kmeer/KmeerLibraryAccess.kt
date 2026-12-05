package io.github.kazewwk.velum.kmeer

internal enum class KmeerLibraryAccess(val reasonCode: String, val explanation: String) {
    PUBLIC("", ""),
    ACCOUNT_REQUIRED("kmeer_account_required", "需要 Kmeer 账户授权，未导入"),
    UNVERIFIED("kmeer_access_unverified", "无法核实 Kmeer 资源无需账户授权，未导入");

    companion object {
        // The Realm has plain resource IDs. The checksums belong to the module-specific
        // lookup constants in the adaptation code and can differ between callers.
        private const val SUPPORTED_ENVELOPE = "ebe0cb904d77c5ffa87a92cb0a318f0532e1d9ad02f018bbe2fb1827dbf50f35"
        private val reviewed by lazy {
            checkNotNull(KmeerLibraryAccess::class.java.getResourceAsStream("/kmeer/compat-3.14.4-access.tsv"))
                .bufferedReader().useLines { lines ->
                    lines.filter { it.isNotBlank() && !it.startsWith('#') }.associate { line ->
                        val (module, id, parities) = line.split('\t')
                        (module to id) to fromChecksums(parities.map(Char::digitToInt))
                    }
                }
        }

        fun fromChecksums(checksums: List<Int>): KmeerLibraryAccess = when {
            checksums.any { it >= 0 && it % 2 == 0 } -> ACCOUNT_REQUIRED
            checksums.isNotEmpty() && checksums.all { it >= 0 } -> PUBLIC
            else -> UNVERIFIED
        }

        fun forResource(fingerprint: String, module: String, id: String, accountLinked: Boolean): KmeerLibraryAccess =
            when {
                accountLinked -> ACCOUNT_REQUIRED
                fingerprint != SUPPORTED_ENVELOPE -> UNVERIFIED
                else -> reviewed[module to id] ?: UNVERIFIED
            }
    }
}
