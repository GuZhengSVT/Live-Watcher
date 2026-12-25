package com.guzhengsvt.livewatcher.eink.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import com.guzhengsvt.livewatcher.links.BiliClients
import com.guzhengsvt.livewatcher.eink.R

internal object LinkOpener {
    fun openRoom(context: Context, roomId: Long) {
        if (roomId <= 0L) return
        if (!BiliClients.open(context, BiliClients.Target.Room, roomId)) {
            openWeb(context, "https://live.bilibili.com/$roomId")
        }
    }

    fun openProfile(context: Context, uid: Long) {
        if (uid <= 0L) return
        if (!BiliClients.open(context, BiliClients.Target.Profile, uid)) {
            openWeb(context, "https://space.bilibili.com/$uid/dynamic")
        }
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
