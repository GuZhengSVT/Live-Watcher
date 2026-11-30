package com.guzhengsvt.livewatcher

import android.app.Activity
import android.app.PendingIntent
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast

internal class OpenRoomActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val room = intent.data?.lastPathSegment?.toLongOrNull()
        if (room != null && room > 0) open(this, room)
        finish()
    }

    companion object {
        private val clients = listOf("tv.danmaku.bili", "com.bilibili.app.blue", "tv.danmaku.bilibilihd")

        fun pending(context: Context, room: Long): PendingIntent {
            val intent = Intent(context, OpenRoomActivity::class.java)
                .setData(Uri.parse("livewatcher://room/$room"))
            return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        }

        fun open(context: Context, room: Long) {
            if (room <= 0) return
            for (uri in listOf("bilibili://live/$room", "bili:///?type=bililive&roomid=$room")) {
                for (client in clients) {
                    val intent = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
                        .setPackage(client)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    try {
                        context.startActivity(intent)
                        return
                    } catch (_: ActivityNotFoundException) {
                        // Try the next installed client / route.
                    } catch (_: SecurityException) {
                        // This client does not export the route.
                    }
                }
            }
            Toast.makeText(context, R.string.bilibili_missing, Toast.LENGTH_LONG).show()
        }

        fun profile(context: Context, uid: Long) {
            for (client in clients) {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("bilibili://space/$uid"))
                    .setPackage(client)
                try {
                    context.startActivity(intent)
                    return
                } catch (_: ActivityNotFoundException) {
                    // Try the next installed client.
                } catch (_: SecurityException) {
                    // This client does not export the route.
                }
            }
            Toast.makeText(context, R.string.bilibili_missing, Toast.LENGTH_LONG).show()
        }
    }
}
