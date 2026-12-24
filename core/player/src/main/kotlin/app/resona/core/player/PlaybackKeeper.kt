package app.resona.core.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import app.resona.core.player.download.ResonaDownloads
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Keeps music going on slow and broken connections:
 *  - a failed load is tried again with growing pauses, and at once when the network comes back, from
 *    the same position (see [PlaybackRecovery]);
 *  - a song that can't be played is skipped;
 *  - when playback waits for data for [STALL_MS], the current and next songs switch to a lighter
 *    stream ([StreamFallback]).
 *
 * All on the player's thread.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
internal class PlaybackKeeper(
    private val context: Context,
    private val player: ExoPlayer,
    private val scope: CoroutineScope,
    private val fallback: StreamFallback?,
    private val isOnline: () -> Boolean,
) : Player.Listener {
    private var retries = 0
    private var skips = 0
    private var retryJob: Job? = null
    private var stallJob: Job? = null
    private var swapJob: Job? = null

    override fun onPlayerError(error: PlaybackException) {
        stallJob?.cancel()
        if (!player.playWhenReady) return // tried again when the user presses play
        val status = generateSequence(error.cause) { it.cause }
            .filterIsInstance<HttpDataSource.InvalidResponseCodeException>().firstOrNull()?.responseCode
        when (PlaybackRecovery.decide(error.errorCode, status, retries, skips, player.hasNextMediaItem())) {
            PlaybackRecovery.Action.Retry -> {
                // Offline: nothing to try until the network is back (see onOnline).
                if (!isOnline()) return
                val wait = PlaybackRecovery.delayMs(retries++)
                retryJob?.cancel()
                retryJob = scope.launch {
                    delay(wait)
                    resume()
                }
            }
            PlaybackRecovery.Action.Skip -> {
                skips++
                player.seekToNextMediaItem()
                player.prepare()
            }
            PlaybackRecovery.Action.GiveUp -> Unit
        }
    }

    /** The network is back (or changed, e.g. Wi-Fi to mobile data). */
    fun onOnline() {
        if (player.playerError == null || !player.playWhenReady) return
        retries = 0
        retryJob?.cancel()
        resume()
    }

    private fun resume() {
        if (player.playbackState == Player.STATE_IDLE && player.playerError != null && player.playWhenReady) player.prepare()
    }

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
        if (playWhenReady) {
            // Play pressed after giving up: the same button must work again.
            retries = 0
            resume()
        }
        watchForStall()
    }

    override fun onPlaybackStateChanged(playbackState: Int) = watchForStall()

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        if (isPlaying) {
            retries = 0
            skips = 0
        }
    }

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && fallback?.preferLight == true) lighten(includeCurrent = false)
    }

    private fun watchForStall() {
        stallJob?.cancel()
        if (player.playbackState != Player.STATE_BUFFERING || !player.playWhenReady || fallback == null) return
        stallJob = scope.launch {
            delay(STALL_MS)
            fallback.onStalled()
            lighten(includeCurrent = true)
        }
    }

    /** Re-points the current song (keeping its position) and the next few at a lighter stream. */
    private fun lighten(includeCurrent: Boolean) {
        val lighter = fallback ?: return
        if (swapJob?.isActive == true) return
        swapJob = scope.launch {
            for (offset in (if (includeCurrent) 0 else 1)..AHEAD) {
                val index = player.currentMediaItemIndex + offset
                if (index >= player.mediaItemCount) return@launch
                val item = player.getMediaItemAt(index)
                val key = item.localConfiguration?.customCacheKey
                if (key != null && ResonaDownloads.isComplete(context, key)) continue // nothing to load
                val replacement = lighter.lighter(item) ?: continue
                // The queue may have moved while the address was looked up.
                if (index >= player.mediaItemCount || player.getMediaItemAt(index) != item) return@launch
                if (index == player.currentMediaItemIndex) {
                    val position = player.currentPosition
                    player.replaceMediaItem(index, replacement)
                    player.seekTo(index, position)
                    if (player.playbackState == Player.STATE_IDLE) player.prepare()
                } else {
                    player.replaceMediaItem(index, replacement)
                }
            }
        }
    }

    companion object {
        const val STALL_MS = 6_000L
        private const val AHEAD = 3

        /** Loads retry inside the player for ~25 s (while the buffer plays on) before it reports an error. */
        fun loadErrorPolicy(): LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy(/* minimumLoadableRetryCount = */ 8) {
            override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
                val status = (info.exception as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                return if (status in PlaybackRecovery.GONE) C.TIME_UNSET else super.getRetryDelayMsFor(info)
            }
        }
    }
}
