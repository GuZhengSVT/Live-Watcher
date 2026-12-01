package com.guzhengsvt.livewatcher

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.util.Log
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import java.io.File
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

internal val wire = Json { ignoreUnknownKeys = true }

@Serializable
internal data class Room(
    val uid: Long,
    @SerialName("room_id") val id: Long,
    @SerialName("uname") val name: String = "",
    val title: String = "",
    @SerialName("live_status") val status: Int = 0,
    @SerialName("area_v2_parent_name") val category: String = "",
    @SerialName("area_v2_name") val subcategory: String = "",
    val face: String? = null,
    val signature: String? = null,
    val keyframe: String? = null,
    val cover: String? = null,
    val onlineRankCount: Int? = null,
) {
    val isLive get() = status == 1
    val displayName get() = name.ifBlank { "UID $uid" }
    val displayTitle get() = title.ifBlank { "${displayName}的直播间" }
    val audience get() = "同接 ${onlineRankCount?.let { "%,d".format(it) } ?: "—"}"
}

@Serializable
internal data class Channel(
    val room: Room,
    val alerts: Boolean = true,
    val unavailable: Boolean = false,
    val categoryRules: CategoryRules? = null,
)

@Serializable
internal data class Appearance(
    val mode: String = "system",
    val palette: String = "mint",
    val fontSize: Double = 14.0,
)

@Serializable
internal data class CategoryRules(
    val defaultAllowed: Boolean = true,
    val groups: Map<Int, Boolean> = emptyMap(),
    val subgroups: Map<Int, Map<Int, Boolean>> = emptyMap(),
) {
    fun allows(group: Int, subgroup: Int? = null) =
        subgroup?.let { subgroups[group]?.get(it) } ?: groups[group] ?: defaultAllowed
}

@Serializable
internal data class Preferences(
    val interval: Int = 60,
    val alerts: Boolean = true,
    val sound: Boolean = true,
    val categories: Set<Int>? = null,
    val categoryRules: CategoryRules? = null,
    val appearance: Appearance = Appearance(),
) {
    val effectiveRules get() = categoryRules
        ?: categories?.let { CategoryRules(false, it.associateWith { true }) }
        ?: CategoryRules()
}

@Serializable
internal data class Station(
    val channels: List<Channel> = emptyList(),
    val preferences: Preferences = Preferences(),
    val lastCheck: Double? = null,
) {
    val live get() = channels.filter { it.room.isLive && !it.unavailable }
    val checkedAt get() = lastCheck?.let { Instant.ofEpochSecond((it + 978307200).toLong()) }
}

@Serializable
internal data class Area(val id: Int, val name: String, val children: List<Area> = emptyList())

@Serializable
internal data class Feed(
    val id: String, val name: String, val url: String, val uid: Long?, val visible: Boolean,
)

@Serializable
internal data class Event(
    val title: String, val source: String, val date: String, val time: String,
    val ended: Boolean, val ongoing: Boolean,
)

@Serializable
internal data class Timeline(
    val label: String = "", val feeds: List<Feed> = emptyList(), val entries: List<Event> = emptyList(),
)

@Serializable
internal data class CoreResponse(
    val station: Station? = null,
    val data: JsonElement? = null,
    val events: List<Room> = emptyList(),
    val issue: String? = null,
    val error: String? = null,
)

internal object NativeCore {
    init { System.loadLibrary("livewatcher_android") }
    external fun call(directory: String, payload: String): String
}

internal object Repository {
    private val lock = Mutex()
    private val state = MutableStateFlow(Station())
    val station = state.asStateFlow()
    private var detectionAttempt = 0L

    fun storage(context: Context) = File(context.filesDir, "live-watcher")

    suspend fun run(context: Context, command: JsonObject): CoreResponse =
        withContext(Dispatchers.IO) { lock.withLock { execute(context.applicationContext, command) } }

