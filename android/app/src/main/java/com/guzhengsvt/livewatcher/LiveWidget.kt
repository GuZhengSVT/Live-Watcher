package com.guzhengsvt.livewatcher

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.appwidget.AppWidgetProviderInfo
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.util.AtomicFile
import android.util.TypedValue
import android.view.View
import android.widget.RemoteViews
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

internal enum class MaterialStyle(val label: String) {
    Solid("纯色"), Frosted("高斯模糊"), Glass("液态玻璃");

    companion object {
        private fun file(context: Context) = AtomicFile(File(context.filesDir, "widget-material"))
        fun read(context: Context) = runCatching { valueOf(file(context).readFully().decodeToString()) }
            .getOrDefault(Glass)

        fun save(context: Context, value: MaterialStyle) {
            val storage = file(context)
            val stream = storage.startWrite()
            try {
                stream.write(value.name.encodeToByteArray())
                storage.finishWrite(stream)
            } catch (error: Exception) {
                storage.failWrite(stream)
                throw error
            }
        }
    }
}

internal enum class WidgetSize(val label: String, val provider: Class<out LiveWidget>) {
    Compact("2×2", CompactWidget::class.java),
    Wide("4×2", WideWidget::class.java),
    Large("4×4", LargeWidget::class.java),
}

internal data class WidgetCatalog(val sizes: Set<WidgetSize>, val canPin: Boolean)

internal class CompactWidget : LiveWidget(1)
internal class WideWidget : LiveWidget(2)
internal class LargeWidget : LiveWidget(4)

