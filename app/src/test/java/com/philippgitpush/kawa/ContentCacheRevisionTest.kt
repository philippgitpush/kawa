package com.philippgitpush.kawa.data

import org.junit.Assert.*
import org.junit.Test

class ContentCacheRevisionTest {
    private val locked = LockedRepositorySource("1", "1", "2", MediaKind.MOVIE, "3")
    private val active = object : Source by locked {
        override val requiredUpdate: String? = null
    }

    @Test
    fun revisionsAreStableAndScopedToOriginVersionAndDefinition() {
        val revision = definitionRevision("0", "1", "2", "{}")
        assertEquals(revision, definitionRevision("0", "1", "2", "{}"))
        assertNotEquals(revision, definitionRevision("1", "1", "2", "{}"))
        assertNotEquals(revision, definitionRevision("0", "1", "3", "{}"))
        assertNotEquals(revision, definitionRevision("0", "1", "2", "{\"x\":1}"))
    }

    @Test
    fun everyContentKindSeparatesRevisionsAndSkipsUnavailableRows() {
        for (kind in listOf("details", "episodes-v4", "genres", "list")) {
            val key = ContentCache.key(kind, RevisionedSource(active, "a"), "b|c")
            assertNotNull(key)
            assertNotEquals(key, ContentCache.key(kind, RevisionedSource(active, "a|b"), "c"))
            assertNotEquals(key, ContentCache.key(kind, RevisionedSource(active, "b"), "b|c"))
            assertNull(ContentCache.key(kind, locked))
            assertNull(ContentCache.key(kind, null))
        }
    }
}
