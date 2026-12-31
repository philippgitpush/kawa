package com.philippgitpush.kawa.data

import org.junit.Assert.*
import org.junit.Test

class RepositorySafeguardsTest {
    private val row = LockedRepositorySource("1", "1", "2", MediaKind.SERIES, "2.10")
    private val record = RepoRecord("0", "0", "0", "2", null, null, listOf(row))

    @Test
    fun newerMinimumKeepsRowWithoutParsing() {
        val result = repositorySource("2.10", "2.9", { minimum ->
            assertEquals(row.requiredUpdate, minimum)
            row
        }) { error("Full parser must not run") }
        assertSame(row, result)
        assertEquals(MediaKind.SERIES, record.copy(sources = listOf(result)).status().sources.single().kind)
    }

    @Test
    fun supportedMinimumUsesParser() {
        for (minimum in listOf(null, "2.9", "2.10.0")) {
            assertSame(row, repositorySource(minimum, "2.10", { error("Unexpected lock") }) { row })
        }
    }

    @Test
    fun partialOrEmptyUpdateCannotReplaceExistingRows() {
        val partial = record.copy(error = "invalid")
        assertFalse(partial.canInstallOver(record))
        assertFalse(partial.canInstallOver(record.copy(error = "offline")))
        assertFalse(record.copy(sources = emptyList()).canInstallOver(record))
        assertTrue(partial.canInstallOver(null))
        assertTrue(record.canInstallOver(partial))
    }
}
