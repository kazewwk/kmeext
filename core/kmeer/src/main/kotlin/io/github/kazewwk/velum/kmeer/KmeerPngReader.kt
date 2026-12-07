package io.github.kazewwk.velum.kmeer

/** Supplies unscaled ARGB pixels for the duration of the inspection. */
fun interface KmeerPngReader {
    /** A bounded sample of a still image, used only for the page's default dark mask. */
    fun luminance(bytes: ByteArray): Double? = null

    fun read(bytes: ByteArray, inspect: ((x: Int, y: Int) -> Int) -> Boolean): Boolean
}
