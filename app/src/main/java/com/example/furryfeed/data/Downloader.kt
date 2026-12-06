package com.example.furryfeed.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment

object Downloader {

    /**
     * Ставит файл в очередь системной загрузки. Видео попадает в Movies/FurryFeed,
     * по окончании система покажет уведомление. Возвращает false, если скачать нельзя.
     */
    fun enqueue(context: Context, item: VideoItem): Boolean {
        val url = item.downloadUrl ?: return false
        val ext = url.substringBefore('?').substringAfterLast('.', "mp4").take(4).ifEmpty { "mp4" }
        val safeId = item.id.replace(Regex("[^A-Za-z0-9_-]"), "_").takeLast(60)
        val name = "FurryFeed_$safeId.$ext"

        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle(name)
            .setDescription("FurryFeed")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_MOVIES, "FurryFeed/$name")
            .addRequestHeader("User-Agent", Net.USER_AGENT)

        val manager = context.getSystemService(DownloadManager::class.java) ?: return false
        manager.enqueue(request)
        return true
    }
}
