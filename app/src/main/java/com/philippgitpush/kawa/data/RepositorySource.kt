package com.philippgitpush.kawa.data

import java.security.MessageDigest

internal class LockedRepositorySource(
    override val id: String,
    override val displayName: String,
    override val version: String,
    override val defaultKind: MediaKind,
    override val requiredUpdate: String,
    override val language: String? = null,
    override val baseUrl: String = "",
) : Source {
    private fun unavailable(): Nothing = throw SourceException("minAppVersion: $requiredUpdate")
    override suspend fun home(): Nothing = unavailable()
    override suspend fun search(query: String, page: Int, year: Int?): Nothing = unavailable()
    override suspend fun genres(): Nothing = unavailable()
    override suspend fun genre(id: String, page: Int, year: Int?): Nothing = unavailable()
    override suspend fun details(item: MediaSummary): Nothing = unavailable()
    override suspend fun episodes(seasonId: String): Nothing = unavailable()
    override suspend fun servers(media: MediaSummary, episodeId: String?): Nothing = unavailable()
    override suspend fun resolveServer(media: MediaSummary, server: StreamServer): Nothing = unavailable()
}

internal fun repositorySource(
    minimum: String?,
    current: String,
    locked: (String) -> Source,
    parse: () -> Source,
): Source = if (minimum != null && AppUpdater.isNewerVersion(minimum, current)) locked(minimum) else parse()

internal class RevisionedSource(source: Source, override val contentRevision: String) : Source by source

internal fun definitionRevision(url: String, repoId: String, version: String?, definition: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    for (field in listOf(url, repoId, version.orEmpty(), definition)) {
        digest.update("${field.length}:".toByteArray())
        digest.update(field.toByteArray())
    }
    return java.math.BigInteger(1, digest.digest()).toString(16).padStart(64, '0')
}
