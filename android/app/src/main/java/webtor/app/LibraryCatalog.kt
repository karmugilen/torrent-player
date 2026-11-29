package webtor.app

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Library entry list + disk snapshot module.
 *
 * Owns patch/upsert/remove and persist/load through [DownloadStorage].
 * Engine attach, restore, poll, and TransferDecision wiring stay in
 * [LibrarySession] until a later progressive peel.
 */
class LibraryCatalog(
    private val storage: DownloadStorage,
    private val io: CoroutineDispatcher,
) {
    private val persistenceMutex = Mutex()

    data class LoadResult(
        val entries: List<DownloadEntry>,
        val warning: String?,
    )

    suspend fun load(): LoadResult = withContext(io) {
        LoadResult(entries = storage.load(), warning = storage.loadWarning)
    }

    fun patched(
        library: List<DownloadEntry>,
        key: String,
        transform: (DownloadEntry) -> DownloadEntry,
    ): List<DownloadEntry> = Companion.patched(library, key, transform)

    fun upserted(library: List<DownloadEntry>, entry: DownloadEntry): List<DownloadEntry> =
        Companion.upserted(library, entry)

    fun removed(library: List<DownloadEntry>, keys: Set<String>): List<DownloadEntry> =
        Companion.removed(library, keys)

    fun find(library: List<DownloadEntry>, key: String): DownloadEntry? =
        Companion.find(library, key)

    companion object {
        fun patched(
            library: List<DownloadEntry>,
            key: String,
            transform: (DownloadEntry) -> DownloadEntry,
        ): List<DownloadEntry> = library.map { if (it.key == key) transform(it) else it }

        fun upserted(library: List<DownloadEntry>, entry: DownloadEntry): List<DownloadEntry> {
            val index = library.indexOfFirst { it.key == entry.key }
            if (index < 0) return library + entry
            return library.toMutableList().also { it[index] = entry }
        }

        fun removed(library: List<DownloadEntry>, keys: Set<String>): List<DownloadEntry> =
            library.filterNot { it.key in keys }

        fun find(library: List<DownloadEntry>, key: String): DownloadEntry? =
            library.find { it.key == key }
    }

    /**
     * @return null on success, or a user-facing warning when save fails.
     */
    suspend fun persist(snapshot: List<DownloadEntry>): String? = persistenceMutex.withLock {
        try {
            withContext(io) { storage.save(snapshot) }
            null
        } catch (t: Exception) {
            if (t is kotlinx.coroutines.CancellationException) throw t
            "Could not save download changes. Free some storage before closing the app."
        }
    }
}
