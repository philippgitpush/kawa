package com.philippgitpush.kawa.data

interface Source {
    val id: String
    val displayName: String
    val defaultKind: MediaKind
    val baseUrl: String
    val version: String get() = "1.0.0"
    val contentRevision: String get() = version
    val requiredUpdate: String? get() = null
    val language: String? get() = null
    val colorInt: Int? get() = null
    val icon: String? get() = null
    val darkText: Boolean get() = true
    val capabilities: SourceCapabilities get() = SourceCapabilities()
    val imagePolicy: ImagePolicyConfig get() = ImagePolicyConfig.EMPTY
    val supportsSearchYearFilter: Boolean get() = false
    val supportsGenreYearFilter: Boolean get() = false

    suspend fun home(): HomeFeed
    suspend fun search(query: String, page: Int = 1, year: Int? = null): MediaPage
    suspend fun genres(): List<GenreRef>
    suspend fun genre(id: String, page: Int = 1, year: Int? = null): MediaPage
    suspend fun details(item: MediaSummary): MediaDetails
    fun isExtrasSeason(seasonId: String, label: String? = null): Boolean = false
    suspend fun episodes(seasonId: String): List<EpisodeItem>
    suspend fun servers(media: MediaSummary, episodeId: String?): List<StreamServer>
    suspend fun resolveServer(media: MediaSummary, server: StreamServer): ResolvedStream
}

class SourceException(message: String, cause: Throwable? = null) : Exception(message, cause)

/** Raised when a host requires a human-verifiable challenge that cannot be solved automatically. */
class CaptchaRequiredException(
    val challengeUrl: String,
    val refererUrl: String? = null,
    val provider: String = t("source.provider"),
    message: String = t("captcha.verification_required"),
    val scrollToSelector: String? = null,
) : Exception(message)

object Sources {
    val all: List<Source>
        get() = SourceRepositories.all

    val revision: Int
        get() = SourceRepositories.revision.value

    fun byId(id: String?): Source? = SourceRepositories.byId(id)?.takeIf { it.requiredUpdate == null }

    /** Sources the user has enabled in Settings. */
    val enabled: List<Source>
        get() = all.filter { it.requiredUpdate == null && Store.isSourceEnabled(it.id) }

    fun isEnabled(sourceId: String): Boolean = byId(sourceId) != null && Store.isSourceEnabled(sourceId)

    fun setEnabled(sourceId: String, enabled: Boolean): Boolean {
        if (byId(sourceId) == null) return false
        val changed = Store.setSourceEnabled(sourceId, enabled)
        if (changed) SourceRepositories.notifySourcesChanged()
        return changed
    }

    fun first(): Source? = enabled.firstOrNull() ?: all.firstOrNull { it.requiredUpdate == null }

    fun defaultId(): String = enabled.firstOrNull()?.id ?: ""

    fun displayName(sourceId: String): String =
        byId(sourceId)?.displayName ?: sourceId.replaceFirstChar { it.uppercase() }

    fun capabilities(sourceId: String?): SourceCapabilities =
        byId(sourceId)?.capabilities ?: SourceCapabilities()

    fun imagePolicy(sourceId: String?): ImagePolicyConfig =
        byId(sourceId)?.imagePolicy ?: ImagePolicyConfig.EMPTY

    fun upgradeCoverUrl(sourceId: String?, url: String?): String? {
        if (url.isNullOrBlank()) return null
        val policy = imagePolicy(sourceId)
        return if (policy.rewrites.isEmpty() && policy.widthHintsContains.isEmpty() && policy.widthHintsRegex.isEmpty()) url
        else policy.upgrade(url)
    }

    fun refresh() {
        SourceRepositories.ensureLoaded()
    }
}
