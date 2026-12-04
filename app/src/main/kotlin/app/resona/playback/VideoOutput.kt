package app.resona.playback

import android.os.Handler
import android.os.Looper
import androidx.media3.common.C
import androidx.media3.common.Player

/**
 * Keeps the video decoder off while nothing shows the picture.
 *
 * Without a surface, the player keeps decoding every video frame only to throw it away. On a TV's
 * small chip that work competes with the UI, so moving around the app while a video plays felt
 * slow. When the last video view goes away, the video track is switched off (the sound plays on,
 * like Music mode); the next video view switches it back on.
 *
 * Only the track this class switched off is switched back on: Music mode, which the person chose,
 * is left alone.
 */
object VideoOutput {
    private val main = Handler(Looper.getMainLooper())
    private var attached = 0
    /** True while the video track is off because no view shows it (not because of Music mode). */
    @Volatile var pausedForNoView = false
        private set
    private var pending: Runnable? = null

    /** Video is off because of Music mode, not because no view shows it. */
    fun isMusicMode(player: Player): Boolean =
        C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes && !pausedForNoView

    /** A video view started showing [player]. */
    fun viewAttached(player: Player) {
        attached++
        pending?.let(main::removeCallbacks)
        pending = null
        if (pausedForNoView) {
            pausedForNoView = false
            setVideo(player, on = true)
        }
    }

    /**
     * Follows [player] so a video that starts while no view is on screen (played from a list) is
     * not decoded either. Close the result when the player goes away.
     */
    fun watch(player: Player): AutoCloseable {
        val listener = object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                if (attached == 0) scheduleCheck(player)
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (attached == 0 && videoSize.width > 0) scheduleCheck(player)
            }
        }
        player.addListener(listener)
        if (attached == 0) scheduleCheck(player)
        return AutoCloseable { player.removeListener(listener) }
    }

    /** A video view stopped showing [player]. */
    fun viewDetached(player: Player) {
        attached = (attached - 1).coerceAtLeast(0)
        if (attached > 0) return
        scheduleCheck(player)
    }

    private fun scheduleCheck(player: Player) {
        pending?.let(main::removeCallbacks)
        // Inline and full screen hand the picture to each other: wait for the next view first.
        val check = Runnable {
            pending = null
            if (attached > 0 || pausedForNoView) return@Runnable
            val video = player.currentMediaItem?.localConfiguration?.mimeType?.startsWith("video/") == true ||
                player.videoSize.width > 0
            if (!video || C.TRACK_TYPE_VIDEO in player.trackSelectionParameters.disabledTrackTypes) return@Runnable
            pausedForNoView = true
            setVideo(player, on = false)
        }
        pending = check
        main.postDelayed(check, HANDOFF_MS)
    }

    /** Music mode chosen by the person: it replaces any automatic switch-off. */
    fun musicModeChanged() {
        pausedForNoView = false
    }

    private fun setVideo(player: Player, on: Boolean) {
        runCatching {
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, !on).build()
        }
    }

    private const val HANDOFF_MS = 1_500L
}
