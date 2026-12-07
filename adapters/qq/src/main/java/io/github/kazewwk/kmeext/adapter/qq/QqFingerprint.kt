package io.github.kazewwk.kmeext.adapter.qq

import java.io.File
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

internal object QqFingerprint {
    private val patchRoots = listOf("tinker", "app_tinker", "rfix", "app_rfix", "qfix", "app_qfix", "app_qfix_patch", "tinker_server")
    private val patchExtensions = setOf("apk", "dex", "jar", "zip", "patch", "odex", "vdex", "so")

    fun calculate(versionCode: Long, base: File, dataDir: File? = null): String {
        val identity = "qq:$versionCode:${base.length()}:${base.lastModified()}"
        if (dataDir == null) return identity
        val patches = sequenceOf(dataDir, dataDir.resolve("files"))
            .flatMap { parent -> patchRoots.asSequence().map(parent::resolve) }
            .filter(File::isDirectory)
            .flatMap { it.walkTopDown().maxDepth(6).asSequence() }
            .filter { it.isFile && it.extension.lowercase() in patchExtensions }
            .distinctBy(File::getAbsolutePath)
            .sortedBy { it.relativeTo(dataDir).invariantSeparatorsPath }
            .toList()
        if (patches.isEmpty()) return identity

        val aggregate = MessageDigest.getInstance("SHA-256")
        for (file in patches) {
            val path = file.relativeTo(dataDir).invariantSeparatorsPath
            aggregate.update(path.toByteArray(StandardCharsets.UTF_8))
            aggregate.update(0.toByte())
            val content = MessageDigest.getInstance("SHA-256")
            file.inputStream().buffered().use { input ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    content.update(buffer, 0, read)
                }
            }
            aggregate.update(content.digest())
        }
        return "$identity:${aggregate.digest().joinToString("") { "%02x".format(it) }}"
    }
}
