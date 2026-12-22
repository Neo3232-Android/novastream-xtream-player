package com.neo.novastream.di

import android.app.Application
import com.neo.novastream.data.CastIndexDb
import com.neo.novastream.data.CatalogRepository
import com.neo.novastream.data.DefaultCatalogRepository
import com.neo.novastream.data.DefaultDownloadsRepository
import com.neo.novastream.data.DefaultMetadataRepository
import com.neo.novastream.data.DefaultSyncRepository
import com.neo.novastream.data.DownloadsRepository
import com.neo.novastream.data.MetadataRepository
import com.neo.novastream.data.Store
import com.neo.novastream.data.SyncRepository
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
 *
 * v1.2.212: repository interfaces (catalog/metadata/downloads/
 * sync) are provided here, wrapping the existing Store and
 * singletons with no behaviour change.
 */
class AppContainer(application: Application) {
    val store: Store = Store(application)

    val catalogRepository: CatalogRepository =
        DefaultCatalogRepository(store)
    val metadataRepository: MetadataRepository =
        DefaultMetadataRepository(store)
    val downloadsRepository: DownloadsRepository =
        DefaultDownloadsRepository(store)
    val syncRepository: SyncRepository = DefaultSyncRepository(store)

    /** Heavy SQLite index: created only on first cast lookup. */
    val castDb: CastIndexDb by lazy { CastIndexDb(application) }

    fun catalogViewModel(): CatalogViewModel = CatalogViewModel()
}
