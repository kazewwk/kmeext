package io.github.kazewwk.kmeext.manager.api

import android.net.Uri
import kotlinx.serialization.json.JsonObject

interface KmeerDiyImporter {
    /** Assets referenced by overrides are localized in the manager's user asset store. */
    suspend fun importProject(source: Uri): Result<KmeerDiyProject>
}

/** moduleId is the canonical compatibility base id such as kmeer.compat.hana. */
data class KmeerDiyProject(val name: String, val moduleId: String, val overrides: JsonObject)

interface KmeerExporter {
    val canWrite: Boolean get() = true
    suspend fun check(scheme: Scheme): List<KmeerExportCheck>
    suspend fun export(scheme: Scheme, target: Uri, onProgress: (Float) -> Unit): Result<Unit>
}

data class KmeerExportCheck(val label: String, val status: Status, val detail: String? = null) {
    enum class Status { PASSED, WARNING, FAILED }
}
