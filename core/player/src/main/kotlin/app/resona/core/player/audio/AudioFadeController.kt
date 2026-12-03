package app.resona.core.player.audio

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Volume ramps at track boundaries and on user pause/resume. Not a true crossfade — there is one
 * player and no overlap between tracks — but it removes the hard cut. [fadeSeconds] of 0 disables
 * it and holds the player at full volume (which is also where gapless playback lives).
 */
class AudioFadeController(
    private val player: Player,
    private val scope: CoroutineScope,
    private val fadeSeconds: () -> Int,
) {
    private var ramp: Job? = null
    private var endWatcher: Job? = null
    private var fadingOut = false

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            fadingOut = false
            val secs = fadeSeconds()
            if (secs <= 0) {
                player.volume = 1f
            } else if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT) {
                rampTo(target = 1f, secs = secs, from = 0f)
            }
        }
    }

    fun start() {
        player.addListener(listener)
        endWatcher = scope.launch {
            while (isActive) {
                maybeFadeOutNearEnd()
                delay(200)
            }
        }
    }

    fun stop() {
        player.removeListener(listener)
        ramp?.cancel()
        endWatcher?.cancel()
        player.volume = 1f
    }

    /** Fade the current track out, then pause. */
    fun pauseWithFade() {
        val secs = fadeSeconds()
        if (secs <= 0 || !player.isPlaying) {
            player.pause()
            return
        }
        ramp?.cancel()
        ramp = scope.launch {
            rampBlocking(player.volume, 0f, secs)
            player.pause()
            player.volume = 1f
        }
    }

    /** Start playing at zero volume, then fade up. */
    fun playWithFade() {
        val secs = fadeSeconds()
        player.play()
        if (secs <= 0) {
            player.volume = 1f
        } else {
            rampTo(target = 1f, secs = secs, from = 0f)
        }
    }

    private fun maybeFadeOutNearEnd() {
        val secs = fadeSeconds()
        val duration = player.duration
        val remaining = duration - player.currentPosition
        val nearEnd = secs > 0 && player.isPlaying && duration > 0 &&
            player.hasNextMediaItem() && remaining in 1..(secs * 1000L)
        if (nearEnd && !fadingOut) {
            fadingOut = true
            rampTo(target = 0f, secs = secs, from = player.volume)
        }
    }

    private fun rampTo(target: Float, secs: Int, from: Float) {
        ramp?.cancel()
        ramp = scope.launch { rampBlocking(from, target, secs) }
    }

    private suspend fun rampBlocking(from: Float, to: Float, secs: Int) {
        val steps = (secs * 20).coerceAtLeast(1)
        for (i in 0..steps) {
            if (!currentCoroutineContext().isActive) return
            player.volume = (from + (to - from) * i / steps).coerceIn(0f, 1f)
            delay(50)
        }
        if (currentCoroutineContext().isActive) player.volume = to
    }
}
