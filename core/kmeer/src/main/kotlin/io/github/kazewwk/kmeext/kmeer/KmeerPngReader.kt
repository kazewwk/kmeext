package io.github.kazewwk.kmeext.kmeer

/** Supplies unscaled ARGB pixels for the duration of the inspection. */
fun interface KmeerPngReader {
    /** A bounded sample of a still image for the default dark palette and wallpaper mask. */
    fun sample(bytes: ByteArray): KmeerImageSample? = null

    fun read(bytes: ByteArray, inspect: ((x: Int, y: Int) -> Int) -> Boolean): Boolean
}
