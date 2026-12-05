package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import webtor.core.TorrentFile
import webtor.core.TorrentStatus

class LibraryCatalogTest {
    private fun entry(key: String, title: String = key) = DownloadEntry(
        key = key,
        title = title,
        source = "magnet:?xt=urn:btih:$key",
        metadata = "",
        engineId = null,
        destination = "/tmp",
        files = emptyList(),
        selected = emptySet(),
    )

    private fun file(
        index: Int,
        length: Long,
        progress: Double = 0.0,
        verified: Long = 0L,
        uri: String? = null,
    ) = SavedFile(
        index = index,
        name = "f$index",
        path = "f$index",
        length = length,
        progress = progress,
        verifiedBytes = verified,
        uri = uri,
    )

    private fun status(
        id: String = "e1",
        paused: Boolean = false,
        checking: Boolean = false,
        error: String? = null,
        name: String? = null,
        files: List<TorrentFile> = emptyList(),
    ) = TorrentStatus(
        id = id,
        infoHash = null,
        name = name,
        magnetURI = null,
        ready = true,
        done = false,
        paused = paused,
        progress = 0.0,
        downloadSpeed = 0L,
        uploadSpeed = 0L,
        numPeers = 0,
        length = 0L,
        downloaded = 0L,
        uploaded = 0L,
        files = files,
        error = error,
        checking = checking,
    )

    private fun torrentFile(
        index: Int,
        length: Long,
        progress: Double,
        verified: Long,
    ) = TorrentFile(
        index = index,
        name = "f$index",
        path = "f$index",
        length = length,
        progress = progress,
        type = "video",
        verifiedBytes = verified,
    )

    @Test
    fun patchedReplacesOnlyMatchingKey() {
        val library = listOf(entry("a", "A"), entry("b", "B"))
        val out = LibraryCatalog.patched(library, "a") { it.copy(title = "AA") }
        assertEquals("AA", out[0].title)
        assertEquals("B", out[1].title)
    }

    @Test
    fun upsertedInsertsOrReplaces() {
        val first = LibraryCatalog.upserted(emptyList(), entry("a"))
        assertEquals(1, first.size)
        val second = LibraryCatalog.upserted(first, entry("a", "renamed"))
        assertEquals(1, second.size)
        assertEquals("renamed", second[0].title)
        val third = LibraryCatalog.upserted(second, entry("b"))
        assertEquals(2, third.size)
    }

    @Test
    fun removedDropsKeys() {
        val library = listOf(entry("a"), entry("b"), entry("c"))
        val out = LibraryCatalog.removed(library, setOf("a", "c"))
        assertEquals(listOf("b"), out.map { it.key })
        assertNull(LibraryCatalog.find(out, "a"))
    }

    @Test
    fun entryAfterStatusMergesProgressWhenNotChecking() {
        val before = entry("k").copy(
            metadata = "meta",
            metadataReady = true,
            files = listOf(file(0, 100, progress = 0.2, verified = 10)),
            selected = setOf(0),
            engineId = "e1",
        )
        val next = LibraryCatalog.entryAfterStatus(
            before,
            status(
                files = listOf(torrentFile(0, 100, progress = 0.8, verified = 80)),
            ),
        )
        assertEquals(0.8, next.files[0].progress, 0.0)
        assertEquals(80L, next.files[0].verifiedBytes)
        assertEquals(EntryLifecycleState.DOWNLOADING, next.lifecycleState)
    }

    @Test
    fun entryAfterStatusCheckingPreservesProgress() {
        val before = entry("k").copy(
            metadata = "meta",
            metadataReady = true,
            files = listOf(file(0, 100, progress = 0.9, verified = 90)),
            selected = setOf(0),
            engineId = "e1",
        )
        val next = LibraryCatalog.entryAfterStatus(
            before,
            status(
                checking = true,
                files = listOf(torrentFile(0, 100, progress = 0.1, verified = 5)),
            ),
        )
        assertEquals(0.9, next.files[0].progress, 0.0)
        assertEquals(90L, next.files[0].verifiedBytes)
        assertEquals(EntryLifecycleState.DOWNLOADING, next.lifecycleState)
    }

    @Test
    fun entryAfterStatusLifecycleCompletedPausedError() {
        val base = entry("k").copy(
            metadata = "meta",
            metadataReady = true,
            files = listOf(file(0, 100, progress = 1.0, verified = 100)),
            selected = setOf(0),
            engineId = "e1",
        )
        val completed = LibraryCatalog.entryAfterStatus(
            base,
            status(files = listOf(torrentFile(0, 100, progress = 1.0, verified = 100))),
        )
        assertEquals(EntryLifecycleState.COMPLETED, completed.lifecycleState)

        val paused = LibraryCatalog.entryAfterStatus(
            base.copy(files = listOf(file(0, 100, progress = 0.4, verified = 20))),
            status(
                paused = true,
                files = listOf(torrentFile(0, 100, progress = 0.4, verified = 20)),
            ),
        )
        assertEquals(EntryLifecycleState.PAUSED, paused.lifecycleState)

        val errored = LibraryCatalog.entryAfterStatus(
            base,
            status(error = "disk full"),
            mapError = { "mapped:$it" },
        )
        assertEquals(EntryLifecycleState.ERROR, errored.lifecycleState)
        assertEquals("mapped:disk full", errored.error)
    }

