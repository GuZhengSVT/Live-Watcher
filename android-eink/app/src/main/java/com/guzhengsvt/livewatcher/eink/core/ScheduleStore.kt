package com.guzhengsvt.livewatcher.eink.core

import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

internal data class ScheduleDocument(
    val text: String,
    val calendar: IcsCalendar.ICalendar,
) {
    companion object {
        fun parse(text: String): ScheduleDocument {
            val trimmed = text.trim { it.isWhitespace() || it == '\uFEFF' }
            val upper = trimmed.uppercase(Locale.ROOT)
            if (!upper.startsWith("BEGIN:VCALENDAR") || !upper.endsWith("END:VCALENDAR")) {
                throw WatchException("这个链接没有返回完整的 ICS 日历，请检查订阅地址。")
            }
            return ScheduleDocument(
                text = trimmed,
                calendar = IcsCalendar.ICalendar.parse(trimmed),
            )
        }

        fun urlFrom(input: String): String {
            val text = input.trim()
            fun invalid(): Nothing =
                throw WatchException("请输入 https:// 或 webcal:// 开头的 ICS 订阅链接。")

            val rawUri = runCatching { URI(text) }.getOrNull() ?: invalid()
            val scheme = rawUri.scheme?.lowercase(Locale.ROOT) ?: invalid()
            val host = rawUri.host?.takeIf { it.isNotEmpty() } ?: invalid()
            if (scheme != "https" && scheme != "webcal") invalid()

            val rest = text.substring(rawUri.scheme.length)
            val normalizedUri = runCatching {
                val u = URI("https$rest")
                URI(
                    "https",
                    u.userInfo,
                    host.lowercase(Locale.ROOT),
                    u.port,
                    u.rawPath,
                    u.rawQuery,
                    null,
                )
            }.getOrElse { throw WatchException("无法识别订阅链接。") }
            return normalizedUri.toASCIIString()
        }

        suspend fun fetch(url: String): ScheduleDocument = withContext(Dispatchers.IO) {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 25_000
                readTimeout = 25_000
                setRequestProperty("Accept", "text/calendar, */*;q=0.5")
                setRequestProperty("User-Agent", "LiveWatcher/1.0")
            }
            try {
                val code = conn.responseCode
                if (code !in 200..299) {
                    throw WatchException("日历服务器未能返回订阅内容。")
                }
                val bytes = conn.inputStream.readBytes()
                val text = try {
                    bytes.toString(Charsets.UTF_8)
                } catch (_: Exception) {
                    throw WatchException("订阅内容无法按 UTF-8 读取。")
                }
                parse(text)
            } catch (error: WatchException) {
                throw error
            } catch (_: IOException) {
                throw WatchException("日历服务器未能返回订阅内容。")
            } finally {
                conn.disconnect()
            }
        }
    }
}

@Serializable
internal data class SubscriptionRecord(
    val id: String,
    val url: String,
    @SerialName("channelID") val channelId: Long? = null,
    val updated: Double = 0.0,
    val text: String,
)

internal data class ScheduleSubscription(
    val record: SubscriptionRecord,
    val document: ScheduleDocument,
) {
    val id: String get() = record.id

    fun timelineSourceId(): String =
        record.channelId?.let { "channel:$it" } ?: "subscription:${record.id}"

    fun name(): String {
        document.calendar.name?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        return runCatching { URI(record.url).host }.getOrNull()?.takeIf { it.isNotEmpty() }
            ?: "直播日程"
    }

    fun displayName(channels: List<Channel>): String =
        record.channelId
            ?.let { cid -> channels.firstOrNull { it.id == cid } }
            ?.room?.displayName
            ?: name()
}

internal data class TimelineEntry(
    val sourceId: String,
    val sourceKey: String,
    val sourceName: String,
    val occurrence: IcsCalendar.Occurrence,
) {
    fun hasEnded(now: Instant): Boolean = occurrence.hasEnded(now)
    fun isOngoing(now: Instant): Boolean = occurrence.isOngoing(now)
}

