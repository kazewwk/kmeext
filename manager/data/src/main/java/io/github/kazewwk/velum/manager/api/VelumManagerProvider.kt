package io.github.kazewwk.velum.manager.api

import android.content.Context
import io.github.kazewwk.velum.manager.fake.FakeVelumManager

/**
 * Process-wide access to the manager data layer.
 *
 * Until the real implementation lands this returns the in-memory demo manager, so the UI can be
 * developed and reviewed on its own. The data layer replaces [create] with its implementation.
 */
object VelumManagerProvider {
    @Volatile private var instance: VelumManager? = null

    fun get(context: Context): VelumManager =
        instance ?: synchronized(this) { instance ?: create(context.applicationContext).also { instance = it } }

    @Suppress("UNUSED_PARAMETER")
    private fun create(context: Context): VelumManager = io.github.kazewwk.velum.manager.data.DefaultVelumManager(context)
}
