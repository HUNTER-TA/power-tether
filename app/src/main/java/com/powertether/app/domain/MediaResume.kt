package com.powertether.app.domain

enum class MediaResumeTrigger {
    ANDROID_AUTO_ONLY,
    ON_BOOT_OR_CHARGE
}

enum class MediaSearchFocus {
    ANY,
    PLAYLIST,
    AUDIO,
    ALBUM,
    ARTIST
}

data class MediaResumeSnapshot(
    val packageName: String,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val queueTitle: String = "",
    val mediaId: String = "",
    val mediaUri: String = "",
    val savedAtWallMs: Long = 0L
) {
    fun effectiveQueueTitle(): String {
        val trimmed = queueTitle.trim()
        if (trimmed.isEmpty()) return ""
        return if (trimmed.lowercase() in GENERIC_QUEUE_TITLES) "" else trimmed
    }

    fun hasMeaningfulContent(): Boolean {
        return effectiveQueueTitle().isNotBlank() ||
            title.isNotBlank() ||
            mediaUri.isNotBlank() ||
            mediaId.isNotBlank() ||
            album.isNotBlank()
    }

    fun sameContentAs(other: MediaResumeSnapshot?): Boolean {
        if (other == null) return false
        return packageName == other.packageName &&
            title == other.title &&
            artist == other.artist &&
            album == other.album &&
            effectiveQueueTitle() == other.effectiveQueueTitle() &&
            mediaId == other.mediaId &&
            mediaUri == other.mediaUri
    }

    fun displaySummary(): String {
        val parts = mutableListOf<String>()
        val cleanQueue = effectiveQueueTitle()
        if (cleanQueue.isNotBlank()) {
            parts += "キュー: $cleanQueue"
        }
        val track = when {
            title.isNotBlank() && artist.isNotBlank() -> "$title / $artist"
            title.isNotBlank() -> title
            album.isNotBlank() && artist.isNotBlank() -> "$album / $artist"
            album.isNotBlank() -> album
            else -> ""
        }
        if (track.isNotBlank()) {
            parts += track
        }
        if (parts.isEmpty() && mediaUri.isNotBlank()) {
            parts += mediaUri
        }
        if (parts.isEmpty() && mediaId.isNotBlank()) {
            parts += "ID: $mediaId"
        }
        return if (parts.isEmpty()) "記憶なし" else parts.joinToString(" ・ ")
    }

    companion object {
        private val GENERIC_QUEUE_TITLES = setOf(
            "再生キュー",
            "プレイキュー",
            "キュー",
            "再生中",
            "次に再生",
            "play queue",
            "queue",
            "up next",
            "now playing"
        )
    }
}

sealed interface MediaResumeAction {
    val label: String

    data object PlayCurrentSession : MediaResumeAction {
        override val label: String = "現在のキューを再開 (PLAY)"
    }

    data class PlayFromUri(
        val uri: String,
        override val label: String
    ) : MediaResumeAction

    data class PlayFromMediaId(
        val mediaId: String,
        override val label: String
    ) : MediaResumeAction

    data class PlayFromSearch(
        val query: String,
        val title: String = "",
        val artist: String = "",
        val album: String = "",
        val focus: MediaSearchFocus = MediaSearchFocus.ANY,
        override val label: String
    ) : MediaResumeAction
}

object MediaResumePlanner {
    // Mirrors android.media.session.PlaybackState.ACTION_* constants without Android SDK dependency
    const val ACTION_PLAY: Long = 1L shl 2
    const val ACTION_PLAY_PAUSE: Long = 1L shl 9
    const val ACTION_PLAY_FROM_MEDIA_ID: Long = 1L shl 10
    const val ACTION_PLAY_FROM_SEARCH: Long = 1L shl 11
    const val ACTION_PLAY_FROM_URI: Long = 1L shl 13