    @Test
    fun withStatusAppliedIgnoresStaleGenerationAndMarksCompletion() {
        val live = entry("k").copy(
            generation = 3L,
            metadata = "meta",
            metadataReady = true,
            files = listOf(file(0, 100, progress = 0.5, verified = 40)),
            selected = setOf(0),
            engineId = "e1",
            completionAck = 0L,
        )
        val library = listOf(live)
        val stale = LibraryCatalog.withStatusApplied(
            library,
            key = "k",
            generation = 2L,
            t = status(files = listOf(torrentFile(0, 100, progress = 1.0, verified = 100))),
        )
        assertTrue(stale.library === library)
        assertNull(stale.completed)

        val applied = LibraryCatalog.withStatusApplied(
            library,
            key = "k",
            generation = 3L,
            t = status(files = listOf(torrentFile(0, 100, progress = 1.0, verified = 100))),
        )
        assertEquals(EntryLifecycleState.COMPLETED, applied.library[0].lifecycleState)
        assertEquals(3L, applied.completed?.completionAck)
        assertEquals(3L, applied.completed?.generation)
    }

    @Test
    fun withTransfersReconciledWritesStageAndReason() {
        val downloading = entry("a").copy(
            engineId = "e1",
            metadata = "meta",
            metadataReady = true,
            selected = setOf(0),
            files = listOf(file(0, 10, uri = "content://x")),
        )
        val paused = downloading.copy(key = "b", paused = true)
        val out = LibraryCatalog.withTransfersReconciled(
            listOf(downloading, paused),
            engineReady = true,
            networkAllowed = true,
        )
        assertEquals(TransferStage.DOWNLOADING, out[0].transferStage)
        assertEquals("Downloading", out[0].transferReason)
        assertEquals(TransferStage.PAUSED, out[1].transferStage)
        assertEquals("Paused", out[1].transferReason)
    }

    @Test
    fun shouldRestoreEntryIncludesStartupAndSeedingComplete() {
        val pending = entry("p").copy(
            metadataReady = false,
            files = emptyList(),
            lifecycleState = EntryLifecycleState.PREPARING,
        )
        assertTrue(LibraryCatalog.shouldRestoreEntry(pending, seedingEnabled = false))

        val complete = entry("c").copy(
            metadata = "meta",
            metadataReady = true,
            selected = setOf(0),
            files = listOf(file(0, 100, progress = 1.0, verified = 100, uri = "content://done")),
            engineId = null,
            paused = false,
        )
        assertTrue(complete.complete)
        assertFalse(LibraryCatalog.shouldRestoreEntry(complete, seedingEnabled = false))
        assertTrue(LibraryCatalog.shouldRestoreEntry(complete, seedingEnabled = true))
        assertFalse(
            LibraryCatalog.shouldRestoreEntry(
                complete.copy(paused = true),
                seedingEnabled = true,
            ),
        )
    }

    @Test
    fun restorePreflightFailures() {
        val ready = entry("k").copy(
            metadata = "meta",
            metadataReady = true,
            selected = setOf(0),
            files = listOf(file(0, 100)),
            generation = 1L,
        )
        val shutdown = LibraryCatalog.restorePreflight(
            ready, 1L, shuttingDown = true, engineReady = true, freeBytes = 1_000L, sdkInt = 29,
        ) as LibraryCatalog.RestorePreflight.Fail
        assertEquals("Transfers were stopped. Try Resume again.", shutdown.message)

        val validation = LibraryCatalog.restorePreflight(
            ready.copy(selected = emptySet()),
            1L, shuttingDown = false, engineReady = true, freeBytes = 1_000L, sdkInt = 29,
        ) as LibraryCatalog.RestorePreflight.Fail
        assertEquals("Select at least one file to download.", validation.message)

        val android10 = LibraryCatalog.restorePreflight(
            ready, 1L, shuttingDown = false, engineReady = true, freeBytes = 1_000L, sdkInt = 28,
        ) as LibraryCatalog.RestorePreflight.Fail
        assertTrue(android10.message.contains("Android 10"))

        val storage = LibraryCatalog.restorePreflight(
            ready, 1L, shuttingDown = false, engineReady = true, freeBytes = 10L, sdkInt = 29,
        ) as LibraryCatalog.RestorePreflight.Fail
        assertTrue(storage.message.contains("Not enough storage"))

        val engine = LibraryCatalog.restorePreflight(
            ready, 1L, shuttingDown = false, engineReady = false, freeBytes = 1_000L, sdkInt = 29,
        ) as LibraryCatalog.RestorePreflight.Fail
        assertTrue(engine.message.contains("download engine is not running"))

        assertEquals(
            LibraryCatalog.RestorePreflight.Proceed,
            LibraryCatalog.restorePreflight(
                ready, 1L, shuttingDown = false, engineReady = true, freeBytes = 1_000L, sdkInt = 29,
            ),
        )
    }

    @Test
    fun failedRestorePatchClearsEngineAndKeepsRunIntent() {
        val live = entry("k").copy(
            generation = 4L,
            engineId = "e1",
            paused = true,
            status = status(),
            lifecycleState = EntryLifecycleState.PAUSED,
        )
        val failed = LibraryCatalog.failedRestorePatch(live, 4L, "boom")
        assertNull(failed.engineId)
        assertFalse(failed.paused)
        assertNull(failed.status)
        assertEquals(EntryLifecycleState.ERROR, failed.lifecycleState)
        assertEquals("boom", failed.error)

        val stale = LibraryCatalog.failedRestorePatch(live, 3L, "boom")
        assertEquals(live, stale)
        val deleting = LibraryCatalog.failedRestorePatch(live.copy(isDeleting = true), 4L, "boom")
        assertTrue(deleting.isDeleting)
        assertEquals("e1", deleting.engineId)
    }
}
