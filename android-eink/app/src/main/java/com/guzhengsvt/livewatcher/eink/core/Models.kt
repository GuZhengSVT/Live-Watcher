package com.guzhengsvt.livewatcher.eink.core

import java.net.URI
import java.time.Instant
import java.util.Locale
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@OptIn(ExperimentalSerializationApi::class)
internal val wireJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    explicitNulls = false
}

@OptIn(ExperimentalSerializationApi::class)
internal val prettyWireJson = Json(wireJson) {
    prettyPrint = true
}

internal const val SWIFT_REFERENCE_UNIX: Double = 978_307_200.0

internal fun swiftNow(): Double =
    System.currentTimeMillis().toDouble() / 1000.0 - SWIFT_REFERENCE_UNIX

internal fun swiftToInstant(swiftSeconds: Double): Instant {
    val unixMillis = ((swiftSeconds + SWIFT_REFERENCE_UNIX) * 1000.0).toLong()
    return Instant.ofEpochMilli(unixMillis)
}

internal fun swiftElapsed(swiftSeconds: Double): Double =
    System.currentTimeMillis().toDouble() / 1000.0 - (swiftSeconds + SWIFT_REFERENCE_UNIX)

internal class WatchException(message: String) : Exception(message)

internal fun nonBlankOrNull(text: String?): String? =
    text?.trim()?.takeIf { it.isNotEmpty() }

/**
 * Locale-independent port of shared/rust/src/model.rs::natural_cmp.
 */
internal fun naturalCmp(left: String, right: String): Int {
    val a = left.lowercase(Locale.ROOT)
    val b = right.lowercase(Locale.ROOT)
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca in '0'..'9' && cb in '0'..'9') {
            val aStart = i
            val bStart = j
            while (i < a.length && a[i] in '0'..'9') i++
            while (j < b.length && b[j] in '0'..'9') j++
            val aTrim = a.substring(aStart, i).trimStart('0').ifEmpty { "0" }
            val bTrim = b.substring(bStart, j).trimStart('0').ifEmpty { "0" }
            val lenCmp = aTrim.length.compareTo(bTrim.length)
            if (lenCmp != 0) return lenCmp
            val strCmp = aTrim.compareTo(bTrim)
            if (strCmp != 0) return strCmp
            continue
        }
        val charCmp = ca.compareTo(cb)
        if (charCmp != 0) return charCmp
        i++
        j++
    }
    return a.length.compareTo(b.length)
}

