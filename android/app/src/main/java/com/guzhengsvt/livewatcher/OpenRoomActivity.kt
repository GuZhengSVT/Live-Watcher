package com.guzhengsvt.livewatcher

import android.app.Activity
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import com.guzhengsvt.livewatcher.links.BiliClients

internal class OpenRoomActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val room = intent.data?.lastPathSegment?.toLongOrNull()
        if (room != null && room > 0) open(this, room)
        finish()
    }

    companion object {
        fun pending(context: Context, room: Long): PendingIntent {
            val intent = Intent(context, OpenRoomActivity::class.java)
                .setData(Uri.parse("livewatcher://room/$room"))
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }

        fun open(context: Context, room: Long) {
            if (room <= 0) return
            if (!BiliClients.open(context, BiliClients.Target.Room, room)) {
                Toast.makeText(context, R.string.room_client_missing, Toast.LENGTH_LONG).show()
            }
        }

        fun profile(context: Context, uid: Long) {
            if (uid <= 0) return
            if (!BiliClients.open(context, BiliClients.Target.Profile, uid)) {
                Toast.makeText(context, R.string.profile_client_missing, Toast.LENGTH_LONG).show()
            }
        }
    }
}
