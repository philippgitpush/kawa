package com.philippgitpush.kawa.data

import org.json.JSONObject

internal data class RepoRecord(
    val id: String,
    val name: String,
    val url: String,
    val version: String?,
    val updatedAt: String?,
    val json: String?,
    val sources: List<ConfigurableSource>,
    val error: String? = null,
    val fetchedAt: Long? = null,
) {
    fun status(): SourceRepoStatus = SourceRepoStatus(
        id = id,
        name = name,
        url = url,
        version = version,
        updatedAt = updatedAt,
        sources = sources.map { RepoSourceSummary(it.id, it.displayName, it.version, it.defaultKind) },
        error = error,
        fetchedAt = fetchedAt,
    )
}

internal fun parseRepositoryManifest(json: String, url: String): RepoRecord {
    return try {
        val root = JSONObject(json)
        val schema = root.optInt("schemaVersion", 1)
        if (schema != 1) {
            return RepoRecord(
                id = "url:$url",
                name = url,
                url = url,
                version = null,
                updatedAt = null,
                json = null,
                sources = emptyList(),
                error = t("repo.unsupported_version", schema),
            )
        }
        val repoId = root.optString("id", url)
        val repoName = root.optString("name", repoId)
        val version = root.optString("version", "").takeIf { it.isNotBlank() }
        val updatedAt = root.optString("updatedAt", "").takeIf { it.isNotBlank() }
        val parsed = ArrayList<ConfigurableSource>()
        val errors = ArrayList<String>()
        root.optJSONArray("sources")?.let { arr ->
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val sourceId = obj.optString("id", "?")
                runCatching { SourcePackageParser.parseSource(obj, repoId, url) }
                    .onSuccess { parsed.add(ConfigurableSource(it)) }
                    .onFailure {
                        errors.add(
                            "$sourceId: ${
                                it.message ?: t("repo.invalid_definition")
                            }"
                        )
                    }
            }
        }
        RepoRecord(
            id = repoId,
            name = repoName,
            url = url,
            version = version,
            updatedAt = updatedAt,
            json = json,
            sources = parsed,
            error = errors.takeIf { it.isNotEmpty() }?.joinToString("; "),
        )
    } catch (t: Throwable) {
        RepoRecord(
            id = "url:$url",
            name = url,
            url = url,
            version = null,
            updatedAt = null,
            json = null,
            sources = emptyList(),
            error = t.message ?: t("repo.read_failed"),
        )
    }
}
