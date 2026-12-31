package com.philippgitpush.kawa

import com.philippgitpush.kawa.data.FrameStorage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class FrameStorageTest {
    @get:Rule
    val temp = TemporaryFolder()

    @Test
    fun cleanupPreservesReferencedFramesAndProfileBoundaries() {
        val frames = FrameStorage(temp.root)
        val dir = temp.newFolder("frames")
        val first = frames.file(1, "a").apply { createNewFile() }
        assertEquals(dir.resolve("1_97.jpg"), first)
        val second = frames.file(10, "a").apply { createNewFile() }
        val orphan = frames.file(1, "b").apply { createNewFile() }
        val partial = dir.resolve("capture.tmp").apply { createNewFile() }
        frames.cleanup { setOf(first.absolutePath, second.absolutePath, partial.absolutePath) }
        assertTrue(first.exists())
        assertFalse(orphan.exists())
        assertFalse(partial.exists())
        frames.deleteProfile(1)
        assertFalse(first.exists())
        assertTrue(second.exists())
    }

    @Test
    fun failedReferenceScanDoesNotDeleteFrames() {
        temp.newFolder("frames")
        val frames = FrameStorage(temp.root)
        val frame = frames.file(1, "a").apply { createNewFile() }
        frames.cleanup { error("scan interrupted") }
        assertTrue(frame.exists())
    }
}
