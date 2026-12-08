package com.guzhengsvt.livewatcher.eink.data

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationManagerCompat
import com.guzhengsvt.livewatcher.eink.R
import com.guzhengsvt.livewatcher.eink.core.Room
import com.guzhengsvt.livewatcher.eink.ui.OpenRoomActivity

internal object LiveNotifier {
    fun hasPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            NotificationManagerCompat.from(context).areNotificationsEnabled()
        }
    }

    fun postLiveAlert(context: Context, room: Room, sound: Boolean) {
        if (!hasPermission(context)) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val id = if (sound) "live" else "live-silent"
        val channelName = context.getString(if (sound) R.string.alert_sound else R.string.alert_silent)
        val importance = if (sound) {
            NotificationManager.IMPORTANCE_DEFAULT
        } else {
            NotificationManager.IMPORTANCE_LOW
        }
        manager.createNotificationChannel(NotificationChannel(id, channelName, importance))
        val notice = Notification.Builder(context, id)
            .setSmallIcon(R.drawable.ic_live_notification)
            .setContentTitle("${room.displayName} 开播了")
            .setContentText(room.displayTitle)
            .setContentIntent(OpenRoomActivity.pending(context, room.id))
            .setAutoCancel(true)
            .build()
        manager.notify(room.uid.toString(), 1, notice)
    }
}
