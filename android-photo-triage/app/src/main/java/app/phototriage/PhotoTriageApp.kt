package app.phototriage

import android.app.Application
import app.phototriage.data.AppDatabase
import app.phototriage.data.SettingsStore
import app.phototriage.locale.LanguageManager
import app.phototriage.media.MediaStoreAlbumWriter
import app.phototriage.media.MediaStoreSource
import app.phototriage.media.MediaStoreTrashRequester
import app.phototriage.media.ThumbnailFetcher
import app.phototriage.reminder.Notifications
import app.phototriage.reminder.ReminderScheduler
import app.phototriage.review.ReviewRepository
import coil.ImageLoader
import coil.ImageLoaderFactory

class PhotoTriageApp : Application(), ImageLoaderFactory {
    val settings by lazy { SettingsStore(this) }
    val database by lazy { AppDatabase.create(this) }
    val mediaSource by lazy { MediaStoreSource(contentResolver) }
    val trashRequester by lazy { MediaStoreTrashRequester(contentResolver) }
    val repository by lazy {
        ReviewRepository(mediaSource, database, MediaStoreAlbumWriter(contentResolver), packageName)
    }

    override fun onCreate() {
        super.onCreate()
        Notifications.ensureChannel(LanguageManager.localizedContext(this, settings))
        // Moves an existing reminder from the old background job to the alarm, and keeps it set.
        runCatching { ReminderScheduler.reschedule(this) }
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .components {
            add(ThumbnailFetcher.Factory())
            add(ThumbnailFetcher.Key())
        }
        .crossfade(true)
        .build()
}
