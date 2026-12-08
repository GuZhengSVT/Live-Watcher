package com.guzhengsvt.livewatcher.eink.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.util.LruCache
import android.widget.ImageView
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object EinkImageLoader {
    private const val MAX_MEM_BYTES = 3 * 1024 * 1024 // 3 MB strict cap for 2 GB low-RAM devices
    private const val MAX_DISK_BYTES = 12L * 1024L * 1024L // 12 MB disk cache cap

    private val memoryCache = object : LruCache<String, Bitmap>(MAX_MEM_BYTES) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val decodeDispatcher = Executors.newFixedThreadPool(2).asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val grayscalePaint: Paint by lazy {
        val cm = ColorMatrix().apply { setSaturation(0f) }
        // Slight contrast boost makes thumbnails cleaner on 256-gray e-ink panels
        val contrast = 1.08f
        val translate = (-0.5f * contrast + 0.5f) * 255f
        val contrastMatrix = ColorMatrix(
            floatArrayOf(
                contrast, 0f, 0f, 0f, translate,
                0f, contrast, 0f, 0f, translate,
                0f, 0f, contrast, 0f, translate,
                0f, 0f, 0f, 1f, 0f,
            )
        )
        cm.postConcat(contrastMatrix)
        Paint(Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = ColorMatrixColorFilter(cm)
        }
    }

    private fun cacheDir(context: Context): File =
        File(context.cacheDir, "eink-thumbs").apply { mkdirs() }

    private fun cacheKey(url: String, maxWidth: Int, maxHeight: Int): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$url|$maxWidth|$maxHeight".toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun normalizeUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return when {
            trimmed.startsWith("//") -> "https:$trimmed"
            trimmed.startsWith("http://", ignoreCase = true) -> "https://" + trimmed.substring(7)
            trimmed.startsWith("https://", ignoreCase = true) -> trimmed
            else -> null
        }
    }

    fun load(
        context: Context,
        imageView: ImageView,
        rawUrl: String?,
        maxWidth: Int,
        maxHeight: Int,
        textOnly: Boolean,
        cacheOnDisk: Boolean = true,
        onLoaded: ((Boolean) -> Unit)? = null,
    ) {
        loadWithFallback(
            context = context,
            imageView = imageView,
            primaryUrl = rawUrl,
            fallbackUrl = null,
            maxWidth = maxWidth,
            maxHeight = maxHeight,
            textOnly = textOnly,
            cacheOnDisk = cacheOnDisk,
        ) { loaded, _ -> onLoaded?.invoke(loaded) }
    }

    fun loadWithFallback(
        context: Context,
        imageView: ImageView,
        primaryUrl: String?,
        fallbackUrl: String?,
        maxWidth: Int,
        maxHeight: Int,
        textOnly: Boolean,
        cacheOnDisk: Boolean,
        onLoaded: ((loaded: Boolean, usedFallback: Boolean) -> Unit)? = null,
    ) {
        val primary = normalizeUrl(primaryUrl)
        val fallback = normalizeUrl(fallbackUrl)?.takeIf { it != primary }
        if (textOnly || (primary == null && fallback == null)) {
            imageView.tag = null
            imageView.setImageDrawable(null)
            onLoaded?.invoke(false, false)
            return
        }

        val tagKey = cacheKey("${primary.orEmpty()}|${fallback.orEmpty()}", maxWidth, maxHeight)
        imageView.tag = tagKey

        val primaryKey = primary?.let { cacheKey(it, maxWidth, maxHeight) }
        val fallbackKey = fallback?.let { cacheKey(it, maxWidth, maxHeight) }

        if (primaryKey != null) {
            memoryCache.get(primaryKey)?.takeIf { !it.isRecycled }?.let { cached ->
                imageView.setImageBitmap(cached)
                onLoaded?.invoke(true, false)
                return
            }
        }
        if (primary == null && fallbackKey != null) {
            memoryCache.get(fallbackKey)?.takeIf { !it.isRecycled }?.let { cached ->
                imageView.setImageBitmap(cached)
                onLoaded?.invoke(true, true)
                return
            }
        }

        imageView.setImageDrawable(null)
        val appContext = context.applicationContext
        scope.launch {
            val result = withContext(decodeDispatcher) {
                if (primary != null && primaryKey != null) {
                    loadBitmapInternal(appContext, primary, primaryKey, maxWidth, maxHeight, cacheOnDisk)?.let {
                        return@withContext it to false
                    }
                }
                if (fallback != null && fallbackKey != null) {
                    loadBitmapInternal(appContext, fallback, fallbackKey, maxWidth, maxHeight, cacheOnDisk)?.let {
                        return@withContext it to true
                    }
                }
                null
            }
            if (imageView.tag == tagKey) {
                if (result != null && !result.first.isRecycled) {
                    imageView.setImageBitmap(result.first)
                    onLoaded?.invoke(true, result.second)
                } else {
                    onLoaded?.invoke(false, false)
                }
            }
        }
    }

    private fun loadBitmapInternal(
        context: Context,
        urlStr: String,
        key: String,
        maxWidth: Int,
        maxHeight: Int,
        cacheOnDisk: Boolean,
    ): Bitmap? {
        memoryCache.get(key)?.let { if (!it.isRecycled) return it }

        val bytes = if (cacheOnDisk) {
            val dir = cacheDir(context)
            val diskFile = File(dir, "$key.jpg")
            if (diskFile.exists() && diskFile.length() > 0L) {
                diskFile.setLastModified(System.currentTimeMillis())
                runCatching { diskFile.readBytes() }.getOrNull()
            } else {
                val downloaded = downloadBytes(urlStr)
                if (downloaded != null) {
                    runCatching {
                        FileOutputStream(diskFile).use { it.write(downloaded) }
                        evictDiskCacheIfNeeded(dir)
                    }
                }
                downloaded
            }
        } else {
            downloadBytes(urlStr)
        } ?: return null

        val decoded = decodeSampledGrayscale(bytes, maxWidth, maxHeight) ?: return null
        memoryCache.put(key, decoded)
        return decoded
    }

    private fun downloadBytes(urlStr: String): ByteArray? {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "LiveWatcher/1.0")
                setRequestProperty("Referer", "https://live.bilibili.com/")
            }
            if (conn.responseCode !in 200..299) return null
            conn.inputStream.use { it.readBytes() }
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }

    private fun decodeSampledGrayscale(
        bytes: ByteArray,
        reqWidth: Int,
        reqHeight: Int,
    ): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var inSampleSize = 1
        while (bounds.outHeight / inSampleSize > reqHeight * 2 ||
            bounds.outWidth / inSampleSize > reqWidth * 2
        ) {
            inSampleSize *= 2
        }

        val opts = BitmapFactory.Options().apply {
            this.inSampleSize = inSampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null

        val scale = minOf(
            reqWidth.toFloat() / raw.width.toFloat(),
            reqHeight.toFloat() / raw.height.toFloat(),
            1f,
        )
        val outW = maxOf(1, (raw.width * scale).toInt())
        val outH = maxOf(1, (raw.height * scale).toInt())
        val gray = Bitmap.createBitmap(outW, outH, Bitmap.Config.RGB_565)
        val canvas = Canvas(gray)
        val destRect = android.graphics.Rect(0, 0, outW, outH)
        canvas.drawBitmap(raw, null, destRect, grayscalePaint)
        if (raw !== gray) raw.recycle()
        return gray
    }

    private fun evictDiskCacheIfNeeded(dir: File) {
        val files = dir.listFiles()?.toMutableList() ?: return
        var total = files.sumOf { it.length() }
        if (total <= MAX_DISK_BYTES) return
        files.sortBy { it.lastModified() }
        for (file in files) {
            if (total <= MAX_DISK_BYTES * 3 / 4) break
            val size = file.length()
            if (file.delete()) total -= size
        }
    }

    fun cacheSizeBytes(context: Context): Long {
        val files = cacheDir(context).listFiles() ?: return 0L
        return files.sumOf { it.length() }
    }

    fun clearCache(context: Context) {
        memoryCache.evictAll()
        cacheDir(context).listFiles()?.forEach { it.delete() }
    }
}
