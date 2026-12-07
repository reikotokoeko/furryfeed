package com.example.furryfeed.ui

import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.example.furryfeed.data.VideoItem

/**
 * Три плеера по кругу: для предыдущего, текущего и следующего видео.
 * Следующее видео начинает грузиться заранее, поэтому при свайпе оно уже готово,
 * а не стартует с чёрного экрана.
 */
class PlayerPool(context: Context) {
    private val size = 3

    private val players: List<ExoPlayer> = List(size) {
        ExoPlayer.Builder(context).build().apply {
            repeatMode = Player.REPEAT_MODE_ONE
            playWhenReady = false
        }
    }

    // Какое видео сейчас загружено в каждый из плееров
    private val assigned = arrayOfNulls<String>(size)

    private fun slot(page: Int) = Math.floorMod(page, size)

    fun forPage(page: Int): ExoPlayer = players[slot(page)]

    /** Сбрасывает все плееры, когда лента заменена целиком. */
    fun reset() {
        for (i in 0 until size) {
            players[i].stop()
            players[i].clearMediaItems()
            assigned[i] = null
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
        }
        if (play && wasLoaded) player.seekTo(0)
        player.playWhenReady = play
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
