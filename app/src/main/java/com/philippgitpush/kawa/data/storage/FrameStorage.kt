package com.philippgitpush.kawa.data

import java.io.File

internal class FrameStorage(filesDir: File) {
    private val directory = File(filesDir, "frames")

    fun file(profileId: Long, key: String): File =
        File(directory, "${profileId}_${key.hashCode()}.jpg")

    fun clear() = directory.deleteRecursively()

    fun deleteProfile(id: Long) {
        directory.listFiles()?.forEach {
            if (it.isFile && it.name.startsWith("${id}_")) it.delete()
        }
    }

    fun cleanup(loadReferences: () -> Set<String>) {
        val candidates = directory.listFiles() ?: return
        // A failed or partial scan is not evidence that any frame is orphaned.
        val referenced = runCatching(loadReferences).getOrElse { return }
        for (file in candidates) {
            if (file.isFile && (file.name.endsWith(".tmp") || file.absolutePath !in referenced)) {
                runCatching { file.delete() }
            }
        }
    }
}
