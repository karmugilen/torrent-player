package webtor.app

import android.os.Build
import android.os.ParcelFileDescriptor
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import webtor.core.EngineClient
import webtor.core.EngineException
import webtor.core.TorrentStatus

/**
 * Library entry list + lifecycle locality module.
 *
 * Owns patch/upsert/remove, persist/load, poll/status merge, TransferDecision
 * reconcile, and restore preflight/orchestration. Event loop, Settings,
 * playback, and retry job scheduling stay in [LibrarySession].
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

    data class StatusApplyResult(
        val library: List<DownloadEntry>,
        val completed: DownloadEntry?,
    )

    sealed class RestorePreflight {
        data object Proceed : RestorePreflight()
        data class Fail(val message: String, val retryable: Boolean = false) : RestorePreflight()
    }

    /**
     * Session-owned concerns needed by restore/materialization orchestration.
     * Retry timers, UI flows, and the event loop stay outside the catalog.
     */
    interface RestoreSink {
        fun find(key: String): DownloadEntry?
        fun patch(key: String, transform: (DownloadEntry) -> DownloadEntry)
        suspend fun persist()
        fun shutdownInProgress(): Boolean
        fun isEngineReady(): Boolean
        suspend fun waitForEngine()
        fun clearRecentlyInvalidated(id: String)
        fun schedulePendingMaterialization(entry: DownloadEntry, torrent: TorrentStatus)
        fun syncService(force: Boolean = false)
        suspend fun waitReadyForRestore(id: String)
        suspend fun refreshAutoRamCache()
        fun directPlayMemoryBytes(): Long
        fun onTransientRestoreFailure(key: String, generation: Long)
        fun descriptorsFor(
            files: List<SavedFile>,
            pfds: List<ParcelFileDescriptor?>,
            selected: Set<Int>,
        ): List<Int?>
        suspend fun <R> withCommandLock(block: suspend () -> R): R
        fun refreshStorageStats()
    }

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

    fun storageReadiness(entry: DownloadEntry): StorageReadiness = Companion.storageReadiness(entry)

    fun asTransferInput(
        entry: DownloadEntry,
        engineReady: Boolean,
        networkAllowed: Boolean,
    ): TransferDecisionInput = Companion.asTransferInput(entry, engineReady, networkAllowed)

    fun withTransfersReconciled(
        library: List<DownloadEntry>,
        engineReady: Boolean,
        networkAllowed: Boolean,
    ): List<DownloadEntry> = Companion.withTransfersReconciled(library, engineReady, networkAllowed)

    fun withStatusApplied(
        library: List<DownloadEntry>,
        key: String,
        generation: Long,
        t: TorrentStatus,
        mapError: (String) -> String = { readableError(it) },
    ): StatusApplyResult = Companion.withStatusApplied(library, key, generation, t, mapError)

    fun shouldRestoreEntry(entry: DownloadEntry, seedingEnabled: Boolean): Boolean =
        Companion.shouldRestoreEntry(entry, seedingEnabled)

    fun restorePreflight(
        entry: DownloadEntry,
        commandGeneration: Long,
        shuttingDown: Boolean,
        engineReady: Boolean,
        freeBytes: Long,
        sdkInt: Int,
    ): RestorePreflight = Companion.restorePreflight(
        entry, commandGeneration, shuttingDown, engineReady, freeBytes, sdkInt,
    )

    fun failedRestorePatch(
        entry: DownloadEntry,
        commandGeneration: Long,
        message: String,
    ): DownloadEntry = Companion.failedRestorePatch(entry, commandGeneration, message)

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

        fun storageReadiness(entry: DownloadEntry): StorageReadiness = when {
            entry.error?.contains("folder access", ignoreCase = true) == true ||
                entry.error?.contains("file is unavailable", ignoreCase = true) == true ->
                StorageReadiness.ACCESS_REQUIRED
            entry.error?.contains("not enough storage", ignoreCase = true) == true ->
                StorageReadiness.FATAL_ERROR
            else -> StorageReadiness.READY
        }

        fun asTransferInput(
            entry: DownloadEntry,
            engineReady: Boolean,
            networkAllowed: Boolean,
        ): TransferDecisionInput = TransferDecisionInput(
            intent = when {
                entry.isDeleting -> TransferIntent.DELETED
                entry.paused -> TransferIntent.PAUSED
                else -> TransferIntent.RUN
            },
            engineReady = engineReady,
            metadataReady = entry.metadataReady,
            hasSelection = entry.selected.isNotEmpty(),
            storage = storageReadiness(entry),
            networkAllowed = networkAllowed,
            verificationActive = entry.checking,
        )

        fun withTransfersReconciled(
            library: List<DownloadEntry>,
            engineReady: Boolean,
            networkAllowed: Boolean,
        ): List<DownloadEntry> = library.map { entry ->
            val decision = decideTransfer(asTransferInput(entry, engineReady, networkAllowed))
            entry.copy(
                transferStage = decision.stage,
                transferReason = decision.visibleReason,
            )
        }

        fun entryAfterStatus(
            entry: DownloadEntry,
            t: TorrentStatus,
            mapError: (String) -> String = { readableError(it) },
        ): DownloadEntry {
            val files = entry.files.map { f ->
                val tf = t.files.find { it.index == f.index }
                // Keep the saved progress visible while rechecking. Only the
                // final verified result may correct it (e.g. after corruption).
                if (tf != null && !t.checking) {
                    f.copy(
                        progress = tf.progress,
                        verifiedBytes = tf.verifiedBytes.coerceIn(0L, f.length.coerceAtLeast(0L)),
                    )
                } else {
                    f
                }
            }
            val lifecycleState = when {
                t.error != null -> EntryLifecycleState.ERROR
                !entry.metadataReady -> if (t.paused) EntryLifecycleState.PAUSED else EntryLifecycleState.DOWNLOADING
                entry.selected.isEmpty() -> EntryLifecycleState.STOPPED
                !entry.directPlay && !t.checking &&
                    files.filter { it.index in entry.selected }.all { it.isVerifiedComplete } ->
                    EntryLifecycleState.COMPLETED
                t.paused -> EntryLifecycleState.PAUSED
                else -> EntryLifecycleState.DOWNLOADING
            }
            return entry.copy(
                files = files,
                status = t,
                paused = entry.paused,
                lifecycleState = lifecycleState,
                error = t.error?.let { mapError(it) },
                title = t.name?.takeIf { it.isNotBlank() } ?: entry.title,
            )
        }

        fun withStatusApplied(
            library: List<DownloadEntry>,
            key: String,
            generation: Long,
            t: TorrentStatus,
            mapError: (String) -> String = { readableError(it) },
        ): StatusApplyResult {
            val idx = library.indexOfFirst { it.key == key }
            if (idx < 0) return StatusApplyResult(library, null)
            val entry = library[idx]
            if (entry.generation != generation || entry.isDeleting) return StatusApplyResult(library, null)
            val next = entryAfterStatus(entry, t, mapError)
            val completed = if (shouldNotifyCompletion(entry, next)) {
                next.copy(completionAck = next.generation)
            } else {
                null
            }
            return StatusApplyResult(
                library = library.toMutableList().also { it[idx] = next },
                completed = completed,
            )
        }

        fun shouldRestoreEntry(entry: DownloadEntry, seedingEnabled: Boolean): Boolean =
            shouldRestoreAtStartup(entry) ||
                (seedingEnabled && entry.complete && !entry.directPlay && !entry.paused &&
                    !entry.isDeleting && entry.engineId == null)

        fun restorePreflight(
            entry: DownloadEntry,
            @Suppress("UNUSED_PARAMETER") commandGeneration: Long,
            shuttingDown: Boolean,
            engineReady: Boolean,
            freeBytes: Long,
            sdkInt: Int,
        ): RestorePreflight {
            if (shuttingDown) {
                return RestorePreflight.Fail("Transfers were stopped. Try Resume again.")
            }
            val validationError = restoreValidationError(entry)
            if (validationError != null) {
                return RestorePreflight.Fail(validationError)
            }
            val hasAnyUri = entry.files.any { it.uri != null }
            if (!entry.directPlay && !hasAnyUri && (entry.metadataReady || entry.files.isNotEmpty())) {
                if (sdkInt < 29) {
                    return RestorePreflight.Fail(
                        "Torrent Player needs Android 10 or newer to save into Downloads.",
                    )
                }
                val needed = entry.files.filter { it.index in entry.selected }.sumOf { it.length }
                if (needed > freeBytes) {
                    return RestorePreflight.Fail(
                        "Not enough storage. This download needs ${formatBytes(needed)}; ${formatBytes(freeBytes)} is available.",
                    )
                }
            }
            if (!engineReady) {
                return RestorePreflight.Fail(
                    "The download engine is not running. Close Torrent Player and open it again.",
                )
            }
            return RestorePreflight.Proceed
        }

        fun failedRestorePatch(
            entry: DownloadEntry,
            commandGeneration: Long,
            message: String,
        ): DownloadEntry {
            if (entry.generation != commandGeneration || entry.isDeleting) return entry
            return entry.copy(
                engineId = null,
                // Retain RUN intent so a bounded transient retry can recover.
                // The error state remains visible and is never presented as a
                // user pause.
                paused = false,
                status = null,
                lifecycleState = EntryLifecycleState.ERROR,
                error = message,
            )
        }

        fun isTransientRestoreFailure(error: Throwable): Boolean {
            if (error is CancellationException) return false
            val message = error.message.orEmpty().lowercase()
            return listOf(
                "not enough storage", "folder access", "file is unavailable",
                "no torrent metadata", "select at least one", "android 10",
            ).none { permanent -> permanent in message }
        }
    }

    /**
     * @return null on success, or a user-facing warning when save fails.
     */
    suspend fun persist(snapshot: List<DownloadEntry>): String? = persistenceMutex.withLock {
        try {
            withContext(io) { storage.save(snapshot) }
            null
        } catch (t: Exception) {
            if (t is CancellationException) throw t
            "Could not save download changes. Free some storage before closing the app."
        }
    }

    private fun applyFailedRestore(
        sink: RestoreSink,
        key: String,
        commandGeneration: Long,
        message: String,
        retryable: Boolean = false,
    ) {
        sink.patch(key) { failedRestorePatch(it, commandGeneration, message) }
        if (retryable) sink.onTransientRestoreFailure(key, commandGeneration)
    }

    suspend fun restoreEntry(
        entry: DownloadEntry,
        startPaused: Boolean,
        commandGeneration: Long? = null,
        client: EngineClient,
        sink: RestoreSink,
    ) {
        val current = sink.find(entry.key) ?: return
        if (current.isDeleting) return
        val expectedGen = commandGeneration ?: current.generation
        if (commandGeneration != null && current.generation != commandGeneration) return

        val hasAnyUri = current.files.any { it.uri != null }
        val needsStorageBudget = !current.directPlay && !hasAnyUri &&
            (current.metadataReady || current.files.isNotEmpty())
        val freeBytes = if (needsStorageBudget) withContext(io) { storage.freeBytes } else 0L

        when (
            val preflight = restorePreflight(
                current,
                expectedGen,
                sink.shutdownInProgress(),
                engineReady = true,
                freeBytes = freeBytes,
                sdkInt = Build.VERSION.SDK_INT,
            )
        ) {
            is RestorePreflight.Fail -> {
                applyFailedRestore(sink, current.key, expectedGen, preflight.message, preflight.retryable)
                return
            }
            RestorePreflight.Proceed -> Unit
        }

        if (!sink.isEngineReady()) sink.waitForEngine()
        if (!sink.isEngineReady()) {
            applyFailedRestore(
                sink,
                current.key,
                expectedGen,
                "The download engine is not running. Close Torrent Player and open it again.",
            )
            return
        }

        var addedId: String? = null
        var createdFiles: List<SavedFile>? = null
        var createdGroupUri: String? = null
        try {
            val added = withContext(io + NonCancellable) {
                client.addSavedDownload(current).also { addedId = it.id }
            }
            sink.clearRecentlyInvalidated(added.id)

            if (!current.metadataReady && current.files.isEmpty()) {
                // Metadata may require a peer and can take an arbitrary amount
                // of time. Keep the native magnet alive and let the event loop
                // materialize files when the metadata-ready bit changes.
                val latest = sink.find(current.key)
                if (latest == null || !restoreStillApplies(
                        latest.generation,
                        expectedGen,
                        latest.isDeleting,
                        sink.shutdownInProgress(),
                    )
                ) {
                    withContext(io + NonCancellable) { runCatching { client.remove(added.id, false) } }
                    return
                }
                // /add may return an existing paused record during Retry.
                withContext(io) {
                    if (startPaused) client.pause(added.id) else client.resume(added.id)
                }
                val status = runCatching { withContext(io) { client.torrent(added.id) } }.getOrNull()
                sink.patch(current.key) {
                    if (it.generation != expectedGen || it.isDeleting) it
                    else restoredPendingDiscovery(it, added.id, status, startPaused)
                }
                val restored = sink.find(current.key)
                if (!startPaused && restored?.engineId == added.id && status?.ready == true && status.files.isNotEmpty()) {
                    sink.schedulePendingMaterialization(restored, status)
                }
                sink.persist()
                sink.syncService(force = true)
                return
            }
            sink.waitReadyForRestore(added.id)

            val fetchedMetadata = if (current.metadata.isNotBlank()) current.metadata else {
                runCatching { withContext(io) { client.metadata(added.id) } }.getOrDefault("")
            }

            val effectiveFiles = if (!current.directPlay && !hasAnyUri) {
                val skeleton = current.copy(metadata = fetchedMetadata)
                val createdResult = withContext(io) { storage.createFiles(skeleton, storage.folder) }
                createdFiles = createdResult.files
                createdGroupUri = createdResult.groupUri
                createdResult.files
            } else {
                current.files
            }

            // Opening once both validates access and supplies configuration.
            val pfds = if (current.directPlay) {
                emptyList()
            } else {
                withContext(io) { storage.openFiles(effectiveFiles, current.selected) }
            }
            try {
                val descriptors = if (current.directPlay) {
                    List<Int?>(effectiveFiles.size) { null }
                } else {
                    sink.descriptorsFor(effectiveFiles, pfds, current.selected)
                }
                sink.refreshAutoRamCache()
                withContext(io) {
                    client.configure(
                        added.id,
                        descriptors,
                        current.selected,
                        if (current.directPlay) "stream" else "download",
                        sink.directPlayMemoryBytes(),
                    )
                }
            } catch (e: EngineException) {
                if (e.message?.contains("already configured", ignoreCase = true) != true) throw e
            } finally {
                pfds.forEach { runCatching { it?.close() } }
            }
            if (startPaused) {
                withContext(io) { client.pause(added.id) }
            } else {
                withContext(io) { client.resume(added.id) }
            }
            val latest = sink.find(current.key)
            if (latest == null) {
                createdFiles?.let { runCatching { withContext(io) { storage.deleteFiles(it) } } }
                withContext(io + NonCancellable) { client.remove(added.id, false) }
                return
            }
            if (!restoreStillApplies(latest.generation, expectedGen, latest.isDeleting, sink.shutdownInProgress())) {
                createdFiles?.let { runCatching { withContext(io) { storage.deleteFiles(it) } } }
                withContext(io + NonCancellable) { client.remove(added.id, false) }
                if (latest.isDeleting || latest.generation != expectedGen) return
                applyFailedRestore(sink, current.key, expectedGen, "Transfers were stopped. Try Resume again.")
                return
            }
            val status = runCatching { withContext(io) { client.torrent(added.id) } }.getOrNull()
            sink.patch(current.key) {
                if (it.generation != expectedGen || it.isDeleting) it
                else it.copy(
                    engineId = added.id,
                    files = effectiveFiles,
                    downloadGroupUri = createdGroupUri ?: it.downloadGroupUri,
                    status = status ?: it.status,
                    metadata = if (it.metadata.isNotBlank()) it.metadata else fetchedMetadata,
                    paused = startPaused,
                    error = null,
                    lifecycleState = when {
                        current.selected.isEmpty() -> EntryLifecycleState.STOPPED
                        startPaused -> EntryLifecycleState.PAUSED
                        else -> EntryLifecycleState.DOWNLOADING
                    },
                )
            }
        } catch (t: Throwable) {
            createdFiles?.let { runCatching { withContext(io) { storage.deleteFiles(it) } } }
            addedId?.let { id -> withContext(io + NonCancellable) { runCatching { client.remove(id, false) } } }
            if (t is CancellationException) {
                applyFailedRestore(sink, current.key, expectedGen, "Could not resume this download.")
                throw t
            }
            applyFailedRestore(
                sink,
                current.key,
                expectedGen,
                readableError(t),
                retryable = isTransientRestoreFailure(t),
            )
        }
    }

    suspend fun materializePending(
        entry: DownloadEntry,
        torrent: TorrentStatus,
        client: EngineClient,
        sink: RestoreSink,
    ) {
        var created: List<SavedFile>? = null
        var createdGroupUri: String? = null
        try {
            val live = sink.find(entry.key) ?: return
            if (live.engineId != entry.engineId || live.metadataReady || live.isDeleting || live.paused) return
            val selected = if (live.autoSelect) defaultVideoSelection(torrent.files) else live.selected
            if (selected.isEmpty()) throw IllegalStateException("The torrent contains no downloadable files.")
            val metadata = withContext(io) { runCatching { client.metadata(entry.engineId!!) }.getOrDefault("") }
            val skeleton = live.copy(
                metadata = metadata,
                metadataReady = true,
                files = torrent.files.map {
                    SavedFile(
                        it.index, it.name, it.path, it.length,
                        progress = it.progress,
                        verifiedBytes = it.verifiedBytes.coerceIn(0L, it.length.coerceAtLeast(0L)),
                    )
                },
                selected = selected,
            )
            val free = withContext(io) { storage.freeBytes }
            val needed = selected.sumOf { index -> skeleton.files.first { it.index == index }.length }
            check(needed <= free) {
                "Not enough storage. This download needs ${formatBytes(needed)}; ${formatBytes(free)} is available."
            }
            val createdResult = withContext(io) { storage.createFiles(skeleton, storage.folder) }
            created = createdResult.files
            createdGroupUri = createdResult.groupUri
            val pfds = withContext(io) { storage.openFiles(created!!, selected) }
            var accepted = false
            try {
                val descriptors = sink.descriptorsFor(created!!, pfds, selected)
                sink.withCommandLock {
                    val beforeConfigure = sink.find(entry.key)
                    if (beforeConfigure != null && restoreStillApplies(
                            beforeConfigure.generation,
                            entry.generation,
                            beforeConfigure.isDeleting,
                            sink.shutdownInProgress(),
                        )
                    ) {
                        // Pause/delete commands take this same mutex. The
                        // generation check and native configure are thus a
                        // single serialized state transition.
                        withContext(io) { client.configure(entry.engineId!!, descriptors, selected) }
                        val latest = sink.find(entry.key)
                        if (latest != null && restoreStillApplies(
                                latest.generation,
                                entry.generation,
                                latest.isDeleting,
                                sink.shutdownInProgress(),
                            )
                        ) {
                            if (latest.paused) withContext(io) { client.pause(entry.engineId!!) }
                            else withContext(io) { client.resume(entry.engineId!!) }
                            sink.patch(entry.key) {
                                if (it.generation != entry.generation || it.isDeleting) it
                                else it.copy(
                                    metadata = metadata,
                                    metadataReady = true,
                                    files = created!!,
                                    downloadGroupUri = createdGroupUri,
                                    selected = selected,
                                    error = null,
                                    lifecycleState = if (it.paused) {
                                        EntryLifecycleState.PAUSED
                                    } else {
                                        EntryLifecycleState.DOWNLOADING
                                    },
                                )
                            }
                            accepted = true
                        }
                    }
                }
            } finally {
                pfds.forEach { runCatching { it?.close() } }
            }
            if (!accepted) {
                withContext(io + NonCancellable) { runCatching { client.remove(entry.engineId!!, false) } }
                withContext(io) { storage.deleteFiles(created!!) }
                created = null
                val latest = sink.find(entry.key)
                if (latest?.let { it.engineId == entry.engineId && it.paused } == true) {
                    sink.patch(entry.key) {
                        if (it.engineId == entry.engineId && it.paused) {
                            it.copy(engineId = null, status = null, lifecycleState = EntryLifecycleState.PAUSED)
                        } else {
                            it
                        }
                    }
                }
                return
            }
            created = null
            sink.persist()
            sink.refreshStorageStats()
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            created?.let { runCatching { withContext(io) { storage.deleteFiles(it) } } }
            sink.patch(entry.key) {
                if (it.engineId != entry.engineId || it.isDeleting) it else it.copy(error = readableError(t))
            }
        }
    }
}
