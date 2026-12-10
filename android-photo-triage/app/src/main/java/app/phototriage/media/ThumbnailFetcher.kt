package app.phototriage.media

import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import coil.ImageLoader
import coil.decode.DataSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.key.Keyer
import coil.request.Options
import coil.size.Dimension
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Grid model: loads the small MediaStore thumbnail instead of decoding the full photo. */
data class Thumb(val uri: Uri)

class ThumbnailFetcher(private val data: Thumb, private val options: Options) : Fetcher {
    override suspend fun fetch(): FetchResult = withContext(Dispatchers.IO) {
        fun px(d: Dimension) = (d as? Dimension.Pixels)?.px ?: 256
        val w = px(options.size.width).coerceIn(64, 512)
        val h = px(options.size.height).coerceIn(64, 512)
        val bmp = options.context.contentResolver.loadThumbnail(data.uri, android.util.Size(w, h), null)
        DrawableResult(BitmapDrawable(options.context.resources, bmp), isSampled = true, dataSource = DataSource.DISK)
    }

    class Factory : Fetcher.Factory<Thumb> {
        override fun create(data: Thumb, options: Options, imageLoader: ImageLoader) = ThumbnailFetcher(data, options)
    }

    class Key : Keyer<Thumb> {
        override fun key(data: Thumb, options: Options) = "thumb:${data.uri}"
    }
}
