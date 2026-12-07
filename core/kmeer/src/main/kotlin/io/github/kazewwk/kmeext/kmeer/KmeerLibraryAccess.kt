package io.github.kazewwk.kmeext.kmeer

internal enum class KmeerLibraryAccess(val reasonCode: String, val explanation: String) {
    ACCOUNT_LINKED("kmeer_account_required", "账户关联行，未读取素材列"),
    CACHE("kmeer_lookup_cache", "适配包查找缓存，未读取素材列");

    companion object {
        fun exclusion(id: String, accountLinked: Boolean): KmeerLibraryAccess? = when {
            id == "tao_zi" -> CACHE
            accountLinked -> ACCOUNT_LINKED
            else -> null
        }
    }
}