    fun buildPlan(
        snapshot: MediaResumeSnapshot?,
        fallbackQuery: String,
        sessionHasQueue: Boolean,
        supportedActions: Long
    ): List<MediaResumeAction> {
        val actions = mutableListOf<MediaResumeAction>()
        val seenQueries = mutableSetOf<String>()
        val seenUris = mutableSetOf<String>()
        val seenMediaIds = mutableSetOf<String>()

        fun addSearch(
            query: String,
            title: String = "",
            artist: String = "",
            album: String = "",
            focus: MediaSearchFocus = MediaSearchFocus.ANY,
            label: String
        ) {
            if (!supports(supportedActions, ACTION_PLAY_FROM_SEARCH)) return
            val normalized = "${focus.name}:${query.trim().lowercase()}"
            if (seenQueries.add(normalized)) {
                actions += MediaResumeAction.PlayFromSearch(
                    query = query.trim(),
                    title = title.trim(),
                    artist = artist.trim(),
                    album = album.trim(),
                    focus = focus,
                    label = label
                )
            }
        }

        fun addUri(uri: String, label: String) {
            if (!supports(supportedActions, ACTION_PLAY_FROM_URI)) return
            val trimmed = uri.trim()
            if (trimmed.isNotEmpty() && seenUris.add(trimmed)) {
                actions += MediaResumeAction.PlayFromUri(uri = trimmed, label = label)
            }
        }

        fun addMediaId(mediaId: String, label: String) {
            if (!supports(supportedActions, ACTION_PLAY_FROM_MEDIA_ID)) return
            val trimmed = mediaId.trim()
            if (trimmed.isNotEmpty() && seenMediaIds.add(trimmed)) {
                actions += MediaResumeAction.PlayFromMediaId(mediaId = trimmed, label = label)
            }
        }

        // 1. If the session still holds a queue and accepts PLAY, resume it directly first.
        if (sessionHasQueue && supportsAny(supportedActions, ACTION_PLAY or ACTION_PLAY_PAUSE)) {
            actions += MediaResumeAction.PlayCurrentSession
        }

        // 2. Reproduce last-played playlist/track from persisted snapshot.
        if (snapshot != null && snapshot.hasMeaningfulContent()) {
            val cleanQueue = snapshot.effectiveQueueTitle()
            if (cleanQueue.isNotBlank()) {
                addSearch(
                    query = cleanQueue,
                    focus = MediaSearchFocus.PLAYLIST,
                    label = "前回キュー「$cleanQueue」"
                )
            }
            if (snapshot.mediaUri.isNotBlank()) {
                addUri(snapshot.mediaUri, label = "前回URI")
            }
            if (snapshot.title.isNotBlank()) {
                val trackQuery = listOf(snapshot.title, snapshot.artist)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                addSearch(
                    query = trackQuery,
                    title = snapshot.title,
                    artist = snapshot.artist,
                    album = snapshot.album,
                    focus = MediaSearchFocus.AUDIO,
                    label = "前回再生曲「${snapshot.title}」"
                )
            }
            if (snapshot.mediaId.isNotBlank()) {
                addMediaId(snapshot.mediaId, label = "前回メディアID")
            }
            if (snapshot.album.isNotBlank() && snapshot.album != snapshot.title) {
                val albumQuery = listOf(snapshot.album, snapshot.artist)
                    .filter { it.isNotBlank() }
                    .joinToString(" ")
                addSearch(
                    query = albumQuery,
                    artist = snapshot.artist,
                    album = snapshot.album,
                    focus = MediaSearchFocus.ALBUM,
                    label = "前回アルバム「${snapshot.album}」"
                )
            }
        }

        // 3. User-configured fallback (URI or search query such as playlist name / My Soundtrack).
        val trimmedFallback = fallbackQuery.trim()
        if (trimmedFallback.isNotEmpty()) {
            if (isUriLike(trimmedFallback)) {
                addUri(trimmedFallback, label = "フォールバックURI")
            } else {
                addSearch(
                    query = trimmedFallback,
                    focus = MediaSearchFocus.ANY,
                    label = "フォールバック「$trimmedFallback」"
                )
            }
        }

        // 4. Final catch-all: empty search query lets media apps start personalized / recent playback.
        addSearch(
            query = "",
            focus = MediaSearchFocus.ANY,
            label = "おまかせ再生 (空クエリ)"
        )

        return actions
    }

    private fun isUriLike(value: String): Boolean {
        val lower = value.lowercase()
        return lower.startsWith("https://") ||
            lower.startsWith("http://") ||
            lower.startsWith("amzn://") ||
            lower.startsWith("spotify:")
    }

    private fun supports(supportedActions: Long, flag: Long): Boolean {
        // When supportedActions is 0 (unknown/unreported), still allow attempting the action.
        return supportedActions == 0L || (supportedActions and flag) != 0L
    }

    private fun supportsAny(supportedActions: Long, mask: Long): Boolean {
        return supportedActions == 0L || (supportedActions and mask) != 0L
    }
}
