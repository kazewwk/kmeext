package io.github.kazewwk.kmeext.manager.api

import android.content.Context
import io.github.kazewwk.kmeext.manager.data.DefaultKmeextManager
import io.github.kazewwk.kmeext.manager.data.FinderCatalog

/**
 * Process-wide access to the manager data layer.
 *
 * The application registers the host adapters' finders once at startup with [registerFinders];
 * the UI and other components then only call [get] and never need to know which adapters exist.
 */
object KmeextManagerProvider {
    @Volatile private var instance: KmeextManager? = null
    @Volatile private var finders: FinderCatalog = FinderCatalog.Empty

    /**
     * Called from `Application.onCreate`, before any component asks for the manager. Later calls
     * after the manager exists are ignored (for example a test runner recreating the Application).
     */
    fun registerFinders(catalog: FinderCatalog) {
        if (instance == null) finders = catalog
    }

    /** [catalog] overrides the registered finders; intended for tests. */
    @JvmOverloads
    fun get(context: Context, catalog: FinderCatalog? = null): KmeextManager =
        instance ?: synchronized(this) {
            instance ?: DefaultKmeextManager(context.applicationContext, catalog ?: finders).also { instance = it }
        }
}