internal data class FeedMeta(
    val id: String,
    val name: String,
    val url: String,
    val uid: Long?,
    val visible: Boolean,
    val sourceId: String,
    val updated: Double,
    val warnings: List<String>,
) {
    val updatedAt: Instant? get() = updated.takeIf { it > 0.0 }?.let(::swiftToInstant)
}

internal data class TimelineEvent(
    val title: String,
    val source: String,
    val sourceId: String,
    val date: String,
    val isoDate: String,
    val time: String,
    val timeRange: String,
    val ended: Boolean,
    val ongoing: Boolean,
) {
    val displayTime: String get() = timeRange.ifBlank { time }
}

internal data class TimelineViewData(
    val label: String = "",
    val year: Int = 0,
    val weekNumber: Int = 0,
    val isCurrent: Boolean = true,
    val startIso: String = "",
    val endIso: String = "",
    val feeds: List<FeedMeta> = emptyList(),
    val entries: List<TimelineEvent> = emptyList(),
)

internal data class ChannelUpcomingData(
    val hasFeeds: Boolean = false,
    val entries: List<TimelineEvent> = emptyList(),
)

internal class ScheduleStore(
    val file: File,
    private val hiddenFile: File,
) {
    var subscriptions: List<ScheduleSubscription> = emptyList()
        private set
    var storageError: String? = null
        private set
    private val hiddenSources = LinkedHashSet<String>()

    init {
        AtomicStorage.readTextOrNull(hiddenFile)?.let { text ->
            runCatching { wireJson.decodeFromString(ListSerializer(kotlinx.serialization.serializer<String>()), text) }
                .getOrNull()
                ?.let { hiddenSources.addAll(it) }
        }
        val raw = runCatching { AtomicStorage.readTextOrNull(file) }.getOrElse { err ->
            storageError = "读取订阅失败 · ${err.message.orEmpty()}"
            null
        }
        if (raw != null) {
            runCatching {
                wireJson.decodeFromString(ListSerializer(SubscriptionRecord.serializer()), raw)
            }.onSuccess { records ->
                val loaded = ArrayList<ScheduleSubscription>(records.size)
                for (record in records) {
                    val doc = runCatching { ScheduleDocument.parse(record.text) }.getOrElse { err ->
                        storageError = "读取订阅失败 · ${err.message.orEmpty()}"
                        subscriptions = emptyList()
                        return@onSuccess
                    }
                    loaded.add(ScheduleSubscription(record, doc))
                }
                subscriptions = loaded
            }.onFailure { err ->
                storageError = "读取订阅失败 · ${err.message.orEmpty()}"
            }
        }
    }

    fun visible(feed: ScheduleSubscription): Boolean =
        !hiddenSources.contains(feed.timelineSourceId())

    fun visibleFeeds(): List<ScheduleSubscription> =
        subscriptions.filter { visible(it) }

    fun setVisible(feed: ScheduleSubscription, isVisible: Boolean) {
        setSourceVisible(feed.timelineSourceId(), isVisible)
    }

    fun setSourceVisible(source: String, isVisible: Boolean) {
        val next = hiddenSources.toMutableSet()
        if (isVisible) next.remove(source) else next.add(source)
        val encoded = wireJson.encodeToString(
            ListSerializer(kotlinx.serialization.serializer<String>()),
            next.sorted(),
        )
        AtomicStorage.writeAtomic(hiddenFile, encoded.toByteArray(Charsets.UTF_8))
        hiddenSources.clear()
        hiddenSources.addAll(next)
    }

    fun validate(input: String, editingId: String?): String {
        val url = ScheduleDocument.urlFrom(input)
        if (editingId != null && subscriptions.none { it.id == editingId }) {
            throw WatchException("这份订阅已被移除。")
        }
        if (subscriptions.any { it.record.url == url && it.id != editingId }) {
            throw WatchException("此链接已经订阅，可在「管理订阅」中更改关联的 UP 主。")
        }
        return url
    }

    private fun commit(next: List<ScheduleSubscription>) {
        storageError?.let { throw WatchException(it) }
        val records = next.map { it.record }
        val encoded = wireJson.encodeToString(ListSerializer(SubscriptionRecord.serializer()), records)
        AtomicStorage.writeAtomic(file, encoded.toByteArray(Charsets.UTF_8))
        subscriptions = next
    }

    fun upsert(record: SubscriptionRecord, document: ScheduleDocument) {
        if (subscriptions.any { it.record.url == record.url && it.id != record.id }) {
            throw WatchException("此链接已经订阅，可在「管理订阅」中更改关联的 UP 主。")
        }
        val next = subscriptions.toMutableList()
        val idx = next.indexOfFirst { it.id == record.id }
        val sub = ScheduleSubscription(record, document)
        if (idx >= 0) next[idx] = sub else next.add(sub)
        commit(next)
    }

    fun updateChannel(id: String, channelId: Long?) {
        val next = subscriptions.toMutableList()
        val idx = next.indexOfFirst { it.id == id }
        if (idx < 0) throw WatchException("这份订阅已被移除。")
        val cur = next[idx]
        next[idx] = cur.copy(record = cur.record.copy(channelId = channelId))
        commit(next)
    }

    fun remove(id: String) {
        val next = subscriptions.filter { it.id != id }
        commit(next)
    }

    fun applyDocument(id: String, document: ScheduleDocument, updated: Double) {
        val next = subscriptions.toMutableList()
        val idx = next.indexOfFirst { it.id == id }
        if (idx < 0) throw WatchException("这份订阅已被移除。")
        val cur = next[idx]
        next[idx] = ScheduleSubscription(
            record = cur.record.copy(text = document.text, updated = updated),
            document = document,
        )
        commit(next)
    }

    fun entries(
        feeds: List<ScheduleSubscription>,
        week: IcsCalendar.Week,
        channels: List<Channel>,
    ): List<TimelineEntry> {
        val out = mutableListOf<TimelineEntry>()
        for (feed in feeds) {
            val name = feed.displayName(channels)
            val sourceKey = feed.timelineSourceId()
            for (occ in IcsCalendar.expand(feed.document.calendar.events, week)) {
                out.add(TimelineEntry(feed.id, sourceKey, name, occ))
            }
        }
        out.sortWith(
            compareBy<TimelineEntry> { it.occurrence.start }
                .thenBy { it.occurrence.title }
                .thenBy { it.sourceId }
        )
        return out
    }

    fun timelineView(
        offset: Int,
        zone: ZoneId,
        uid: Long? = null,
        channels: List<Channel>,
        now: Instant = Instant.now(),
    ): TimelineViewData {
        val anchor = now.atZone(zone).toLocalDate()
        val clampedOffset = offset.coerceIn(-520, 520)
        val date = anchor.plusDays(clampedOffset.toLong() * 7L)
        val week = IcsCalendar.Week.containing(date, zone)

        val metaFeeds = if (uid != null) {
            subscriptions.filter { it.record.channelId == uid }
        } else {
            subscriptions
        }
        val activeFeeds = if (uid != null) metaFeeds else visibleFeeds()
        val feedsMeta = metaFeeds.map { feed ->
            FeedMeta(
                id = feed.id,
                name = feed.displayName(channels),
                url = feed.record.url,
                uid = feed.record.channelId,
                visible = visible(feed),
                sourceId = feed.timelineSourceId(),
                updated = feed.record.updated,
                warnings = feed.document.calendar.warnings,
            )
        }
        val items = entries(activeFeeds, week, channels).map { toTimelineEvent(it, zone, now) }
        val localStart = week.localStart()
        val localEnd = week.localEndInclusive()
        val weekFields = java.time.temporal.WeekFields.ISO
        return TimelineViewData(
            label = week.formatLabel(),
            year = localStart.year,
            weekNumber = localStart.get(weekFields.weekOfWeekBasedYear()),
            isCurrent = clampedOffset == 0,
            startIso = localStart.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE),
            endIso = localEnd.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE),
            feeds = feedsMeta,
            entries = items,
        )
    }

    fun channelUpcoming(
        uid: Long,
        zone: ZoneId,
        channels: List<Channel>,
        now: Instant = Instant.now(),
    ): ChannelUpcomingData {
        val today = now.atZone(zone).toLocalDate()
        val w0 = IcsCalendar.Week.containing(today, zone)
        val w1 = w0.next()
        val w2 = w1.next()
        val cutoff = now.plus(Duration.ofDays(14))
        val channelFeeds = subscriptions.filter { it.record.channelId == uid }
        val collected = mutableListOf<TimelineEntry>()
        val seen = HashSet<Triple<String, Long, String>>()
        for (week in listOf(w0, w1, w2)) {
            for (entry in entries(channelFeeds, week, channels)) {
                if (!entry.hasEnded(now) && entry.occurrence.start.isBefore(cutoff)) {
                    val key = Triple(
                        entry.sourceId,
                        entry.occurrence.start.toEpochMilli(),
                        entry.occurrence.title,
                    )
                    if (seen.add(key)) collected.add(entry)
                }
            }
        }
        collected.sortWith(
            compareBy<TimelineEntry> { it.occurrence.start }
                .thenBy { it.occurrence.title }
                .thenBy { it.sourceId }
        )
        return ChannelUpcomingData(
            hasFeeds = channelFeeds.isNotEmpty(),
            entries = collected.take(5).map { toTimelineEvent(it, zone, now) },
        )
    }

    fun dashboardUpcoming(
        zone: ZoneId,
        channels: List<Channel>,
        now: Instant = Instant.now(),
        limit: Int = 8,
    ): List<TimelineEvent> {
        val today = now.atZone(zone).toLocalDate()
        val w0 = IcsCalendar.Week.containing(today, zone)
        val w1 = w0.next()
        val cutoff = now.plus(Duration.ofDays(7))
        val feeds = visibleFeeds()
        val collected = mutableListOf<TimelineEntry>()
        val seen = HashSet<Triple<String, Long, String>>()
        for (week in listOf(w0, w1)) {
            for (entry in entries(feeds, week, channels)) {
                if (!entry.hasEnded(now) && entry.occurrence.start.isBefore(cutoff)) {
                    val key = Triple(
                        entry.sourceId,
                        entry.occurrence.start.toEpochMilli(),
                        entry.occurrence.title,
                    )
                    if (seen.add(key)) collected.add(entry)
                }
            }
        }
        collected.sortWith(
            compareBy<TimelineEntry> { it.occurrence.start }
                .thenBy { it.occurrence.title }
                .thenBy { it.sourceId }
        )
        return collected.take(limit).map { toTimelineEvent(it, zone, now) }
    }

    fun configurationSchedules(): List<BackupSchedule> {
        storageError?.let { throw WatchException(it) }
        return subscriptions.map { feed ->
            BackupSchedule(
                url = feed.record.url,
                channelId = feed.record.channelId,
                updated = feed.record.updated,
                text = feed.record.text,
                showsOnTimeline = visible(feed),
            )
        }
    }

    data class ConfigurationImport(
        val subscriptions: List<ScheduleSubscription>,
        val hiddenSources: Set<String>,
    )

    fun prepareConfigurationImport(schedules: List<BackupSchedule>, mirror: Boolean = false): ConfigurationImport {
        storageError?.let { throw WatchException(it) }
        val nextSubs = subscriptions.toMutableList()
        val nextHidden = if (mirror) mutableSetOf() else hiddenSources.toMutableSet()
        val seenUrls = HashSet<String>()
        for (schedule in schedules) {
            val url = ScheduleDocument.urlFrom(schedule.url)
            if (!seenUrls.add(url) || (schedule.channelId != null && schedule.channelId <= 0L)) {
                throw WatchException("配置文件包含重复的周表链接或无效的主播关联。")
            }
            val parsedDoc = ScheduleDocument.parse(schedule.text)
            val idx = nextSubs.indexOfFirst {
                runCatching { ScheduleDocument.urlFrom(it.record.url) == url }.getOrDefault(false)
            }
            val existing = nextSubs.getOrNull(idx)
            val cached = existing?.takeIf { it.record.updated >= schedule.updated }
            val updated = cached?.record?.updated ?: schedule.updated
            val doc = cached?.document ?: parsedDoc
            val id = existing?.id ?: UUID.randomUUID().toString()
            val record = SubscriptionRecord(
                id = id,
                url = url,
                channelId = schedule.channelId,
                updated = updated,
                text = doc.text,
            )
            val feed = ScheduleSubscription(record, doc)
            val source = feed.timelineSourceId()
            if (idx >= 0) nextSubs[idx] = feed else nextSubs.add(feed)
            if (schedule.showsOnTimeline) nextHidden.remove(source) else nextHidden.add(source)
        }
        if (mirror) nextSubs.retainAll { it.record.url in seenUrls }
        return ConfigurationImport(nextSubs, nextHidden)
    }

    fun importConfiguration(next: ConfigurationImport) {
        if (next.subscriptions != subscriptions) {
            commit(next.subscriptions)
        }
        if (next.hiddenSources != hiddenSources) {
            val encoded = wireJson.encodeToString(
                ListSerializer(kotlinx.serialization.serializer<String>()),
                next.hiddenSources.sorted(),
            )
            try {
                AtomicStorage.writeAtomic(hiddenFile, encoded.toByteArray(Charsets.UTF_8))
            } catch (err: Exception) {
                throw WatchException("周表已保存。时间线显示设置保存失败，可重试。\n${err.message.orEmpty()}")
            }
            hiddenSources.clear()
            hiddenSources.addAll(next.hiddenSources)
        }
    }

    companion object {
        private val DATE_FMT = DateTimeFormatter.ofPattern("MM月dd日")
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private val END_DATE_TIME_FMT = DateTimeFormatter.ofPattern("MM月dd日 HH:mm")

        fun toTimelineEvent(entry: TimelineEntry, zone: ZoneId, now: Instant): TimelineEvent {
            val occ = entry.occurrence
            val localStart = occ.start.atZone(zone)
            val timeStr = if (occ.allDay) "全天" else localStart.format(TIME_FMT)
            return TimelineEvent(
                title = occ.title,
                source = entry.sourceName,
                sourceId = entry.sourceKey,
                date = localStart.format(DATE_FMT),
                isoDate = localStart.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE),
                time = timeStr,
                timeRange = formatTimeRange(occ, zone),
                ended = entry.hasEnded(now),
                ongoing = entry.isOngoing(now),
            )
        }

        fun formatTimeRange(occ: IcsCalendar.Occurrence, zone: ZoneId): String {
            val start = occ.start.atZone(zone)
            return if (occ.allDay) {
                val lastInstant = occ.end.minusSeconds(1).let {
                    if (it.isBefore(occ.start)) occ.start else it
                }
                val last = lastInstant.atZone(zone)
                if (start.toLocalDate() == last.toLocalDate()) {
                    "全天"
                } else {
                    "全天 · ${start.format(DATE_FMT)} – ${last.format(DATE_FMT)}"
                }
            } else {
                val end = occ.end.atZone(zone)
                if (occ.end.isAfter(occ.start)) {
                    if (start.toLocalDate() == end.toLocalDate()) {
                        "${start.format(TIME_FMT)} – ${end.format(TIME_FMT)}"
                    } else {
                        "${start.format(TIME_FMT)} – ${end.format(END_DATE_TIME_FMT)}"
                    }
                } else {
                    start.format(TIME_FMT)
                }
            }
        }
    }
}
