package com.tinyasr.sample.data.model

import android.content.Context
import com.tinyasr.android.loadTinyAsrCatalog
import com.tinyasr.android.loadTinyTranslateCatalog
import kotlinx.coroutines.Dispatchers
import java.io.File

/**
 * Single construction point for the app-owned model repository (shared by the main screen
 * ViewModel and the voice keyboard service). Downloads/storage/bundled assets live in the app.
 */
object ModelRepositoryFactory {
    fun create(
        context: Context,
        modelDirectory: File? = null,
        updateManifestUrl: String? = DEFAULT_UPDATE_MANIFEST_URL,
        manifestFetcher: ManifestFetcher? = HttpManifestFetcher(),
    ): DefaultModelRepository {
        val app = context.applicationContext
        val catalog = loadTinyAsrCatalog()
        return DefaultModelRepository(
            catalog = catalog,
            modelDirectory = modelDirectory ?: File(app.filesDir, "models"),
            baseUrl = catalog.upstream.downloadBase,
            networkAllowed = true,
            downloader = Downloader(),
            assetOpener = { path -> app.assets.open(path) },
            spaceProvider = { it.usableSpace },
            ioDispatcher = Dispatchers.IO,
            translateCatalog = loadTinyTranslateCatalog(),
            manifestUrl = updateManifestUrl,
            manifestFetcher = manifestFetcher,
        )
    }
}
