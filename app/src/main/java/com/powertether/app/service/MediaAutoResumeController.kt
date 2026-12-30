package com.powertether.app.service

import android.app.SearchManager
import android.app.UiModeManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.hardware.usb.UsbManager
import android.media.AudioManager
import android.media.browse.MediaBrowser
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.Bundle
import android.os.UserManager
import android.provider.MediaStore
import android.util.Log
import com.powertether.app.data.DeviceProtectedStore
import com.powertether.app.domain.AppSettings
import com.powertether.app.domain.MediaResumeAction
import com.powertether.app.domain.MediaResumePlanner
import com.powertether.app.domain.MediaSearchFocus
import com.powertether.app.root.RootPowerController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume

data class MediaResumeOutcome(
    val started: Boolean,
    val summary: String
)

class MediaAutoResumeController(
    private val context: Context,
    private val store: DeviceProtectedStore,
    private val rootController: RootPowerController
) {
    private val mediaSessionManager =
        context.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
    private val audioManager =
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val uiModeManager =
        context.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    private val usbManager =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private val userManager =
        context.getSystemService(Context.USER_SERVICE) as? UserManager

    fun isAndroidAutoConnected(): Boolean {
        val providerState = queryCarConnectionState()
        if (providerState == CAR_CONNECTION_PROJECTION || providerState == CAR_CONNECTION_NATIVE) {
            return true
        }
        if (hasAndroidAutoUsbAccessory()) {
            return true
        }
        return uiModeManager?.currentModeType == Configuration.UI_MODE_TYPE_CAR
    }

    fun queryCarConnectionState(): Int {
        return runCatching {
            context.contentResolver.query(
                CAR_CONNECTION_URI,
                arrayOf(CAR_CONNECTION_STATE_COLUMN),
                null,
                null,
                null
            )?.use { cursor ->
                val idx = cursor.getColumnIndex(CAR_CONNECTION_STATE_COLUMN)
                if (idx >= 0 && cursor.moveToFirst()) cursor.getInt(idx) else CAR_CONNECTION_NOT_CONNECTED
            } ?: CAR_CONNECTION_NOT_CONNECTED
        }.getOrDefault(CAR_CONNECTION_NOT_CONNECTED)
    }

    private fun hasAndroidAutoUsbAccessory(): Boolean {
        val accessories = runCatching { usbManager?.accessoryList }.getOrNull().orEmpty()
        return accessories.any { acc ->
            acc.model?.contains("Android Auto", ignoreCase = true) == true ||
                acc.description?.contains("Android Auto", ignoreCase = true) == true
        }
    }

    fun isUserUnlocked(): Boolean {
        return userManager?.isUserUnlocked ?: true
    }

    /**
     * Captures and saves current playback metadata from the active MediaSession
     * (useful right before entering Super Saver or shutting down).
     */
    fun captureActiveMediaSnapshot(settings: AppSettings) {
        if (!isUserUnlocked()) return
        val controller = findActiveController(settings.mediaResumePackage) ?: return
        val snapshot = MediaMonitorListenerService.extractSnapshot(
            packageName = controller.packageName,
            metadata = controller.metadata,
            queueTitle = controller.queueTitle,
            nowWallMs = System.currentTimeMillis()
        )
        if (snapshot.hasMeaningfulContent()) {
            Log.i(TAG, "Captured media snapshot: ${snapshot.displaySummary()} (mediaId=${snapshot.mediaId}, uri=${snapshot.mediaUri})")
            store.saveMediaResumeSnapshot(snapshot)
        }
    }

    suspend fun attemptAutoResume(
        reason: String,
        ignoreInitialDelay: Boolean = false
    ): MediaResumeOutcome {
        val settings = store.getSettings()
        if (!isUserUnlocked()) {
            val msg = "メディア自動再開をスキップ ($reason): ロック未解除 (Direct Boot)"
            store.appendLog("INFO", msg)
            return MediaResumeOutcome(started = false, summary = msg)
        }

        if (!ignoreInitialDelay && settings.mediaResumeDelaySeconds > 0) {
            store.appendLog(
                "INFO",
                "メディア自動再開待機 ($reason): ${settings.mediaResumeDelaySeconds}秒後に状態確認"
            )
            delay(settings.mediaResumeDelaySeconds * 1000L)
        }

        waitForInternetIfNeeded(timeoutMs = NETWORK_WAIT_TIMEOUT_MS)

        val targetPkg = settings.mediaResumePackage
        val existingController = findActiveController(targetPkg)
        if (isAlreadyPlaying(existingController)) {
            val msg = "メディア自動再開不要 ($reason): すでに再生中です"
            store.appendLog("INFO", msg)
            return MediaResumeOutcome(started = true, summary = msg)
        }

        // Acquire controller via active MediaSession or warm up MediaBrowserService / app process
        var tempBrowser: MediaBrowser? = null
        try {
            var controller = existingController
            if (controller == null) {
                val browserConnection = connectMediaBrowser(targetPkg)
                if (browserConnection != null) {
                    tempBrowser = browserConnection.first
                    controller = browserConnection.second
                }
            }
            if (controller == null) {
                store.appendLog("INFO", "対象音楽アプリを起動してセッション初期化中 ($targetPkg)")
                rootController.launchAppInBackgroundOrForeground(targetPkg)
                controller = waitForActiveController(targetPkg, timeoutMs = 8_000L)
            }
            if (controller == null) {
                val msg = "メディア自動再開失敗 ($reason): $targetPkg の MediaSession を取得できませんでした"
                store.appendLog("WARN", msg)
                return MediaResumeOutcome(started = false, summary = msg)
            }

            // Re-check playback state after warmup in case Android Auto / app started on its own
            if (isAlreadyPlaying(controller)) {
                val msg = "メディア自動再開完了 ($reason): 起動直後に再生開始を検知"
                store.appendLog("INFO", msg)
                return MediaResumeOutcome(started = true, summary = msg)
            }

            val playbackState = controller.playbackState
            val supportedActions = playbackState?.actions ?: 0L
            val hasQueue = (playbackState?.state ?: PlaybackState.STATE_NONE) != PlaybackState.STATE_NONE &&
                (controller.metadata != null || !controller.queue.isNullOrEmpty())
            Log.i(
                TAG,
                "Session ready: pkg=$targetPkg state=${playbackState?.state} actions=$supportedActions hasQueue=$hasQueue"
            )

            val snapshot = store.loadMediaResumeSnapshot()
                ?.takeIf { it.packageName == targetPkg }
            val plan = MediaResumePlanner.buildPlan(
                snapshot = snapshot,
                fallbackQuery = settings.mediaResumeFallbackQuery,
                sessionHasQueue = hasQueue,
                supportedActions = supportedActions
            )

            if (plan.isEmpty()) {
                val msg = "メディア自動再開失敗 ($reason): 実行可能な再生アクションがありません (actions=$supportedActions)"
                Log.w(TAG, msg)
                store.appendLog("WARN", msg)
                return MediaResumeOutcome(started = false, summary = msg)
            }

            val triedLabels = mutableListOf<String>()
            for (action in plan) {
                triedLabels += action.label
                Log.i(TAG, "Trying action: ${action.label} -> $action")
                store.appendLog("INFO", "メディア自動再開試行 ($reason): ${action.label}")
                dispatchAction(controller, action)

                val started = waitForPlaybackStart(controller, timeoutMs = ACTION_VERIFY_TIMEOUT_MS)
                if (started) {
                    captureActiveMediaSnapshot(settings)
                    val msg = "メディア自動再開成功 ($reason): ${action.label}"
                    Log.i(TAG, msg)
                    store.appendLog("INFO", msg)
                    return MediaResumeOutcome(started = true, summary = msg)
                } else {
                    Log.w(
                        TAG,
                        "Action did not start playback: ${action.label} (state=${controller.playbackState?.state}, err=${controller.playbackState?.errorMessage})"
                    )
                }
            }

            val finalState = controller.playbackState
            val errorText = finalState?.errorMessage?.toString()?.takeIf { it.isNotBlank() }
            val msg = buildString {
                append("メディア自動再開未達 ($reason): 試行=[${triedLabels.joinToString(" -> ")}]")
                append(" / state=${finalState?.state ?: -1}")
                if (errorText != null) append(" ($errorText)")
            }
            Log.w(TAG, msg)
            store.appendLog("WARN", msg)
            return MediaResumeOutcome(started = false, summary = msg)
        } finally {
            if (tempBrowser != null) {
                withContext(Dispatchers.Main) {
                    runCatching { tempBrowser.disconnect() }
                }
            }
        }
    }

    private fun findActiveController(targetPackage: String): MediaController? {
        val manager = mediaSessionManager ?: return null
        val component = MediaMonitorListenerService.componentName(context)
        val sessions = runCatching { manager.getActiveSessions(component) }.getOrNull() ?: return null
        return sessions.firstOrNull { it.packageName == targetPackage }
    }

    private suspend fun waitForActiveController(
        targetPackage: String,
        timeoutMs: Long
    ): MediaController? {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            findActiveController(targetPackage)?.let { return it }
            delay(500L)
        }
        return findActiveController(targetPackage)
    }

    private suspend fun connectMediaBrowser(
        targetPackage: String
    ): Pair<MediaBrowser, MediaController>? {
        val intent = Intent("android.media.browse.MediaBrowserService").setPackage(targetPackage)
        val services = runCatching {
            context.packageManager.queryIntentServices(intent, 0)
        }.getOrNull().orEmpty()
        val serviceInfo = services.firstOrNull()?.serviceInfo ?: return null
        val serviceComponent = ComponentName(serviceInfo.packageName, serviceInfo.name)

        return withTimeoutOrNull(BROWSER_CONNECT_TIMEOUT_MS) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    var browserRef: MediaBrowser? = null
                    val callback = object : MediaBrowser.ConnectionCallback() {
                        override fun onConnected() {
                            val b = browserRef
                            if (b != null && cont.isActive) {
                                val controller = MediaController(context, b.sessionToken)
                                cont.resume(b to controller)
                            }
                        }

                        override fun onConnectionFailed() {
                            if (cont.isActive) cont.resume(null)
                        }

                        override fun onConnectionSuspended() {
                            if (cont.isActive) cont.resume(null)
                        }
                    }
                    val browser = MediaBrowser(context, serviceComponent, callback, null)
                    browserRef = browser
                    cont.invokeOnCancellation {
                        runCatching { browser.disconnect() }
                    }
                    runCatching { browser.connect() }.onFailure {
                        if (cont.isActive) cont.resume(null)
                    }
                }
            }
        }
    }

    private fun dispatchAction(controller: MediaController, action: MediaResumeAction) {
        val controls = controller.transportControls
        when (action) {
            is MediaResumeAction.PlayCurrentSession -> {
                controls.play()
            }

            is MediaResumeAction.PlayFromUri -> {
                controls.playFromUri(Uri.parse(action.uri), Bundle.EMPTY)
            }

            is MediaResumeAction.PlayFromMediaId -> {
                controls.playFromMediaId(action.mediaId, Bundle.EMPTY)
            }

            is MediaResumeAction.PlayFromSearch -> {
                val extras = Bundle().apply {
                    putString(SearchManager.QUERY, action.query)
                    putString(MediaStore.EXTRA_MEDIA_FOCUS, focusMimeType(action.focus))
                    if (action.title.isNotBlank()) {
                        putString(MediaStore.EXTRA_MEDIA_TITLE, action.title)
                    }
                    if (action.artist.isNotBlank()) {
                        putString(MediaStore.EXTRA_MEDIA_ARTIST, action.artist)
                    }
                    if (action.album.isNotBlank()) {
                        putString(MediaStore.EXTRA_MEDIA_ALBUM, action.album)
                    }
                    if (action.focus == MediaSearchFocus.PLAYLIST && action.query.isNotBlank()) {
                        putString(EXTRA_MEDIA_PLAYLIST_KEY, action.query)
                    }
                }
                controls.playFromSearch(action.query, extras)
            }
        }
    }

    private fun focusMimeType(focus: MediaSearchFocus): String {
        return when (focus) {
            MediaSearchFocus.PLAYLIST -> PLAYLIST_ENTRY_CONTENT_TYPE
            MediaSearchFocus.AUDIO -> MediaStore.Audio.Media.ENTRY_CONTENT_TYPE
            MediaSearchFocus.ALBUM -> MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE
            MediaSearchFocus.ARTIST -> MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE
            MediaSearchFocus.ANY -> "vnd.android.cursor.item/*"
        }
    }

    private suspend fun waitForPlaybackStart(
        controller: MediaController,
        timeoutMs: Long
    ): Boolean {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = controller.playbackState?.state
            if (state == PlaybackState.STATE_PLAYING || audioManager?.isMusicActive == true) {
                return true
            }
            delay(500L)
        }
        val finalState = controller.playbackState?.state
        return finalState == PlaybackState.STATE_PLAYING ||
            finalState == PlaybackState.STATE_BUFFERING ||
            audioManager?.isMusicActive == true
    }

    private fun isAlreadyPlaying(controller: MediaController?): Boolean {
        if (audioManager?.isMusicActive == true) return true
        val state = controller?.playbackState?.state ?: return false
        return state == PlaybackState.STATE_PLAYING || state == PlaybackState.STATE_BUFFERING
    }

    private suspend fun waitForInternetIfNeeded(timeoutMs: Long) {
        if (hasInternetConnectivity()) return
        Log.i(TAG, "Waiting up to ${timeoutMs}ms for internet connectivity before media resume")
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            delay(1_000L)
            if (hasInternetConnectivity()) {
                Log.i(TAG, "Internet connectivity established")
                return
            }
        }
        Log.w(TAG, "Internet connectivity still unavailable after ${timeoutMs}ms; proceeding anyway")
    }

    private fun hasInternetConnectivity(): Boolean {
        val cm = connectivityManager ?: return true
        val activeNetwork = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    companion object {
        private const val TAG = "PowerTetherMedia"
        private const val BROWSER_CONNECT_TIMEOUT_MS = 5_000L
        private const val ACTION_VERIFY_TIMEOUT_MS = 7_000L
        private const val NETWORK_WAIT_TIMEOUT_MS = 15_000L
        private const val EXTRA_MEDIA_PLAYLIST_KEY = "android.intent.extra.playlist"
        private const val PLAYLIST_ENTRY_CONTENT_TYPE = "vnd.android.cursor.item/playlist"

        const val ACTION_CAR_CONNECTION_UPDATED =
            "androidx.car.app.connection.action.CAR_CONNECTION_UPDATED"
        private val CAR_CONNECTION_URI: Uri = Uri.parse("content://androidx.car.app.connection")
        private const val CAR_CONNECTION_STATE_COLUMN = "CarConnectionState"
        private const val CAR_CONNECTION_NOT_CONNECTED = 0
        private const val CAR_CONNECTION_NATIVE = 1
        private const val CAR_CONNECTION_PROJECTION = 2
    }
}
