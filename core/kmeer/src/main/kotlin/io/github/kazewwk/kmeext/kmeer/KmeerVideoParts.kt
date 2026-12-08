package io.github.kazewwk.kmeext.kmeer

/** The builder's native video slice size, and the reader's minimum non-empty binary length. */
object KmeerVideoParts {
    private const val PART_BYTES = 5_200_000
    private const val MIN_PART_BYTES = 21

    fun lengths(size: Long): List<Int> {
        checkFormat(size in MIN_PART_BYTES.toLong()..MAX_ASSET.toLong()) {
            "Kmeext 的视频须为 21 字节至 64 MiB，Kmeer 构建器允许到 160 MiB"
        }
        val count = count(size)
        val last = (size % PART_BYTES).toInt()
        val shift = if (count > 1 && last in 1 until MIN_PART_BYTES) MIN_PART_BYTES - last else 0
        return List(count) { index ->
            when (index) {
                count - 1 -> (size - (count - 1L) * PART_BYTES).toInt() + shift
                count - 2 -> PART_BYTES - shift
                else -> PART_BYTES
            }
        }
    }

    internal fun count(size: Long): Int = ((size + PART_BYTES - 1) / PART_BYTES).toInt()
}