internal abstract class LiveWidget(private val pageSize: Int) : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, javaClass))
        when (intent.action) {
            Redraw -> update(context, manager, ids)
            Page -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
                if (id in ids) update(context, manager, intArrayOf(id), intent.getIntExtra("delta", 0))
            }
            else -> super.onReceive(context, intent)
        }
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        if (ids.isEmpty()) return
        context.sendBroadcast(Intent(context, WidgetRefreshReceiver::class.java))
        update(context, manager, ids)
    }

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) =
        update(context, manager, intArrayOf(id))

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val editor = pages(context).edit()
        appWidgetIds.forEach {
            requests.remove(it)
            editor.remove(it.toString())
        }
        editor.apply()
    }

    private data class WidgetPage(
        val index: Int, val count: Int, val height: Int, val rooms: List<Room>,
    )

    private fun update(context: Context, manager: AppWidgetManager, ids: IntArray, delta: Int = 0) {
        if (ids.isEmpty()) return
        val station = Repository.cachedStation(context)
        val live = station.live
        val pages = pages(context)
        val pending = goAsync()
        val token = Any()
        val visible = ids.associateWith { id ->
            val height = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
            val limit = if (pageSize == 4 && height >= 265) 5 else pageSize
            val count = (live.size + limit - 1) / limit
            val last = (count - 1).coerceAtLeast(0)
            val key = id.toString()
            val previous = pages.getInt(key, 0)
            val index = (previous.coerceIn(0, last) + delta).coerceIn(0, last)
            if (index != previous) pages.edit().putInt(key, index).apply()
            requests[id] = token
            WidgetPage(index, count, height, live.drop(index * limit).take(limit).map(Channel::room))
        }
        updates.launch {
            try {
                val avatars = WidgetAvatars.load(context, visible.values.flatMap { it.rooms })
                for ((id, page) in visible) {
                    if (requests.remove(id, token)) {
                        render(context, manager, id, station, live.size, page, avatars)
                    }
                }
            } finally {
                pending?.finish()
            }
        }
    }

    private fun render(
        context: Context, manager: AppWidgetManager, id: Int, station: Station,
        total: Int, page: WidgetPage, avatars: Map<Long, Bitmap>,
    ) {
        val views = RemoteViews(context.packageName, R.layout.widget_station)
        val style = MaterialStyle.read(context)
        if (style != MaterialStyle.Solid) views.setImageViewBitmap(R.id.widget_art, WidgetArtwork.get(style))

        val compact = pageSize == 1
        val empty = page.rooms.isEmpty()
        if (compact) {
            views.setViewLayoutHeight(R.id.widget_header, 20f, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutWidth(R.id.widget_aster, 13f, TypedValue.COMPLEX_UNIT_DIP)
            views.setViewLayoutHeight(R.id.widget_aster, 13f, TypedValue.COMPLEX_UNIT_DIP)
            views.setTextViewTextSize(R.id.widget_heading, TypedValue.COMPLEX_UNIT_SP, 12f)
        }
        views.setImageViewResource(R.id.widget_aster, if (empty) R.drawable.widget_live_muted else R.drawable.widget_aster)
        views.setTextViewText(
            R.id.widget_heading,
            context.getString(
                when {
                    empty -> R.string.app_name
                    compact -> R.string.widget_heading_compact
                    else -> R.string.widget_heading_live
                }
            ),
        )
        val home = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val primary = page.rooms.singleOrNull()?.let { OpenRoomActivity.pending(context, it.id) }
        if (compact || empty) views.setOnClickPendingIntent(android.R.id.background, if (compact) primary ?: home else home)
        views.setOnClickPendingIntent(R.id.widget_heading, if (compact) primary ?: home else home)
        views.setOnClickPendingIntent(R.id.widget_empty, home)
        views.setTextViewText(R.id.widget_empty_title, context.getString(
            if (station.channels.isEmpty()) R.string.widget_no_channels else R.string.widget_no_live,
        ))
        views.setViewVisibility(R.id.widget_empty, if (empty) View.VISIBLE else View.GONE)
        views.setViewVisibility(R.id.widget_rooms, if (empty) View.GONE else View.VISIBLE)
        views.setViewVisibility(R.id.widget_total, if (!compact && total > 0) View.VISIBLE else View.GONE)
        views.setTextViewText(R.id.widget_total, context.getString(R.string.widget_live_short, total))
        if (page.count > 1) setPager(context, views, id, page, compact)

        views.removeAllViews(R.id.widget_rooms)
        val featuredWide = pageSize == 2 && page.rooms.size == 1
        for (room in page.rooms) {
            val layout = when {
                compact -> R.layout.widget_room_compact
                featuredWide -> R.layout.widget_room_featured
                else -> R.layout.widget_room
            }
            val row = RemoteViews(context.packageName, layout)
            row.setTextViewText(R.id.widget_title, room.displayTitle)
            val detail = if (featuredWide) {
                listOf(room.displayName, room.subcategory).filter { it.isNotBlank() }.joinToString(" · ")
            } else {
                room.displayName
            }
            row.setTextViewText(R.id.widget_detail, detail)
            row.setTextViewText(R.id.widget_audience, room.audience)
            row.setTextViewText(R.id.widget_initial, room.displayName.take(1))
            avatars[room.uid]?.let {
                row.setImageViewBitmap(R.id.widget_avatar, it)
                row.setViewVisibility(R.id.widget_avatar, View.VISIBLE)
                row.setViewVisibility(R.id.widget_initial, View.GONE)
            }
            if (featuredWide) {
                row.setViewLayoutWidth(R.id.widget_avatar_slot, 46f, TypedValue.COMPLEX_UNIT_DIP)
                row.setViewLayoutHeight(R.id.widget_avatar_slot, 46f, TypedValue.COMPLEX_UNIT_DIP)
            } else if (pageSize == 4) {
                row.setViewLayoutWidth(R.id.widget_avatar_slot, 38f, TypedValue.COMPLEX_UNIT_DIP)
                row.setViewLayoutHeight(R.id.widget_avatar_slot, 38f, TypedValue.COMPLEX_UNIT_DIP)
                row.setTextViewTextSize(R.id.widget_title, TypedValue.COMPLEX_UNIT_SP, 14.5f)
                row.setTextViewTextSize(R.id.widget_detail, TypedValue.COMPLEX_UNIT_SP, 12f)
                row.setTextViewTextSize(R.id.widget_audience, TypedValue.COMPLEX_UNIT_SP, 12f)
            }
            if (compact && page.count > 1 && page.height < 135) {
                row.setInt(R.id.widget_title, "setMaxLines", 1)
            }
            row.setOnClickPendingIntent(R.id.widget_room, OpenRoomActivity.pending(context, room.id))
            views.addView(R.id.widget_rooms, row)
        }
        manager.updateAppWidget(id, views)
    }

    private fun setPager(context: Context, views: RemoteViews, id: Int, page: WidgetPage, compact: Boolean) {
        val group = if (compact) R.id.widget_footer_pager else R.id.widget_header_pager
        val marker = if (compact) R.id.widget_footer_page else R.id.widget_header_page
        val previous = if (compact) R.id.widget_footer_prev else R.id.widget_header_prev
        val next = if (compact) R.id.widget_footer_next else R.id.widget_header_next
        views.setViewVisibility(group, View.VISIBLE)
        views.setTextViewText(marker, context.getString(R.string.widget_page, page.index + 1, page.count))
        views.setViewVisibility(previous, if (page.index > 0) View.VISIBLE else View.INVISIBLE)
        views.setViewVisibility(next, if (page.index + 1 < page.count) View.VISIBLE else View.INVISIBLE)
        views.setOnClickPendingIntent(previous, pageIntent(context, id, -1))
        views.setOnClickPendingIntent(next, pageIntent(context, id, 1))
    }

    private fun pageIntent(context: Context, id: Int, delta: Int): PendingIntent {
        val intent = Intent(context, javaClass)
            .setAction(Page)
            .setData(Uri.parse("livewatcher://widget/$id/$delta"))
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra("delta", delta)
        return PendingIntent.getBroadcast(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun pages(context: Context) = context.getSharedPreferences("widget-pages", Context.MODE_PRIVATE)

    companion object {
        private const val Redraw = "com.guzhengsvt.livewatcher.REDRAW_WIDGET"
        private const val Page = "com.guzhengsvt.livewatcher.PAGE_WIDGET"
        private val updates = CoroutineScope(SupervisorJob() + Dispatchers.Main)
        private val requests = mutableMapOf<Int, Any>()

        fun refreshAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            for (size in WidgetSize.entries) {
                val component = ComponentName(context, size.provider)
                if (manager.getAppWidgetIds(component).isNotEmpty()) {
                    context.sendBroadcast(Intent(Redraw).setComponent(component))
                }
            }
        }

        fun catalog(context: Context): WidgetCatalog {
            val manager = AppWidgetManager.getInstance(context) ?: return WidgetCatalog(emptySet(), false)
            val registered = manager.getInstalledProvidersForPackage(context.packageName, Process.myUserHandle())
                .map { it.provider }.toSet()
            val sizes = WidgetSize.entries.filter { ComponentName(context, it.provider) in registered }.toSet()
            return WidgetCatalog(sizes, manager.isRequestPinAppWidgetSupported)
        }

        fun publishPreviews(context: Context) {
            if (Build.VERSION.SDK_INT < 35) return
            val manager = AppWidgetManager.getInstance(context) ?: return
            val preview = RemoteViews(context.packageName, R.layout.widget_preview)
            for (size in WidgetSize.entries) {
                try {
                    manager.setWidgetPreview(ComponentName(context, size.provider), AppWidgetProviderInfo.WIDGET_CATEGORY_HOME_SCREEN, preview)
                } catch (error: IllegalArgumentException) {
                    android.util.Log.w("LiveWatcher", "Widget preview unavailable for ${size.label}", error)
                } catch (error: SecurityException) {
                    android.util.Log.w("LiveWatcher", "Widget preview unavailable for ${size.label}", error)
                }
            }
        }

        fun pin(context: Context, size: WidgetSize): Boolean {
            val manager = AppWidgetManager.getInstance(context) ?: return false
            if (!manager.isRequestPinAppWidgetSupported) return false
            val preview = Bundle().apply {
                putParcelable(AppWidgetManager.EXTRA_APPWIDGET_PREVIEW, RemoteViews(context.packageName, R.layout.widget_preview))
            }
            return manager.requestPinAppWidget(ComponentName(context, size.provider), preview, null)
        }
    }
}

// The launcher owns the real backdrop. The widget can blur and bend its own artwork.
private object WidgetArtwork {
    private val cache = mutableMapOf<MaterialStyle, Bitmap>()

    fun get(style: MaterialStyle): Bitmap = cache.getOrPut(style) {
        val side = 144
        val result = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.maskFilter = BlurMaskFilter(17f, BlurMaskFilter.Blur.NORMAL)
        paint.color = 0x16FFFFFF
        canvas.drawOval(RectF(-20f, -58f, 169f, 93f), paint)
        paint.color = 0x16000000
        canvas.drawOval(RectF(-20f, 105f, 165f, 206f), paint)
        paint.maskFilter = null
        if (style == MaterialStyle.Glass) {
            val image = result.copy(Bitmap.Config.ARGB_8888, false)
            val lens = RectF(65f, -28f, 126f, 198f)
            canvas.rotate(-24f, 72f, 72f)
            paint.shader = BitmapShader(image, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
                setLocalMatrix(Matrix().apply {
                    setScale(1.22f, 1.05f, 83f, 72f)
                    postTranslate(5f, 0f)
                })
            }
            canvas.drawRoundRect(lens, 35f, 35f, paint)
            paint.shader = LinearGradient(8f, 135f, 132f, 10f,
                intArrayOf(0x00FFFFFF, 0x12FFFFFF, 0x00FFFFFF),
                floatArrayOf(0f, .57f, 1f), Shader.TileMode.CLAMP)
            canvas.drawRoundRect(lens, 35f, 35f, paint)
            paint.shader = null
            image.recycle()
        }
        result
    }
}
