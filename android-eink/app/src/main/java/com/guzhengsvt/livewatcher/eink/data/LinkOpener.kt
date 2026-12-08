package com.guzhengsvt.livewatcher.eink.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.guzhengsvt.livewatcher.eink.R

internal object LinkOpener {
    private val clients = listOf("tv.danmaku.bili", "com.bilibili.app.blue", "tv.danmaku.bilibilihd")

    fun openRoom(context: Context, roomId: Long) {
        if (roomId <= 0L) return
        val deepLinks = listOf(
            "bilibili://live/$roomId",
            "bili:///?type=bililive&roomid=$roomId",
        )
        for (uri in deepLinks) {
            for (pkg in clients) {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                    .setPackage(pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (tryStart(context, intent)) return
            }
        }
        openWeb(context, "https://live.bilibili.com/$roomId")
    }

    fun openProfile(context: Context, uid: Long) {
        if (uid <= 0L) return
        for (pkg in clients) {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("bilibili://space/$uid"))
                .setPackage(pkg)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (tryStart(context, intent)) return
        }
        openWeb(context, "https://space.bilibili.com/$uid/dynamic")
    }

    fun openWeb(context: Context, url: String) {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!tryStart(context, intent)) {
            Toast.makeText(context, R.string.browser_missing, Toast.LENGTH_LONG).show()
        }
    }

    fun copyUrl(context: Context, label: String, url: String) {
        val manager = context.getSystemService(ClipboardManager::class.java)
        manager?.setPrimaryClip(ClipData.newPlainText(label, url))
        Toast.makeText(context, "已复制$label", Toast.LENGTH_SHORT).show()
    }

    private fun tryStart(context: Context, intent: Intent): Boolean = try {
        context.startActivity(intent)
        true
    } catch (_: Exception) {
        false
    }
}
