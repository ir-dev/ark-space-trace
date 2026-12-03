package ark.spacetrace.app.data

import android.content.res.AssetManager
import ark.spacetrace.learning.ContentBundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Lessons, glossary and sources, read from the APK's assets (the same files /content holds). */
class ContentRepository(private val assets: AssetManager) {
    private val mutex = Mutex()
    private var bundle: ContentBundle? = null

    suspend fun load(): ContentBundle = mutex.withLock {
        bundle ?: withContext(Dispatchers.IO) {
            ContentBundle.load(
                list = { folder -> assets.list(folder)?.toList() ?: emptyList() },
                read = { path -> assets.open(path).bufferedReader().use { it.readText() } },
            )
        }.also { bundle = it }
    }
}
