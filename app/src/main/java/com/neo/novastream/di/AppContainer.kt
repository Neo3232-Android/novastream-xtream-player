package com.neo.novastream.di

import android.app.Application
import com.neo.novastream.data.CastIndexDb
import com.neo.novastream.data.Store
import com.neo.novastream.ui.CatalogViewModel

/**
 * Manual dependency container (audit modularize/DI batch).
 *
 * One explicit construction site for the app's long-lived
 * collaborators instead of each ViewModel constructing its own.
 * Manual DI on purpose: no annotation processing, no runtime
 * reflection, no new dependency in the playback path, and every
 * provided type stays visible to R8. Add new app-scoped
 * collaborators here; screen-scoped state stays in its ViewModel.
 */
class AppContainer(application: Application) {
    val store: Store = Store(application)

    /** Heavy SQLite index: created only on first cast lookup. */
    val castDb: CastIndexDb by lazy { CastIndexDb(application) }

    fun catalogViewModel(): CatalogViewModel = CatalogViewModel()
}
