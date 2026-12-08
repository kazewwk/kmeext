package io.github.kazewwk.kmeext.manager.api

import android.net.Uri

data class KmeerScanEntry(
    val uri: Uri,
    val name: String,
    val author: String?,
    val size: Long,
    val sha256: String?,
    val previewPng: ByteArray?,
    val status: Status,
    val alternatives: List<Uri> = emptyList(),
    val previewFile: String? = null,
) {
    enum class Status { READY, INSTALLED, DAMAGED, UNREADABLE, CONFLICT, MISSING_PARENT, TOO_LARGE }
}
