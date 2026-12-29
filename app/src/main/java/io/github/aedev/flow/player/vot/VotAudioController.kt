package io.github.aedev.flow.player.vot

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.exoplayer.ExoPlayer
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

enum class VotPlaybackStatus {
    IDLE,
    TRANSLATING,
    READY,
    ERROR,
}

data class VotPlayerState(
    val status: VotPlaybackStatus = VotPlaybackStatus.IDLE,
    val videoId: String? = null,
    val audioUrl: String? = null,
    val active: Boolean = false,
    val errorMessage: String? = null,
)

/**
 * Synchronizes a secondary Media3 [ExoPlayer] playing the VOT translated voice-over MP3 track
 * with Flow's primary video player.
 */
@Singleton
class VotAudioController
    @Inject
    constructor(
        @ApplicationContext private val context: Context,
    ) {
        private var audioPlayer: ExoPlayer? = null
        private val _state = MutableStateFlow(VotPlayerState())
        val state: StateFlow<VotPlayerState> = _state.asStateFlow()

        fun setTranslating(videoId: String) {
            _state.value = VotPlayerState(status = VotPlaybackStatus.TRANSLATING, videoId = videoId)
        }

        fun setError(
            videoId: String,
            message: String,
        ) {
            _state.value = VotPlayerState(status = VotPlaybackStatus.ERROR, videoId = videoId, errorMessage = message)
        }

        fun loadAndActivate(
            videoId: String,
            audioUrl: String,
            positionMs: Long,
            playWhenReady: Boolean,
            playbackSpeed: Float,
            voiceVolume: Float,
        ) {
            val player =
                audioPlayer ?: ExoPlayer.Builder(context).build().also { audioPlayer = it }
            player.setMediaItem(MediaItem.fromUri(audioUrl))
            player.volume = voiceVolume.coerceIn(0f, 1f)
            player.playbackParameters = PlaybackParameters(playbackSpeed.coerceIn(0.25f, 3f))
            player.prepare()
            player.seekTo(positionMs.coerceAtLeast(0L))
            player.playWhenReady = playWhenReady
            _state.value =
                VotPlayerState(
                    status = VotPlaybackStatus.READY,
                    videoId = videoId,
                    audioUrl = audioUrl,
                    active = true,
                )
        }

        fun syncWithMainPlayer(
            positionMs: Long,
            isPlaying: Boolean,
            playbackSpeed: Float,
            voiceVolume: Float,
        ) {
            val st = _state.value
            val player = audioPlayer ?: return
            if (!st.active || st.status != VotPlaybackStatus.READY) return

            player.volume = voiceVolume.coerceIn(0f, 1f)
            if (abs(player.playbackParameters.speed - playbackSpeed) > 0.01f) {
                player.playbackParameters = PlaybackParameters(playbackSpeed.coerceIn(0.25f, 3f))
            }
            if (player.playWhenReady != isPlaying) {
                player.playWhenReady = isPlaying
            }
            val driftMs = abs(player.currentPosition - positionMs)
            if (driftMs > MAX_DRIFT_MS) {
                player.seekTo(positionMs.coerceAtLeast(0L))
            }
        }

        fun setActive(active: Boolean) {
            val st = _state.value
            if (st.status != VotPlaybackStatus.READY) return
            audioPlayer?.playWhenReady = active
            _state.value = st.copy(active = active)
        }

        fun clear() {
            audioPlayer?.stop()
            audioPlayer?.clearMediaItems()
            _state.value = VotPlayerState()
        }

        fun release() {
            audioPlayer?.release()
            audioPlayer = null
            _state.value = VotPlayerState()
        }

        private companion object {
            const val MAX_DRIFT_MS = 350L
        }
    }
