package com.example.furryfeed.ui

import android.content.Context
import androidx.compose.runtime.mutableStateListOf
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import com.example.furryfeed.data.VideoItem

/**
 * Три плеера по кругу: для предыдущего, текущего и следующего видео.
 * Следующее видео начинает грузиться заранее, поэтому при свайпе оно уже готово,
 * а не стартует с чёрного экрана.
 */
class PlayerPool(context: Context) {
    private val size = 3

    private val players: List<ExoPlayer> = List(size) {
        ExoPlayer.Builder(context)
            // Маленький буфер: меньше памяти и трафика, соседние видео не отнимают скорость у текущего
            .setLoadControl(
                DefaultLoadControl.Builder()
                    .setBufferDurationsMs(2000, 12000, 500, 1000)
                    .build()
            )
            .build().apply {
                repeatMode = Player.REPEAT_MODE_ONE
                playWhenReady = false
                // Экран телефона не показывает больше, а декодировать 1080p тяжело
                trackSelectionParameters = trackSelectionParameters.buildUpon()
                    .setMaxVideoSize(720, 1280)
                    .build()
            }
    }

    // Какое видео сейчас загружено в каждый из плееров
    private val assigned = arrayOfNulls<String>(size)
    private val loaded = mutableStateListOf<String?>(null, null, null)

    /** Загружено ли в плеер этой страницы именно это видео (иначе на экране было бы чужое). */
    fun isLoaded(page: Int, id: String): Boolean = loaded[Math.floorMod(page, size)] == id

    private fun slot(page: Int) = Math.floorMod(page, size)

    fun forPage(page: Int): ExoPlayer = players[slot(page)]

    /** Сбрасывает все плееры, когда лента заменена целиком. */
    fun reset() {
        for (i in 0 until size) {
            players[i].stop()
            players[i].clearMediaItems()
            assigned[i] = null
            loaded[i] = null
        }
    }

    /** Готовит видео для страницы. [play] = true запускает его, иначе оно ждёт на паузе. */
    fun prepare(page: Int, item: VideoItem?, play: Boolean) {
        val i = slot(page)
        val player = players[i]
        if (item == null) {
            player.playWhenReady = false
            return
        }
        val wasLoaded = assigned[i] == item.id
        if (!wasLoaded) {
            player.setMediaItem(MediaItem.fromUri(item.playUrl))
            player.prepare()
            assigned[i] = item.id
            loaded[i] = item.id
        }
        if (play && wasLoaded) player.seekTo(0)
        player.playWhenReady = play
    }

    /** Ждёт, пока видео страницы начнёт играть, но не дольше [timeoutMs]. */
    suspend fun awaitReady(page: Int, timeoutMs: Long) {
        val player = players[slot(page)]
        if (player.playbackState == Player.STATE_READY) return
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine<Unit> { cont ->
                val listener = object : Player.Listener {
                    override fun onPlaybackStateChanged(state: Int) {
                        if (state == Player.STATE_READY || state == Player.STATE_ENDED) {
                            player.removeListener(this)
                            if (cont.isActive) cont.resumeWith(Result.success(Unit))
                        }
                    }

                    override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                        player.removeListener(this)
                        if (cont.isActive) cont.resumeWith(Result.success(Unit))
                    }
                }
                player.addListener(listener)
                cont.invokeOnCancellation { player.removeListener(listener) }
            }
        }
    }

    fun setPlaying(page: Int, playing: Boolean) {
        players[slot(page)].playWhenReady = playing
    }

    fun pauseAll() {
        players.forEach { it.playWhenReady = false }
    }

    fun release() {
        players.forEach { it.release() }
    }
}
