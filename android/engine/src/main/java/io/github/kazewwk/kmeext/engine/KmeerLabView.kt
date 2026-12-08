package io.github.kazewwk.kmeext.engine

import io.github.kazewwk.kmeext.theme.KmeerLab

/** Reads the host's published overrides for the current snapshot. */
class KmeerLabView internal constructor(val overrides: KmeerLab) {
    val topScale: Int get() = overrides.topScale ?: KmeerLab.DEFAULT_TOP_SCALE

    /** Accepts values from the active theme for the fields that an adapter reads. */
    fun resolve(theme: KmeerLab = KmeerLab()): KmeerLab = overrides.withDefaults(theme).copy(rotation = null)

    companion object {
        internal val DEFAULT = KmeerLabView(KmeerLab())
    }
}
