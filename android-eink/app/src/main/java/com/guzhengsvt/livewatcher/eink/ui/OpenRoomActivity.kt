package com.guzhengsvt.livewatcher.eink.ui

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import com.guzhengsvt.livewatcher.eink.data.LinkOpener

internal class OpenRoomActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val room = intent.data?.lastPathSegment?.toLongOrNull()
        if (room != null && room > 0L) {
            LinkOpener.openRoom(this, room)
        }
        finish()
    }

    companion object {
        fun pending(context: Context, roomId: Long): PendingIntent {
            val intent = Intent(context, OpenRoomActivity::class.java)
                .setData(Uri.parse("livewatcher://room/$roomId"))
            return PendingIntent.getActivity(
                context,
                roomId.hashCode(),
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
        }
    }
}
