package io.github.kazewwk.velum.manager.api

import android.content.Context
import io.github.kazewwk.velum.manager.data.DefaultVelumManager
import io.github.kazewwk.velum.manager.data.FinderCatalog

/** Process-wide access to the manager data layer. */
object VelumManagerProvider {
    @Volatile private var instance: VelumManager? = null

    @JvmOverloads
    fun get(context: Context, catalog: FinderCatalog = FinderCatalog.Empty): VelumManager =
        instance ?: synchronized(this) {
            instance ?: DefaultVelumManager(context.applicationContext, catalog).also { instance = it }
        }
}
