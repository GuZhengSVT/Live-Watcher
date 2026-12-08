package com.guzhengsvt.livewatcher.eink.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

internal enum class BackupScope(val key: String, val title: String) {
    Followed("followed", "关注的主播"),
    ChannelReminders("channelReminders", "主播单独提醒"),
    Detection("detection", "全局检测与提醒"),
    Appearance("appearance", "软件外观"),
    Schedules("schedules", "周表订阅与时间线显示");

    companion object {
        fun fromKey(key: String): BackupScope? = entries.firstOrNull { it.key == key }
    }
}

@Serializable
internal data class BackupSchedule(
    val url: String,
    @SerialName("channelID") val channelId: Long? = null,
    val updated: Double,
    val text: String,
    val showsOnTimeline: Boolean,
)

@Serializable
internal data class BackupFollowed(
    val uid: Long,
    @SerialName("roomID") val roomId: Long,
    val name: String,
    val face: String? = null,
    val signature: String? = null,
) {
    fun toChannel(now: Double): Channel {
        val room = Room(
            uid = uid,
            id = roomId,
            name = name,
            face = face,
            signature = signature,
        )
        return Channel(
            room = room,
            unavailable = true,
            checked = now,
            awaitingFirstCheck = true,
        )
    }

    companion object {
        fun fromRoom(room: Room) = BackupFollowed(
            uid = room.uid,
            roomId = room.id,
            name = room.name,
            face = room.face,
            signature = room.signature,
        )
    }
}

@Serializable
internal data class BackupChannelReminder(
    val uid: Long,
    val alerts: Boolean,
    val categoryRules: CategoryRules? = null,
)

@Serializable
internal data class BackupDetection(
    val interval: Int,
    val alerts: Boolean,
    val sound: Boolean,
    val categoryRules: CategoryRules,
)

@Serializable
internal data class ConfigurationBackup(
    val format: String,
    val version: Int,
    val followed: List<BackupFollowed>? = null,
    val channelReminders: List<BackupChannelReminder>? = null,
    val detection: BackupDetection? = null,
    val appearance: Appearance? = null,
    val schedules: List<BackupSchedule>? = null,
) {
    fun scopes(): Set<BackupScope> = buildSet {
        if (followed != null) add(BackupScope.Followed)
        if (channelReminders != null) add(BackupScope.ChannelReminders)
        if (detection != null) add(BackupScope.Detection)
        if (appearance != null) add(BackupScope.Appearance)
        if (schedules != null) add(BackupScope.Schedules)
    }

    fun selecting(scopes: Set<BackupScope>): ConfigurationBackup = copy(
        followed = if (BackupScope.Followed in scopes) followed else null,
        channelReminders = if (BackupScope.ChannelReminders in scopes) channelReminders else null,
        detection = if (BackupScope.Detection in scopes) detection else null,
        appearance = if (BackupScope.Appearance in scopes) appearance else null,
        schedules = if (BackupScope.Schedules in scopes) schedules else null,
    )

    fun hasStationData(): Boolean =
        followed != null || channelReminders != null || detection != null || appearance != null

    fun mergeStation(station: Station, now: Double): Pair<Station, Int> {
        var next = station
        if (followed != null) {
            val seen = HashSet<Long>()
            if (followed.any { it.uid <= 0 || it.roomId <= 0 || !seen.add(it.uid) }) {
                throw WatchException("关注列表包含无效或重复的主播。")
            }
            val existing = next.channels.map { it.id }.toSet()
            val added = followed.filter { it.uid !in existing }.map { it.toChannel(now) }
            next = next.copy(channels = next.channels + added)
        }

        var skipped = 0
        if (channelReminders != null) {
            val byUid = HashMap<Long, BackupChannelReminder>()
            for (reminder in channelReminders) {
                if (reminder.uid <= 0 || byUid.put(reminder.uid, reminder) != null) {
                    throw WatchException("单独提醒包含无效或重复的主播。")
                }
            }
            val updatedChannels = next.channels.map { ch ->
                val reminder = byUid.remove(ch.id)
                if (reminder != null) {
                    ch.copy(alerts = reminder.alerts, categoryRules = reminder.categoryRules)
                } else {
                    ch
                }
            }
            skipped = byUid.size
            next = next.copy(channels = updatedChannels)
        }

        if (detection != null) {
            if (detection.interval !in Preferences.INTERVAL_RANGE) {
                throw WatchException("配置文件中的检测间隔必须在 15–3600 秒之间。")
            }
            val prefs = next.preferences
                .copy(
                    interval = detection.interval,
                    alerts = detection.alerts,
                    sound = detection.sound,
                )
                .withEffectiveRules(detection.categoryRules)
            next = next.copy(preferences = prefs)
        }

        if (appearance != null) {
            if (appearance.fontSize !in 12.0..22.0) {
                throw WatchException("配置文件中的字号必须在 12–22 pt 之间。")
            }
            next = next.copy(preferences = next.preferences.copy(appearance = appearance))
        }

        return next to skipped
    }

    companion object {
        const val FORMAT = "live-watcher-configuration"
        const val VERSION = 1

        fun fromStation(
            station: Station,
            schedules: List<BackupSchedule>?,
            scopes: Set<BackupScope>,
        ): ConfigurationBackup {
            val prefs = station.preferences
            return ConfigurationBackup(
                format = FORMAT,
                version = VERSION,
                followed = if (BackupScope.Followed in scopes) {
                    station.channels.map { BackupFollowed.fromRoom(it.room) }
                } else null,
                channelReminders = if (BackupScope.ChannelReminders in scopes) {
                    station.channels.map {
                        BackupChannelReminder(
                            uid = it.id,
                            alerts = it.alerts,
                            categoryRules = it.categoryRules,
                        )
                    }
                } else null,
                detection = if (BackupScope.Detection in scopes) {
                    BackupDetection(
                        interval = prefs.interval,
                        alerts = prefs.alerts,
                        sound = prefs.sound,
                        categoryRules = prefs.effectiveRules,
                    )
                } else null,
                appearance = if (BackupScope.Appearance in scopes) prefs.appearance else null,
                schedules = if (BackupScope.Schedules in scopes) schedules else null,
            )
        }

        fun read(data: ByteArray): ConfigurationBackup {
            fun invalid(): Nothing =
                throw WatchException("无法读取 Live Watcher 配置文件，文件格式不正确或内容已损坏。")
            val text = try {
                data.toString(Charsets.UTF_8)
            } catch (_: Exception) {
                invalid()
            }
            val backup = runCatching { wireJson.decodeFromString(serializer(), text) }
                .getOrElse { invalid() }
            if (backup.format != FORMAT) invalid()
            if (backup.version != VERSION) {
                throw WatchException("此版本的 Live Watcher 无法导入该配置文件。")
            }
            if (backup.scopes().isEmpty()) {
                throw WatchException("配置文件中没有可导入的项目。")
            }
            return backup
        }
    }
}