@Serializable
internal data class Room(
    val uid: Long,
    @SerialName("room_id") val id: Long,
    @SerialName("uname") val name: String = "",
    val title: String = "",
    @SerialName("live_status") val status: Int = 0,
    @SerialName("live_time") val started: Long = 0,
    @SerialName("area_v2_parent_id") val categoryId: Int = 0,
    @SerialName("area_v2_parent_name") val category: String = "",
    @SerialName("area_v2_name") val subcategory: String = "",
    val face: String? = null,
    val signature: String? = null,
    val keyframe: String? = null,
    val cover: String? = null,
    @SerialName("area_v2_id") val subcategoryId: Int? = null,
    val onlineRankCount: Int? = null,
) {
    val isLive: Boolean get() = status == 1
    val statusLabel: String
        get() = when (status) {
            0 -> "未开播"
            1 -> "直播中"
            2 -> "轮播中"
            else -> "状态未知"
        }
    val displayName: String get() = name.trim().ifEmpty { "UID $uid" }
    val displayTitle: String get() = title.ifEmpty { "${displayName}的直播间" }
    val audienceCount: String get() = onlineRankCount?.let { "%,d".format(Locale.US, it) } ?: "—"
    val audience: String get() = "同接 $audienceCount"
    val webUrl: String get() = "https://live.bilibili.com/$id"
    val dynamicUrl: String get() = "https://space.bilibili.com/$uid/dynamic"

    fun liveDuration(nowEpochSec: Long = Instant.now().epochSecond): String? {
        val seconds = nowEpochSec - started
        if (!isLive || started <= 0 || seconds < 0 || seconds >= 7 * 86400) return null
        val minutes = (seconds / 60).toInt()
        if (minutes < 1) return "刚刚开播"
        if (minutes < 60) return "已播 $minutes 分钟"
        val hours = minutes / 60
        val rest = minutes % 60
        return if (rest == 0) "已播 $hours 小时" else "已播 $hours 小时 $rest 分"
    }

    fun liveMeta(includingViewers: Boolean, nowEpochSec: Long = Instant.now().epochSecond): String? {
        val parts = buildList {
            subcategory.ifBlank { category }.takeIf { it.isNotBlank() }?.let(::add)
            if (includingViewers) add(audience)
            liveDuration(nowEpochSec)?.let(::add)
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
    }
}

@Serializable
internal data class CategoryRules(
    val defaultAllowed: Boolean = true,
    val groups: Map<Int, Boolean> = emptyMap(),
    val subgroups: Map<Int, Map<Int, Boolean>> = emptyMap(),
) {
    fun allows(group: Int, subgroup: Int? = null): Boolean {
        if (subgroup != null) {
            subgroups[group]?.get(subgroup)?.let { return it }
        }
        return groups[group] ?: defaultAllowed
    }

    fun withGroup(id: Int, allowed: Boolean): CategoryRules {
        val nextGroups = groups.toMutableMap().apply { put(id, allowed) }
        val nextSubgroups = subgroups.toMutableMap().apply { remove(id) }
        return copy(groups = nextGroups, subgroups = nextSubgroups)
    }

    fun withSubgroup(id: Int, group: Int, allowed: Boolean): CategoryRules {
        val nextSubgroups = subgroups.toMutableMap()
        if (allowed == allows(group, null)) {
            val map = nextSubgroups[group]?.toMutableMap()
            if (map != null) {
                map.remove(id)
                if (map.isEmpty()) nextSubgroups.remove(group) else nextSubgroups[group] = map
            }
        } else {
            val map = nextSubgroups[group]?.toMutableMap() ?: mutableMapOf()
            map[id] = allowed
            nextSubgroups[group] = map
        }
        return copy(subgroups = nextSubgroups)
    }

    fun hasSubgroupOverrides(area: LiveArea): Boolean {
        val groupAllowed = allows(area.id)
        return area.children.any { allows(area.id, it.id) != groupAllowed }
    }
}

@Serializable
internal data class Channel(
    val room: Room,
    val alerts: Boolean = true,
    val checked: Double = 0.0,
    val unavailable: Boolean = false,
    val categoryRules: CategoryRules? = null,
    val awaitingFirstCheck: Boolean? = null,
) {
    val id: Long get() = room.uid
    val isLiveNow: Boolean get() = !unavailable && room.isLive
    val statusText: String get() = if (unavailable) "暂未获取状态" else room.statusLabel
    val cleanSignature: String? get() = room.signature?.trim()?.takeIf { it.isNotEmpty() }
    val tileCaption: String
        get() = when {
            unavailable -> "暂未获取状态"
            room.status == 2 -> "轮播中"
            else -> cleanSignature ?: room.statusLabel
        }
    val checkedAt: Instant? get() = checked.takeIf { it > 0.0 }?.let(::swiftToInstant)

    /**
     * Exact port of shared/rust/src/model.rs::Channel::update.
     */
    fun update(latest: Room, at: Double, preferences: Preferences): Pair<Channel, Boolean> {
        val newSession = awaitingFirstCheck != true &&
            latest.isLive &&
            (!room.isLive || (latest.started > 0 && room.started > 0 && latest.started != room.started))

        var merged = latest
        if (nonBlankOrNull(latest.name) == null) {
            merged = merged.copy(name = room.name)
        }
        if (nonBlankOrNull(latest.face) == null) {
            merged = merged.copy(face = room.face)
        }
        if (nonBlankOrNull(latest.signature) == null) {
            merged = merged.copy(signature = room.signature ?: latest.signature)
        }
        if (!latest.isLive || nonBlankOrNull(latest.keyframe) == null) {
            merged = merged.copy(keyframe = null)
        }
        if (!latest.isLive) {
            merged = merged.copy(onlineRankCount = null)
        }

        val updated = copy(
            room = merged,
            checked = at,
            unavailable = false,
            awaitingFirstCheck = null,
        )
        val shouldAlert = newSession &&
            alerts &&
            preferences.allows(latest.categoryId, latest.subcategoryId, categoryRules)
        return updated to shouldAlert
    }
}

@Serializable
internal data class Appearance(
    val fontSize: Double = 14.0,
    val mode: String = "system",
    val palette: String = "mint",
)

@Serializable
internal data class Preferences(
    val interval: Int = 60,
    val alerts: Boolean = true,
    val sound: Boolean = true,
    val categories: Set<Int>? = null,
    val categoryRules: CategoryRules? = null,
    val appearance: Appearance = Appearance(),
) {
    val effectiveRules: CategoryRules
        get() = categoryRules
            ?: categories?.let { CategoryRules(defaultAllowed = false, groups = it.associateWith { true }) }
            ?: CategoryRules()

    fun withEffectiveRules(rules: CategoryRules): Preferences =
        copy(categoryRules = rules, categories = null)

    fun allows(group: Int, subgroup: Int? = null, overriding: CategoryRules? = null): Boolean =
        alerts && (overriding ?: effectiveRules).allows(group, subgroup)

    companion object {
        val INTERVAL_RANGE = 15..3600
    }
}

@Serializable
internal data class Station(
    val channels: List<Channel> = emptyList(),
    val preferences: Preferences = Preferences(),
    val lastCheck: Double? = null,
) {
    val checkedAt: Instant? get() = lastCheck?.let(::swiftToInstant)

    fun ordered(): List<Channel> = channels.sortedWith { a, b ->
        fun rank(c: Channel): Int = when {
            c.unavailable -> 2
            c.room.isLive -> 0
            else -> 1
        }
        val rankCmp = rank(a).compareTo(rank(b))
        if (rankCmp != 0) return@sortedWith rankCmp
        if (a.room.isLive && b.room.isLive && a.room.started != b.room.started) {
            return@sortedWith b.room.started.compareTo(a.room.started)
        }
        naturalCmp(a.room.displayName, b.room.displayName)
    }

    fun live(): List<Channel> = ordered().filter { !it.unavailable && it.room.isLive }

    fun merge(
        rooms: Map<Long, Room>,
        requested: Set<Long>,
        since: Double,
        at: Double,
    ): Pair<Station, List<Room>> {
        val events = mutableListOf<Room>()
        val nextChannels = channels.map { channel ->
            if (!requested.contains(channel.id) || channel.checked > since) {
                channel
            } else {
                val room = rooms[channel.id]
                if (room == null) {
                    channel.copy(unavailable = true)
                } else {
                    val (updated, alerted) = channel.update(room, at, preferences)
                    if (alerted) events += updated.room
                    updated
                }
            }
        }
        return copy(channels = nextChannels, lastCheck = at) to events
    }
}

internal sealed interface FollowTarget {
    data class Uid(val id: Long) : FollowTarget
    data class RoomId(val id: Long) : FollowTarget

    companion object {
        private fun parsePositiveDigits(text: String): Long? {
            if (text.isEmpty() || !text.all { it in '0'..'9' }) return null
            return text.toLongOrNull()?.takeIf { it > 0 }
        }

        fun parse(input: String): FollowTarget {
            val text = input.trim()
            parsePositiveDigits(text)?.let { return Uid(it) }

            val candidate = if (text.contains("://")) text else "https://$text"
            val parsed = runCatching { URI(candidate) }.getOrNull()
            if (parsed != null) {
                val scheme = parsed.scheme?.lowercase(Locale.ROOT)
                if (scheme == "http" || scheme == "https") {
                    val firstSegment = parsed.path
                        ?.trimStart('/')
                        ?.split('/')
                        ?.firstOrNull()
                    val id = firstSegment?.let(::parsePositiveDigits)
                    if (id != null) {
                        when (parsed.host?.lowercase(Locale.ROOT)) {
                            "space.bilibili.com" -> return Uid(id)
                            "live.bilibili.com" -> return RoomId(id)
                        }
                    }
                }
            }
            throw WatchException("请输入有效的 UID、B 站个人空间链接或直播间链接。")
        }
    }
}

@Serializable
internal data class LiveSubarea(val id: Int, val name: String)

@Serializable
internal data class LiveArea(
    val id: Int,
    val name: String,
    val children: List<LiveSubarea> = emptyList(),
) {
    companion object {
        fun defaults(): List<LiveArea> = listOf(
            LiveArea(2, "网游"),
            LiveArea(3, "手游"),
            LiveArea(6, "单机游戏"),
            LiveArea(1, "娱乐"),
            LiveArea(5, "电台"),
            LiveArea(9, "虚拟主播"),
            LiveArea(14, "聊天室"),
            LiveArea(10, "生活"),
            LiveArea(11, "知识"),
            LiveArea(13, "赛事"),
            LiveArea(15, "互动玩法"),
            LiveArea(16, "购物"),
        )
    }
}

internal fun availableAreas(areas: List<LiveArea>, channels: List<Channel>): List<LiveArea> {
    val merged = areas.toMutableList()
    for (channel in channels) {
        val room = channel.room
        if (room.categoryId <= 0 || room.category.isBlank()) continue
        val child = room.subcategoryId?.takeIf { it > 0 && room.subcategory.isNotBlank() }
            ?.let { LiveSubarea(it, room.subcategory) }
        val index = merged.indexOfFirst { it.id == room.categoryId }
        if (index >= 0) {
            val existing = merged[index]
            if (child != null && existing.children.none { it.id == child.id }) {
                merged[index] = existing.copy(children = existing.children + child)
            }
        } else {
            merged += LiveArea(room.categoryId, room.category, listOfNotNull(child))
        }
    }
    return merged
}

@Serializable
internal data class EinkPrefs(
    val textOnlyMode: Boolean = false,
    val highContrastDark: Boolean = false,
    val volumeKeyPaging: Boolean = true,
    val autoFullRefreshPages: Int = 10,
    val keepScreenOnDashboard: Boolean = true,
    val dashboardShowSchedule: Boolean = true,
    val startOnDashboard: Boolean = true,
)
