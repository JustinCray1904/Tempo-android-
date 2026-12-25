package com.example.data.artwork

import android.content.Context
import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.example.data.cache.TempoAssetCache
import okio.Buffer

/**
 * On-demand Coil fetcher for encrypted local .tempo album artwork:
 * Resolves URIs of the form `tempo://artwork/{contentHash}` without
 * loading every cover's ByteArray into long-lived application RAM.
 */
class TempoCoverFetcher(
    private val data: Uri,
    private val options: Options,
    private val coverBytesProvider: (String) -> ByteArray?
) : Fetcher {

    constructor(
        data: Uri,
        assetCache: TempoAssetCache,
        options: Options
    ) : this(data, options, assetCache::readCoverBytes)

    override suspend fun fetch(): FetchResult? {
        val hash = data.path?.trim('/')?.takeIf { it.isNotEmpty() } ?: return null
        val bytes = coverBytesProvider(hash) ?: return null
        val buffer = Buffer().write(bytes)
        return SourceResult(
            source = ImageSource(buffer, options.context),
            mimeType = "image/jpeg",
            dataSource = DataSource.DISK
        )
    }

    class Factory(private val context: Context) : Fetcher.Factory<Uri> {
        private val assetCache = TempoAssetCache(context)

        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            if (data.scheme == "tempo" && (data.authority == "artwork" || data.authority == "cover")) {
                return TempoCoverFetcher(data, assetCache, options)
            }
            return null
        }
    }
}
