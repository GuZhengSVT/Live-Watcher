package com.guzhengsvt.livewatcher.links

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri

internal object BiliClients {
    private val official = listOf("tv.danmaku.bili", "com.bilibili.app.blue", "tv.danmaku.bilibilihd")
    private const val BILIPAI = "com.android.purebilibili"
    private const val KEY = "preferred_package"
    const val TITLE = "B 站链接打开方式"
    private const val AUTO = "自动（官方客户端优先）"

    private fun prefs(context: Context) =
        context.getSharedPreferences("bili_clients", Context.MODE_PRIVATE)

    fun preferred(context: Context): String? = prefs(context).getString(KEY, null)

    fun select(context: Context, packageName: String?) {
        prefs(context).edit().putString(KEY, packageName).apply()
    }

    fun label(context: Context, packageName: String?): String {
        if (packageName == null) return AUTO
        val pm = context.packageManager
        return try {
            val app = pm.getApplicationInfo(packageName, 0)
            if (packageName == BILIPAI) "BiliPai" else pm.getApplicationLabel(app).toString()
        } catch (_: PackageManager.NameNotFoundException) {
            "客户端不可用，已自动回退"
        }
    }

    data class Option(val packageName: String?, val title: String)

    // Discover each link type independently. The sample IDs never leave PackageManager.
    fun options(context: Context): List<Option> {
        val rooms = routes(context, Target.Room, 1L).keys
        val profiles = routes(context, Target.Profile, 1L).keys
        return listOf(Option(null, AUTO)) + (rooms + profiles).map { pkg ->
            val suffix = when {
                pkg !in rooms -> "（仅个人空间）"
                pkg !in profiles -> "（仅直播间）"
                else -> ""
            }
            Option(pkg, label(context, pkg) + suffix)
        }
    }

    enum class Target(val host: String) { Room("live"), Profile("space") }

    private fun routes(context: Context, target: Target, id: Long): Map<String, List<Uri>> {
        val web = Uri.parse("https://${target.host}.bilibili.com/$id")
        val clients = mutableMapOf<String, MutableList<Uri>>()
        val flags = PackageManager.MATCH_DEFAULT_ONLY or PackageManager.MATCH_ALL

        fun collect(uri: Uri, packageName: String? = null) {
            val intent = Intent(Intent.ACTION_VIEW, uri).setPackage(packageName)
            for (match in context.packageManager.queryIntentActivities(intent, flags)) {
                // Generic browsers only match the scheme, not a Bilibili host.
                val category = match.match and IntentFilter.MATCH_CATEGORY_MASK
                if (uri == web && category < IntentFilter.MATCH_CATEGORY_HOST) continue
                if (!match.activityInfo.exported) continue
                val pkg = match.activityInfo.packageName
                val routes = clients.getOrPut(pkg) { mutableListOf() }
                if (uri in routes) continue
                // Prefer a matching web domain over a broad third-party scheme handler.
                if (uri == web && pkg !in official) routes.add(0, uri) else routes.add(uri)
            }
        }

        collect(Uri.parse("bilibili://${target.host}/$id"))
        if (target == Target.Room) collect(Uri.parse("bili:///?type=bililive&roomid=$id"))
        collect(web)
        // Android can omit unverified domains from implicit HTTPS results, even with MATCH_ALL.
        for (pkg in clients.keys + BILIPAI + listOfNotNull(preferred(context))) {
            if (pkg !in official && web !in clients[pkg].orEmpty()) collect(web, pkg)
        }
        return clients
    }

    fun open(context: Context, target: Target, id: Long): Boolean {
        if (id <= 0L) return false
        val clients = routes(context, target, id)
        val order = listOfNotNull(preferred(context)) + official + BILIPAI + clients.keys
        for (pkg in order.distinct()) {
            for (uri in clients[pkg].orEmpty()) {
                val intent = Intent(Intent.ACTION_VIEW, uri)
                    .setPackage(pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    context.startActivity(intent)
                    return true
                } catch (_: ActivityNotFoundException) {
                    // The app may have changed since the query.
                } catch (_: SecurityException) {
                    // Try the next accessible route.
                }
            }
        }
        return false
    }
}
