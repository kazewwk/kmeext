package io.github.kazewwk.velum.kmeer

/** Supplies unscaled ARGB pixels for the duration of the inspection. */
fun interface KmeerPngReader {
    fun read(bytes: ByteArray, inspect: ((x: Int, y: Int) -> Int) -> Boolean): Boolean
}
