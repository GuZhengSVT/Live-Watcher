package com.guzhengsvt.livewatcher

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Shader
import android.util.LruCache
import coil3.ImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.request.SuccessResult
import coil3.request.allowHardware
import coil3.toBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.supervisorScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okio.Path.Companion.toOkioPath

internal object WidgetAvatars {
    private const val Size = 96
    private const val CacheBytes = 4L * 1024 * 1024
    private val circles = LruCache<String, Bitmap>(24)
    private val slots = Semaphore(6)
    private var imageLoader: ImageLoader? = null

    // The widget provider has its own process and must not share Coil's disk-cache journal.
    private fun loader(context: Context) = imageLoader ?: ImageLoader.Builder(context.applicationContext)
        .diskCache {
            DiskCache.Builder().directory(context.cacheDir.resolve("widget-avatars").toOkioPath()).maxSizeBytes(CacheBytes).build()
        }
        .memoryCache { MemoryCache.Builder().maxSizeBytes(CacheBytes).build() }
        .build()
        .also { imageLoader = it }

    suspend fun load(context: Context, rooms: List<Room>): Map<Long, Bitmap> {
        val urls = rooms.distinctBy(Room::uid).mapNotNull { room ->
            val face = room.face?.replaceFirst("http://", "https://")
            if (face?.startsWith("https://") == true) room.uid to face else null
        }
        if (urls.isEmpty()) return emptyMap()
        val loader = loader(context)
        return supervisorScope {
            urls.map { (uid, url) ->
                async {
                    val image = circles.get(url) ?: withTimeoutOrNull(4200L) {
                        slots.withPermit {
                            val request = ImageRequest.Builder(context.applicationContext).data(url)
                                .size(Size).allowHardware(false).build()
                            val result = loader.execute(request) as? SuccessResult ?: return@withPermit null
                            withContext(Dispatchers.Default) { circle(result.image.toBitmap()) }
                                .also { circles.put(url, it) }
                        }
                    }
                    image?.let { uid to it }
                }
            }.awaitAll().filterNotNull().toMap()
        }
    }

    private fun circle(image: Bitmap): Bitmap {
        val side = Size.toFloat()
        val scale = side / minOf(image.width, image.height)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(scale, scale)
                    postTranslate((side - image.width * scale) / 2, (side - image.height * scale) / 2)
                })
            }
        }
        return Bitmap.createBitmap(Size, Size, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawCircle(side / 2, side / 2, side / 2, paint)
        }
    }
}
