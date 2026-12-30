package com.powertether.app.service

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.powertether.app.PowerTetherApp
import com.powertether.app.data.DeviceProtectedStore
import com.powertether.app.domain.MediaResumeSnapshot

/**
 * Event-driven MediaSession observer backed by NotificationListenerService.
 * Captures the latest meaningful track/playlist metadata of the configured music app
 * without polling, and persists it to Device Protected Storage so it survives shutdowns.
 */
class MediaMonitorListenerService : NotificationListenerService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var mediaSessionManager: MediaSessionManager? = null
    private var store: DeviceProtectedStore? = null

    private val trackedControllers = mutableMapOf<MediaController, MediaController.Callback>()
    private var sessionsListener: MediaSessionManager.OnActiveSessionsChangedListener? = null

    override fun onCreate() {
        super.onCreate()
        store = (application as? PowerTetherApp)?.store
        mediaSessionManager = getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
        attachSessionObserver()
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        attachSessionObserver()
        if (hasAndroidAutoNotification()) {
            PowerTetherService.notifyAndroidAutoCheckRequested(this, "通知リスナー接続")
        }
    }

    override fun onListenerDisconnected() {
        detachSessionObserver()
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn != null && isAndroidAutoProjectionNotification(sbn)) {
            Log.i(TAG, "Android Auto notification posted; prompting connection state check")
            PowerTetherService.notifyAndroidAutoCheckRequested(this, "Android Auto通知")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        if (sbn != null && isAndroidAutoProjectionNotification(sbn)) {
            Log.i(TAG, "Android Auto notification removed; prompting connection state check")
            PowerTetherService.notifyAndroidAutoCheckRequested(this, "Android Auto通知終了")
        }
    }

    override fun onDestroy() {
        detachSessionObserver()
        super.onDestroy()
    }

    private fun hasAndroidAutoNotification(): Boolean {
        return runCatching {
            activeNotifications?.any { isAndroidAutoProjectionNotification(it) } == true
        }.getOrDefault(false)
    }

    private fun isAndroidAutoProjectionNotification(sbn: StatusBarNotification): Boolean {
        if (sbn.packageName != GEARHEAD_PACKAGE) return false
        val channelId = sbn.notification?.channelId.orEmpty()
        return channelId == GEARHEAD_CAR_CHANNEL || sbn.isOngoing
    }

    private fun attachSessionObserver() {
        val manager = mediaSessionManager ?: return
        val component = componentName(this)
        if (sessionsListener != null) {
            runCatching { manager.getActiveSessions(component) }
                .getOrNull()
                ?.let { syncControllers(it) }
            return
        }

        val listener = MediaSessionManager.OnActiveSessionsChangedListener { controllers ->
            syncControllers(controllers.orEmpty())
        }
        val registered = runCatching {
            manager.addOnActiveSessionsChangedListener(listener, component, mainHandler)
            true
        }.getOrDefault(false)

        if (registered) {
            sessionsListener = listener
            runCatching { manager.getActiveSessions(component) }
                .getOrNull()
                ?.let { syncControllers(it) }
        }
    }

    private fun detachSessionObserver() {
        val manager = mediaSessionManager
        val listener = sessionsListener
        if (manager != null && listener != null) {
            runCatching { manager.removeOnActiveSessionsChangedListener(listener) }
        }
        sessionsListener = null
        clearTrackedControllers()
    }

    private fun syncControllers(activeControllers: List<MediaController>) {
        clearTrackedControllers()
        val currentStore = store ?: return
        val targetPackage = currentStore.getSettings().mediaResumePackage

        activeControllers
            .filter { it.packageName == targetPackage }
            .forEach { controller ->
                val callback = object : MediaController.Callback() {
                    override fun onMetadataChanged(metadata: MediaMetadata?) {
                        persistIfMeaningful(controller, metadata, controller.queueTitle)
                    }

                    override fun onQueueTitleChanged(title: CharSequence?) {
                        persistIfMeaningful(controller, controller.metadata, title)
                    }

                    override fun onPlaybackStateChanged(state: PlaybackState?) {
                        val s = state?.state ?: return
                        if (s == PlaybackState.STATE_PLAYING || s == PlaybackState.STATE_PAUSED) {
                            persistIfMeaningful(controller, controller.metadata, controller.queueTitle)
                        }
                    }
                }
                runCatching {
                    controller.registerCallback(callback, mainHandler)
                    trackedControllers[controller] = callback
                    persistIfMeaningful(controller, controller.metadata, controller.queueTitle)
                }
            }
    }

    private fun clearTrackedControllers() {
        trackedControllers.forEach { (controller, callback) ->
            runCatching { controller.unregisterCallback(callback) }
        }
        trackedControllers.clear()
    }

    private fun persistIfMeaningful(
        controller: MediaController,
        metadata: MediaMetadata?,
        queueTitle: CharSequence?
    ) {
        val currentStore = store ?: return
        val snapshot = extractSnapshot(
            packageName = controller.packageName,
            metadata = metadata,
            queueTitle = queueTitle,
            nowWallMs = System.currentTimeMillis()
        )
        if (snapshot.hasMeaningfulContent()) {
            currentStore.saveMediaResumeSnapshot(snapshot)
        }
    }

    companion object {
        private const val TAG = "PowerTetherMedia"
        const val GEARHEAD_PACKAGE = "com.google.android.projection.gearhead"
        const val GEARHEAD_CAR_CHANNEL = "car.default_notification_channel"

        fun componentName(context: Context): ComponentName {
            return ComponentName(context, MediaMonitorListenerService::class.java)
        }

        fun flattenComponentName(context: Context): String {
            return componentName(context).flattenToString()
        }

        fun extractSnapshot(
            packageName: String,
            metadata: MediaMetadata?,
            queueTitle: CharSequence?,
            nowWallMs: Long
        ): MediaResumeSnapshot {
            val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                ?: ""
            val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                ?: metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                ?: ""
            val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
            val mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID) ?: ""
            val mediaUri = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_URI) ?: ""
            return MediaResumeSnapshot(
                packageName = packageName,
                title = title.trim(),
                artist = artist.trim(),
                album = album.trim(),
                queueTitle = queueTitle?.toString()?.trim().orEmpty(),
                mediaId = mediaId.trim(),
                mediaUri = mediaUri.trim(),
                savedAtWallMs = nowWallMs
            ).let { snap ->
                snap.copy(queueTitle = snap.effectiveQueueTitle())
            }
        }
    }
}
