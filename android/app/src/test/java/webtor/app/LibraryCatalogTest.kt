package webtor.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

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
}