    suspend fun refresh(context: Context, force: Boolean): CoreResponse =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val now = android.os.SystemClock.elapsedRealtime()
                if (!force && detectionAttempt != 0L &&
                    now - detectionAttempt < state.value.preferences.interval * 1000L
                ) return@withLock CoreResponse()
                detectionAttempt = now
                execute(context.applicationContext, command("refresh"))
            }
        }

    private fun execute(context: Context, command: JsonObject): CoreResponse {
        val response = try {
            wire.decodeFromString<CoreResponse>(NativeCore.call(storage(context).path, command.toString()))
        } catch (error: Exception) {
            CoreResponse(error = "读取Live Watcher数据失败 · ${error.message.orEmpty()}")
        }
        val next = response.station ?: return response
        val previous = state.value
        if (previous.channels.isEmpty() && next.channels.size == 1 && command["action"] == JsonPrimitive("follow")) {
            detectionAttempt = android.os.SystemClock.elapsedRealtime()
        }
        state.value = next
        response.events.forEach { postLiveAlert(context, it, next.preferences.sound) }
        if (previous.channels != next.channels) LiveWidget.refreshAll(context)
        return response
    }

    fun cachedStation(context: Context): Station =
        runCatching { wire.decodeFromString<Station>(File(storage(context), "station.json").readText()) }
            .getOrDefault(Station())
}

internal fun command(action: String, vararg pairs: Pair<String, JsonElement>) = buildJsonObject {
    put("action", JsonPrimitive(action))
    pairs.forEach { (key, value) -> put(key, value) }
}

// WorkManager is initialized in the app's default process, separate from the widget provider.
internal class WidgetRefreshReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val station = Repository.cachedStation(app)
                if (station.channels.isNotEmpty()) WatchWorker.scheduleFromWidget(app, station)
            } catch (error: Exception) {
                Log.w("LiveWatcher", "Could not schedule the widget refresh", error)
            } finally {
                pending.finish()
            }
        }
    }
}

internal class WatchWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val refresh = Repository.refresh(applicationContext, force = false)
        val feeds = Repository.run(applicationContext, command("refreshFeeds", "force" to JsonPrimitive(false)))
        return if (refresh.error != null || refresh.issue != null || feeds.error != null || feeds.issue != null) {
            Result.retry()
        } else {
            Result.success()
        }
    }

    companion object {
        private const val PeriodicRefresh = "live-watcher-refresh"
        private const val WidgetRefresh = "live-watcher-widget-refresh"
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(
            context: Context,
            station: Station,
            hasFeeds: Boolean? = null,
            policy: ExistingPeriodicWorkPolicy = ExistingPeriodicWorkPolicy.UPDATE,
        ): Operation {
            val manager = WorkManager.getInstance(context)
            if (station.channels.isEmpty() && hasFeeds == false) {
                return manager.cancelUniqueWork(PeriodicRefresh)
            }
            val minutes = if (station.channels.isEmpty()) 30L else maxOf(15L, (station.preferences.interval + 59L) / 60)
            val request = PeriodicWorkRequestBuilder<WatchWorker>(minutes, TimeUnit.MINUTES)
                .setInitialDelay(minutes, TimeUnit.MINUTES)
                .setConstraints(network)
                .build()
            return manager.enqueueUniquePeriodicWork(PeriodicRefresh, policy, request)
        }

        suspend fun scheduleFromWidget(context: Context, station: Station) {
            schedule(context, station, policy = ExistingPeriodicWorkPolicy.KEEP).await()
            val request = OneTimeWorkRequestBuilder<WatchWorker>().setConstraints(network).build()
            WorkManager.getInstance(context).enqueueUniqueWork(WidgetRefresh, ExistingWorkPolicy.KEEP, request).await()
        }
    }
}

private fun postLiveAlert(context: Context, room: Room, sound: Boolean) {
    if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
    val manager = context.getSystemService(NotificationManager::class.java)
    val id = if (sound) "live" else "live-silent"
    val channel = NotificationChannel(id, context.getString(if (sound) R.string.alert_sound else R.string.alert_silent),
        if (sound) NotificationManager.IMPORTANCE_DEFAULT else NotificationManager.IMPORTANCE_LOW)
    manager.createNotificationChannel(channel)
    val notice = Notification.Builder(context, id)
        .setSmallIcon(R.drawable.ic_live_notification)
        .setContentTitle("${room.displayName} 开播了")
        .setContentText(room.displayTitle)
        .setContentIntent(OpenRoomActivity.pending(context, room.id))
        .setAutoCancel(true)
        .build()
    manager.notify(room.uid.toString(), 1, notice)
}
