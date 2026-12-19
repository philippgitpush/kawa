package com.philippgitpush.kawa.data

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.mutableStateOf
import com.philippgitpush.kawa.KawaApp
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URI
import java.net.URLEncoder

data class RepoSourceSummary(
    val id: String,
    val name: String,
    val version: String,
    val kind: MediaKind,
)

data class SourceRepoStatus(
    val id: String,
    val name: String,
    val url: String,
    val version: String?,
    val updatedAt: String?,
    val sources: List<RepoSourceSummary>,
    val error: String? = null,
    val fetchedAt: Long? = null,
)

private data class RepoRecord(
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

/**
 * Mihon-style source repository registry.
 *
 * Repositories are JSON manifests fetched by URL, cached on disk, and refreshed on startup
 * (best effort) and manually from the repository screen. Source ids are stable; a later
 * repository can override an earlier source with the same id.
 */
object SourceRepositories {
    private const val PREFS = "kawa_sources"
    private const val KEY_REPOS = "external_repos_v1"
    private const val KEY_FETCHED = "repo_fetched_at_v1"
    private const val CACHE_DIR = "repo_cache"

    private lateinit var appContext: Context
    private var prefs: SharedPreferences? = null
    private var loaded = false
    private val lock = Any()
    private val repos = ArrayList<RepoRecord>()

    @Volatile
    private var sourceSnapshot: List<Source> = emptyList()

    val revision = mutableStateOf(0)
    val repoState = mutableStateOf<List<SourceRepoStatus>>(emptyList())

    val all: List<Source>
        get() {
            ensureLoaded()
            return sourceSnapshot
        }

    val statuses: List<SourceRepoStatus>
        get() {
            ensureLoaded()
            return repoState.value
        }

    fun byId(id: String?): Source? {
        if (id.isNullOrBlank()) return null
        ensureLoaded()
        return sourceSnapshot.firstOrNull { it.id == id }
    }

    fun ensureLoaded() {
        if (loaded) return
        synchronized(lock) {
            if (loaded) return
            if (!::appContext.isInitialized) {
                appContext = KawaApp.instance.applicationContext
            }
            loadLocked()
            loaded = true
        }
    }

    fun load() {
        ensureLoaded()
    }

    private fun prefs(): SharedPreferences =
        prefs ?: appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).also { prefs = it }

    private fun loadLocked() {
        repos.clear()
        val fetchedTimes = readFetchedTimes()
        var fetchedDirty = false
        fun attachFetched(record: RepoRecord, fallback: Long? = null): RepoRecord {
            if (record.json == null) return record
            val stored = fetchedTimes[record.url]
            val ts = stored ?: fallback?.takeIf { it > 0L } ?: System.currentTimeMillis()
            if (stored == null) {
                fetchedTimes[record.url] = ts
                fetchedDirty = true
            }
            return record.copy(fetchedAt = ts)
        }

        for (url in readExternalUrls()) {
            val file = cacheFile(url)
            val cached = runCatching { file.takeIf { it.isFile }?.readText() }.getOrNull()
            if (cached != null) {
                repos.add(attachFetched(parseRepo(cached, url), file.lastModified()))
            } else {
                repos.add(
                    RepoRecord(
                        id = "url:$url",
                        name = url,
                        url = url,
                        version = null,
                        updatedAt = null,
                        json = null,
                        sources = emptyList(),
                        error = t("repo.not_loaded"),
                    )
                )
            }
        }
        if (fetchedDirty) writeFetchedTimes(fetchedTimes)
        rebuildLocked()
    }

    private fun readFetchedTimes(): MutableMap<String, Long> {
        val raw = runCatching { prefs().getString(KEY_FETCHED, null) }.getOrNull() ?: return HashMap()
        val out = HashMap<String, Long>()
        runCatching {
            val obj = JSONObject(raw)
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optLong(key, -1L)
                if (value > 0L) out[key] = value
            }
        }
        return out
    }

    private fun writeFetchedTimes(map: Map<String, Long>) {
        val obj = JSONObject()
        for ((key, value) in map) obj.put(key, value)
        runCatching { prefs().edit().putString(KEY_FETCHED, obj.toString()).apply() }
    }

    private fun storeFetchedTime(url: String, timestamp: Long) {
        val map = readFetchedTimes()
        map[url] = timestamp
        writeFetchedTimes(map)
    }

    private fun parseRepo(json: String, url: String): RepoRecord {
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

    private fun rebuildLocked() {
        val merged = LinkedHashMap<String, Source>()
        for (repo in repos) {
            for (source in repo.sources) {
                merged[source.id] = source
            }
        }
        sourceSnapshot = merged.values.toList()
        revision.value = revision.value + 1
        repoState.value = repos.map { it.status() }
    }

    private fun externalUrls(): List<String> = readExternalUrls()

    private fun readExternalUrls(): List<String> {
        val raw = runCatching { prefs().getString(KEY_REPOS, "[]") }.getOrNull() ?: "[]"
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optString(it).takeIf { v -> v.isNotBlank() } }
        }.getOrDefault(emptyList())
    }

    private fun writeExternalUrls(urls: List<String>) {
        val arr = JSONArray()
        for (u in urls) arr.put(u)
        runCatching { prefs().edit().putString(KEY_REPOS, arr.toString()).apply() }
    }

    private fun cacheDir(): File = File(appContext.filesDir, CACHE_DIR).apply { mkdirs() }

    private fun cacheFile(url: String): File {
        val name = Integer.toHexString(url.hashCode()) + ".json"
        return File(cacheDir(), name)
    }

    private fun writeCacheFile(url: String, json: String) {
        runCatching {
            val target = cacheFile(url)
            val temp = File(target.parentFile, target.name + ".tmp")
            temp.writeText(json)
            if (!temp.renameTo(target)) {
                target.writeText(json)
                temp.delete()
            }
        }
    }

    private fun readUrlText(url: String): String {
        return when {
            url.startsWith("http://") || url.startsWith("https://") -> {
                throw UnsupportedOperationException("async")
            }

            url.startsWith("file://") -> {
                val file = File(URI(url))
                if (!file.isFile) error(t("repo.file_not_found"))
                file.readText()
            }

            else -> error(
                t("repo.url_must_start_with_https_http_or_file")
            )
        }
    }

    private suspend fun fetchRepoJson(url: String): String {
        return when {
            url.startsWith("http://") || url.startsWith("https://") -> {
                val raw = Net.fetchRaw(url, headers = mapOf("Accept" to "application/json, */*;q=0.8"))
                if (raw.code !in 200..299) error("HTTP ${raw.code}")
                raw.html
            }

            url.startsWith("file://") -> readUrlText(url)
            else -> error(
                t("repo.url_must_start_with_https_http_or_file")
            )
        }
    }

    private fun normalizedUrl(url: String): String {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) return trimmed
        return if (!trimmed.contains("://") && !trimmed.startsWith("file:")) {
            "https://$trimmed"
        } else {
            trimmed
        }
    }

    private data class ResolvedRepo(val url: String, val json: String)

    private val manifestCandidates = listOf("manifest.json", "sources.json")

    private fun isDirectJsonUrl(url: String): Boolean {
        val path = runCatching { URI(url).path }.getOrNull().orEmpty()
        return path.endsWith(".json", ignoreCase = true)
    }

    private fun looksLikeManifest(json: String): Boolean = runCatching {
        val root = JSONObject(json)
        root.optInt("schemaVersion", 1) == 1 && root.optJSONArray("sources") != null
    }.getOrDefault(false)

    private fun githubParts(url: String): List<String>? {
        val uri = runCatching { URI(url) }.getOrNull() ?: return null
        val host = uri.host?.lowercase() ?: return null
        if (host != "github.com" && host != "www.github.com") return null
        val parts = uri.path.orEmpty().trim('/').split('/').filter { it.isNotBlank() }
        if (parts.size < 2) return null
        return parts.toMutableList().also { it[1] = it[1].removeSuffix(".git") }
    }

    private fun githubBlobToRawUrl(url: String): String? {
        val parts = githubParts(url) ?: return null
        if (parts.size < 5 || parts[2] != "blob") return null
        val owner = parts[0]
        val repo = parts[1]
        val branch = parts[3]
        val path = parts.drop(4).joinToString("/")
        return "https://raw.githubusercontent.com/$owner/$repo/$branch/$path"
    }

    private suspend fun githubDefaultBranch(owner: String, repo: String): String? {
        val raw = runCatching {
            Net.fetchRaw(
                "https://api.github.com/repos/$owner/$repo",
                headers = mapOf("Accept" to "application/vnd.github+json"),
            )
        }.getOrNull() ?: return null
        if (raw.code !in 200..299) return null
        return runCatching { JSONObject(raw.html).optString("default_branch") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private suspend fun probeManifest(baseUrl: String): ResolvedRepo? {
        val base = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        for (name in manifestCandidates) {
            val candidate = base + name
            val json = runCatching { fetchRepoJson(candidate) }.getOrNull() ?: continue
            if (looksLikeManifest(json)) return ResolvedRepo(candidate, json)
        }
        return null
    }

    private suspend fun findManifestInGitHubRepo(owner: String, repo: String, branch: String): ResolvedRepo? {
        val ref = runCatching { URLEncoder.encode(branch, "UTF-8") }.getOrNull() ?: branch
        val raw = runCatching {
            Net.fetchRaw(
                "https://api.github.com/repos/$owner/$repo/contents?ref=$ref",
                headers = mapOf("Accept" to "application/vnd.github+json"),
            )
        }.getOrNull() ?: return null
        if (raw.code !in 200..299) return null
        val entries = runCatching { JSONArray(raw.html) }.getOrNull() ?: return null
        val names = ArrayList<String>()
        for (i in 0 until entries.length()) {
            val entry = entries.optJSONObject(i) ?: continue
            if (entry.optString("type") != "file") continue
            val name = entry.optString("name")
            if (name.endsWith(".json", ignoreCase = true)) names.add(name)
        }
        val ordered = names.sortedWith(
            compareBy<String> { name ->
                val idx = manifestCandidates.indexOf(name.lowercase())
                if (idx >= 0) idx else manifestCandidates.size
            }.thenBy { it }
        )
        for (name in ordered) {
            val url = "https://raw.githubusercontent.com/$owner/$repo/$branch/$name"
            val json = runCatching { fetchRepoJson(url) }.getOrNull() ?: continue
            if (looksLikeManifest(json)) return ResolvedRepo(url, json)
        }
        return null
    }

    private suspend fun resolveRepository(url: String): ResolvedRepo {
        githubBlobToRawUrl(url)?.let { rawUrl ->
            val json = fetchRepoJson(rawUrl)
            return ResolvedRepo(rawUrl, json)
        }
        if (isDirectJsonUrl(url)) {
            val json = fetchRepoJson(url)
            return ResolvedRepo(url, json)
        }
        val parts = githubParts(url)
        if (parts != null) {
            val owner = parts[0]
            val repo = parts[1]
            val branch = githubDefaultBranch(owner, repo)
            val bases = LinkedHashSet<String>()
            if (branch != null) bases.add("https://raw.githubusercontent.com/$owner/$repo/$branch/")
            bases.add("https://raw.githubusercontent.com/$owner/$repo/main/")
            bases.add("https://raw.githubusercontent.com/$owner/$repo/master/")
            for (base in bases) {
                probeManifest(base)?.let { return it }
            }
            findManifestInGitHubRepo(owner, repo, branch ?: "main")?.let { return it }
        } else {
            val base = if (url.endsWith("/")) url else "$url/"
            probeManifest(base)?.let { return it }
        }
        error(
            t("repo.no_manifest", manifestCandidates.joinToString(" / "))
        )
    }

    suspend fun addRepository(rawUrl: String): Result<SourceRepoStatus> {
        ensureLoaded()
        val url = normalizedUrl(rawUrl)
        if (url.isBlank()) return Result.failure(IllegalArgumentException(t("repo.url_missing")))
        if (externalUrls().contains(url)) return refreshRepository(url)
        val resolved = runCatching { resolveRepository(url) }
            .getOrElse { return Result.failure(it) }
        val fetchedAt = System.currentTimeMillis()
        val record = parseRepo(resolved.json, resolved.url).copy(fetchedAt = fetchedAt)
        if (record.sources.isEmpty() && record.error != null) {
            return Result.failure(IllegalStateException(record.error))
        }
        synchronized(lock) {
            writeCacheFile(resolved.url, resolved.json)
            val urls = externalUrls().toMutableList()
            if (!urls.contains(resolved.url)) urls.add(resolved.url)
            writeExternalUrls(urls)
            repos.removeAll { it.url == resolved.url }
            repos.add(record)
            storeFetchedTime(resolved.url, fetchedAt)
            rebuildLocked()
        }
        return Result.success(record.status())
    }

    suspend fun refreshRepository(url: String): Result<SourceRepoStatus> {
        ensureLoaded()
        val normalized = normalizedUrl(url)
        val existing = synchronized(lock) { repos.firstOrNull { it.url == normalized } }
        val json = runCatching { fetchRepoJson(normalized) }.getOrElse { t ->
            synchronized(lock) {
                if (existing != null && existing.error == null) {
                    val idx = repos.indexOf(existing)
                    if (idx >= 0) {
                        repos[idx] =
                            existing.copy(error = t.message ?: t("repo.update_failed"))
                        repoState.value = repos.map { it.status() }
                    }
                }
            }
            return Result.failure(t)
        }
        val fetchedAt = System.currentTimeMillis()
        val record = parseRepo(json, normalized).copy(fetchedAt = fetchedAt)
        if (record.sources.isEmpty() && record.error != null) {
            return Result.failure(IllegalStateException(record.error))
        }
        synchronized(lock) {
            val idx = repos.indexOfFirst { it.url == normalized }
            if (idx >= 0) {
                repos[idx] = record
            } else {
                repos.add(record)
                val urls = externalUrls().toMutableList()
                if (!urls.contains(normalized)) urls.add(normalized)
                writeExternalUrls(urls)
            }
            writeCacheFile(normalized, json)
            storeFetchedTime(normalized, fetchedAt)
            rebuildLocked()
        }
        return Result.success(record.status())
    }

    fun removeRepository(url: String): Boolean {
        ensureLoaded()
        synchronized(lock) {
            val removed = repos.removeAll { it.url == url }
            if (!removed) return false
            writeExternalUrls(externalUrls().filterNot { it == url })
            runCatching { cacheFile(url).delete() }
            val fetched = readFetchedTimes()
            if (fetched.remove(url) != null) writeFetchedTimes(fetched)
            rebuildLocked()
            return true
        }
    }

    private fun versionParts(version: String): List<Int>? {
        val cleaned = version.trim().removePrefix("v").removePrefix("V")
        if (cleaned.isEmpty()) return null
        val parts = cleaned.split('.').map { it.toIntOrNull() ?: return null }
        return parts.takeIf { it.isNotEmpty() }
    }

    private fun isVersionNewer(current: String?, candidate: String?): Boolean {
        if (candidate.isNullOrBlank()) return false
        if (current.isNullOrBlank()) return true
        val a = versionParts(current)
        val b = versionParts(candidate)
        if (a != null && b != null) {
            val size = maxOf(a.size, b.size)
            for (i in 0 until size) {
                val av = a.getOrElse(i) { 0 }
                val bv = b.getOrElse(i) { 0 }
                if (bv != av) return bv > av
            }
            return false
        }
        return candidate != current
    }

    /**
     * Lazy background update check for configured repositories.
     *
     * Fetches every manifest and compares its version with the cached one. Newer manifests are
     * written to the cache for the next app launch instead of mutating the live source registry,
     * so an update can never interrupt navigation/playback or write Compose state from a worker
     * thread. All network/parse failures are ignored and keep the cached version.
     */
    suspend fun checkForUpdates() {
        ensureLoaded()
        val snapshot = synchronized(lock) {
            repos.map { it.url to it.version }
        }
        for ((url, version) in snapshot) {
            runCatching { checkRepositoryUpdate(url, version) }
        }
    }

    private suspend fun checkRepositoryUpdate(url: String, currentVersion: String?) {
        val json = fetchRepoJson(url)
        val candidate = parseRepo(json, url)
        if (candidate.sources.isEmpty() && candidate.error != null) return
        if (!isVersionNewer(currentVersion, candidate.version)) return
        val checkedAt = System.currentTimeMillis()
        synchronized(lock) {
            writeCacheFile(url, json)
            val fetched = readFetchedTimes()
            fetched[url] = checkedAt
            writeFetchedTimes(fetched)
        }
    }
}
