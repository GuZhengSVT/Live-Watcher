package com.guzhengsvt.livewatcher.eink.data

import android.content.Context
import android.os.SystemClock
import com.guzhengsvt.livewatcher.eink.core.AtomicStorage
import com.guzhengsvt.livewatcher.eink.core.BackupScope
import com.guzhengsvt.livewatcher.eink.core.BilibiliClient
import com.guzhengsvt.livewatcher.eink.core.CategoryRules
import com.guzhengsvt.livewatcher.eink.core.Channel
import com.guzhengsvt.livewatcher.eink.core.ChannelUpcomingData
import com.guzhengsvt.livewatcher.eink.core.ConfigurationBackup
import com.guzhengsvt.livewatcher.eink.core.EinkPrefs
import com.guzhengsvt.livewatcher.eink.core.FollowTarget
import com.guzhengsvt.livewatcher.eink.core.LiveArea
import com.guzhengsvt.livewatcher.eink.core.Preferences
import com.guzhengsvt.livewatcher.eink.core.ScheduleDocument
import com.guzhengsvt.livewatcher.eink.core.ScheduleStore
import com.guzhengsvt.livewatcher.eink.core.Station
import com.guzhengsvt.livewatcher.eink.core.SubscriptionRecord
import com.guzhengsvt.livewatcher.eink.core.TimelineEvent
import com.guzhengsvt.livewatcher.eink.core.TimelineViewData
import com.guzhengsvt.livewatcher.eink.core.WatchException
import com.guzhengsvt.livewatcher.eink.core.prettyWireJson
import com.guzhengsvt.livewatcher.eink.core.swiftElapsed
import com.guzhengsvt.livewatcher.eink.core.swiftNow
import com.guzhengsvt.livewatcher.eink.core.wireJson
import com.guzhengsvt.livewatcher.sync.DavData
import com.guzhengsvt.livewatcher.sync.DavError
import com.guzhengsvt.livewatcher.sync.checkUnchanged
import java.io.File
import java.time.ZoneId
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

internal data class OpResult<T>(
    val value: T? = null,
    val issue: String? = null,
    val error: String? = null,
)

internal object StationRepository : DavData {
    private val lock = Mutex()
    private val bilibili = BilibiliClient()

    private val _station = MutableStateFlow(Station())
    val station = _station.asStateFlow()

    private val _einkPrefs = MutableStateFlow(EinkPrefs())
    val einkPrefs = _einkPrefs.asStateFlow()

    private val _areas = MutableStateFlow<List<LiveArea>>(emptyList())
    val areas = _areas.asStateFlow()

    private var detectionAttempt = 0L

    fun storageDir(context: Context): File = File(context.applicationContext.filesDir, "live-watcher")
    private fun stationFile(context: Context) = File(storageDir(context), "station.json")
    private fun schedulesFile(context: Context) = File(storageDir(context), "schedules.json")
    private fun hiddenFile(context: Context) = File(storageDir(context), "timeline-hidden.json")
    private fun einkPrefsFile(context: Context) = File(storageDir(context), "eink-prefs.json")

    private fun openScheduleStore(context: Context) =
        ScheduleStore(schedulesFile(context), hiddenFile(context))

    private fun loadStationFromDisk(context: Context): Station {
        val raw = AtomicStorage.readTextOrNull(stationFile(context)) ?: return Station()
        val decoded = wireJson.decodeFromString(Station.serializer(), raw)
        return decoded.copy(channels = decoded.ordered())
    }

    private fun saveStationToDisk(context: Context, station: Station): Station {
        val ordered = station.copy(channels = station.ordered())
        val bytes = wireJson.encodeToString(Station.serializer(), ordered).toByteArray(Charsets.UTF_8)
        AtomicStorage.writeAtomic(stationFile(context), bytes)
        return ordered
    }

    private fun loadEinkPrefsFromDisk(context: Context): EinkPrefs {
        val raw = AtomicStorage.readTextOrNull(einkPrefsFile(context)) ?: return EinkPrefs()
        return runCatching { wireJson.decodeFromString(EinkPrefs.serializer(), raw) }
            .getOrDefault(EinkPrefs())
    }

    suspend fun load(context: Context): OpResult<Station> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                val prefs = loadEinkPrefsFromDisk(app)
                _station.value = st
                _einkPrefs.value = prefs
                OpResult(value = st)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "读取 Live Watcher 数据失败。")
            }
        }
    }

    suspend fun updateEinkPrefs(context: Context, update: (EinkPrefs) -> EinkPrefs): EinkPrefs =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val app = context.applicationContext
                val next = update(_einkPrefs.value)
                val bytes = wireJson.encodeToString(EinkPrefs.serializer(), next).toByteArray(Charsets.UTF_8)
                AtomicStorage.writeAtomic(einkPrefsFile(app), bytes)
                _einkPrefs.value = next
                next
            }
        }

    suspend fun follow(context: Context, input: String): OpResult<Station> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val app = context.applicationContext
                    var st = loadStationFromDisk(app)
                    val target = FollowTarget.parse(input)
                    val room = bilibili.resolve(target)
                    if (st.channels.any { it.id == room.uid }) {
                        return@withLock OpResult(error = "已关注这个 UP 主。")
                    }
                    val firstChannel = st.channels.isEmpty()
                    st = st.copy(channels = st.channels + Channel(room = room, checked = swiftNow()))
                    val saved = saveStationToDisk(app, st)
                    if (firstChannel) detectionAttempt = SystemClock.elapsedRealtime()
                    _station.value = saved
                    OpResult(value = saved)
                } catch (err: Exception) {
                    OpResult(error = err.message ?: "添加关注失败。")
                }
            }
        }

    suspend fun removeChannel(context: Context, uid: Long): OpResult<Station> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val app = context.applicationContext
                    val st = loadStationFromDisk(app)
                    val saved = saveStationToDisk(
                        app,
                        st.copy(channels = st.channels.filter { it.id != uid }),
                    )
                    _station.value = saved
                    OpResult(value = saved)
                } catch (err: Exception) {
                    OpResult(error = err.message ?: "移除失败。")
                }
            }
        }

    suspend fun refresh(context: Context, force: Boolean): OpResult<Station> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val app = context.applicationContext
                    val nowClock = SystemClock.elapsedRealtime()
                    var st = loadStationFromDisk(app)
                    if (!force && detectionAttempt != 0L &&
                        nowClock - detectionAttempt < st.preferences.interval * 1000L
                    ) {
                        _station.value = st
                        return@withLock OpResult(value = st)
                    }
                    detectionAttempt = nowClock
                    val uids = st.channels.map { it.id }
                    if (uids.isEmpty()) {
                        _station.value = st
                        return@withLock OpResult(value = st)
                    }
                    var issue: String? = null
                    val allEvents = mutableListOf<com.guzhengsvt.livewatcher.eink.core.Room>()
                    for (batch in uids.chunked(40)) {
                        val since = swiftNow()
                        val rooms = try {
                            val raw = bilibili.rooms(batch)
                            val prev = st.channels
                                .filter { raw.containsKey(it.id) }
                                .associate { it.id to it.room }
                            bilibili.enrich(raw, prev)
                        } catch (err: Exception) {
                            if (issue == null) issue = err.message ?: "检测失败。"
                            emptyMap()
                        }
                        val (merged, events) = st.merge(rooms, batch.toSet(), since, swiftNow())
                        st = merged
                        allEvents.addAll(events)
                    }
                    if (issue == null && st.channels.any { it.unavailable }) {
                        issue = "部分直播间暂未返回状态。"
                    }
                    val saved = saveStationToDisk(app, st)
                    _station.value = saved
                    allEvents.forEach { LiveNotifier.postLiveAlert(app, it, saved.preferences.sound) }
                    OpResult(value = saved, issue = issue)
                } catch (err: Exception) {
                    OpResult(error = err.message ?: "刷新失败。")
                }
            }
        }

    suspend fun loadAreas(): List<LiveArea> = withContext(Dispatchers.IO) {
        val current = _areas.value
        if (current.isNotEmpty()) return@withContext current
        val fetched = runCatching { bilibili.areas() }.getOrElse { LiveArea.defaults() }
        _areas.value = fetched
        fetched
    }

    suspend fun updatePreferences(
        context: Context,
        transform: (Preferences) -> Preferences,
    ): OpResult<Station> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                val nextPrefs = transform(st.preferences)
                val clamped = nextPrefs.copy(
                    interval = nextPrefs.interval.coerceIn(
                        Preferences.INTERVAL_RANGE.first,
                        Preferences.INTERVAL_RANGE.last,
                    )
                )
                val saved = saveStationToDisk(app, st.copy(preferences = clamped))
                _station.value = saved
                OpResult(value = saved)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "保存设置失败。")
            }
        }
    }

    suspend fun updateChannelAlerts(context: Context, uid: Long, enabled: Boolean): OpResult<Station> =
        mutateChannel(context, uid) { it.copy(alerts = enabled) }

    suspend fun inheritChannelRules(context: Context, uid: Long): OpResult<Station> =
        mutateChannel(context, uid) { it.copy(categoryRules = null) }

    suspend fun resetRules(context: Context, uid: Long?): OpResult<Station> =
        if (uid == null) {
            updatePreferences(context) { it.withEffectiveRules(CategoryRules()) }
        } else {
            mutateChannel(context, uid) { it.copy(categoryRules = CategoryRules()) }
        }

    suspend fun setRule(
        context: Context,
        uid: Long?,
        group: Int?,
        subgroup: Int?,
        allowed: Boolean,
    ): OpResult<Station> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                val inherited = st.preferences.effectiveRules
                val updatedStation = if (uid == null) {
                    val nextRules = changeRule(inherited, group, subgroup, allowed)
                    st.copy(preferences = st.preferences.withEffectiveRules(nextRules))
                } else {
                    if (st.channels.none { it.id == uid }) {
                        throw WatchException("已取消关注这个 UP 主。")
                    }
                    val updatedChannels = st.channels.map { ch ->
                        if (ch.id == uid) {
                            val base = ch.categoryRules ?: inherited
                            ch.copy(categoryRules = changeRule(base, group, subgroup, allowed))
                        } else {
                            ch
                        }
                    }
                    st.copy(channels = updatedChannels)
                }
                val saved = saveStationToDisk(app, updatedStation)
                _station.value = saved
                OpResult(value = saved)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "保存分区规则失败。")
            }
        }
    }

    private suspend fun mutateChannel(
        context: Context,
        uid: Long,
        transform: (Channel) -> Channel,
    ): OpResult<Station> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                if (st.channels.none { it.id == uid }) {
                    throw WatchException("已取消关注这个 UP 主。")
                }
                val updated = st.channels.map { if (it.id == uid) transform(it) else it }
                val saved = saveStationToDisk(app, st.copy(channels = updated))
                _station.value = saved
                OpResult(value = saved)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "更新主播设置失败。")
            }
        }
    }

    private fun changeRule(
        rules: CategoryRules,
        group: Int?,
        subgroup: Int?,
        allowed: Boolean,
    ): CategoryRules = when {
        group != null && subgroup != null -> rules.withSubgroup(subgroup, group, allowed)
        group != null -> rules.withGroup(group, allowed)
        else -> rules.copy(defaultAllowed = allowed)
    }

    suspend fun getTimeline(
        context: Context,
        offset: Int,
        zone: ZoneId = ZoneId.systemDefault(),
        uid: Long? = null,
    ): OpResult<TimelineViewData> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                val store = openScheduleStore(app)
                val data = store.timelineView(offset, zone, uid, st.channels)
                OpResult(value = data, issue = store.storageError)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "读取时间线失败。")
            }
        }
    }

    suspend fun getDashboardUpcoming(
        context: Context,
        zone: ZoneId = ZoneId.systemDefault(),
        limit: Int = 8,
    ): List<TimelineEvent> = withContext(Dispatchers.IO) {
        lock.withLock {
            runCatching {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                openScheduleStore(app).dashboardUpcoming(zone, st.channels, limit = limit)
            }.getOrDefault(emptyList())
        }
    }

    suspend fun getChannelUpcoming(
        context: Context,
        uid: Long,
        zone: ZoneId = ZoneId.systemDefault(),
    ): OpResult<ChannelUpcomingData> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                val store = openScheduleStore(app)
                OpResult(
                    value = store.channelUpcoming(uid, zone, st.channels),
                    issue = store.storageError,
                )
            } catch (err: Exception) {
                OpResult(error = err.message ?: "读取近期日程失败。")
            }
        }
    }

    suspend fun saveFeed(
        context: Context,
        id: String?,
        rawUrl: String,
        uid: Long?,
    ): OpResult<Unit> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val st = loadStationFromDisk(app)
                if (uid != null && st.channels.none { it.id == uid }) {
                    throw WatchException("已取消关注这个 UP 主。")
                }
                val store = openScheduleStore(app)
                val url = store.validate(rawUrl, id)
                val existing = id?.let { target -> store.subscriptions.firstOrNull { it.id == target } }
                if (existing != null && existing.record.url == url) {
                    store.updateChannel(existing.id, uid)
                } else {
                    val doc = ScheduleDocument.fetch(url)
                    val record = SubscriptionRecord(
                        id = id ?: UUID.randomUUID().toString(),
                        url = url,
                        channelId = uid,
                        updated = swiftNow(),
                        text = doc.text,
                    )
                    store.upsert(record, doc)
                }
                OpResult(value = Unit)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "保存订阅失败。")
            }
        }
    }

    suspend fun removeFeed(context: Context, id: String): OpResult<Unit> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    openScheduleStore(context.applicationContext).remove(id)
                    OpResult(value = Unit)
                } catch (err: Exception) {
                    OpResult(error = err.message ?: "移除订阅失败。")
                }
            }
        }

    suspend fun setFeedVisible(context: Context, id: String, visible: Boolean): OpResult<Unit> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val store = openScheduleStore(context.applicationContext)
                    val feed = store.subscriptions.firstOrNull { it.id == id }
                        ?: throw WatchException("这份订阅已被移除。")
                    store.setVisible(feed, visible)
                    OpResult(value = Unit)
                } catch (err: Exception) {
                    OpResult(error = err.message ?: "更新显示设置失败。")
                }
            }
        }

    suspend fun refreshFeeds(context: Context, force: Boolean): OpResult<Unit> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val store = openScheduleStore(context.applicationContext)
                    var issue: String? = null
                    for (feed in store.subscriptions.toList()) {
                        if (!force && swiftElapsed(feed.record.updated) < 1800.0) continue
                        try {
                            val doc = ScheduleDocument.fetch(feed.record.url)
                            store.applyDocument(feed.id, doc, swiftNow())
                        } catch (err: Exception) {
                            if (issue == null) {
                                issue = "周表刷新失败 · ${err.message.orEmpty()}"
                            }
                        }
                    }
                    OpResult(value = Unit, issue = issue)
                } catch (err: Exception) {
                    OpResult(error = err.message ?: "刷新订阅失败。")
                }
            }
        }

    private fun fullConfiguration(context: Context): String {
        val config = ConfigurationBackup.fromStation(
            loadStationFromDisk(context), openScheduleStore(context).configurationSchedules(), BackupScope.entries.toSet(),
        )
        return prettyWireJson.encodeToString(ConfigurationBackup.serializer(), config)
    }

    override suspend fun snapshot(context: Context) = lock.withLock { fullConfiguration(context) }

    override suspend fun replace(context: Context, json: String, expectedHash: String): String = lock.withLock {
        checkUnchanged(fullConfiguration(context), expectedHash)
        try {
            val config = ConfigurationBackup.read(json.toByteArray())
            if (config.scopes().size != BackupScope.entries.size) throw DavError("同步需要完整配置。")
            val ids = config.followed.orEmpty().map { it.uid }.toSet()
            if (ids != config.channelReminders.orEmpty().map { it.uid }.toSet()) {
                throw DavError("关注列表和单独提醒不匹配。")
            }
            val appearance = requireNotNull(config.appearance)
            if (appearance.mode !in setOf("system", "light", "dark") ||
                appearance.palette !in setOf("mint", "white", "black", "claude", "winter")
            ) throw DavError("远端外观设置无效。")
            val (merged, _) = config.mergeStation(loadStationFromDisk(context), swiftNow())
            val store = openScheduleStore(context)
            val update = store.prepareConfigurationImport(requireNotNull(config.schedules), mirror = true)
            store.importConfiguration(update)
            _station.value = saveStationToDisk(context, merged.copy(channels = merged.channels.filter { it.id in ids }))
            fullConfiguration(context)
        } catch (error: WatchException) {
            throw DavError(error.message ?: "无法应用远端配置。")
        }
    }

    suspend fun exportBackup(context: Context, scopeKeys: Set<String>): OpResult<String> =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    val app = context.applicationContext
                    val st = loadStationFromDisk(app)
                    val scopes = scopeKeys.mapNotNull(BackupScope::fromKey).toSet()
                    val schedules = if (BackupScope.Schedules in scopes) {
                        openScheduleStore(app).configurationSchedules()
                    } else null
                    val backup = ConfigurationBackup.fromStation(st, schedules, scopes)
                    val json = prettyWireJson.encodeToString(ConfigurationBackup.serializer(), backup)
                    OpResult(value = json)
                } catch (err: Exception) {
                    OpResult(error = err.message ?: "导出配置失败。")
                }
            }
        }

    suspend fun inspectBackup(bytes: ByteArray): OpResult<List<BackupScope>> =
        withContext(Dispatchers.IO) {
            try {
                val parsed = ConfigurationBackup.read(bytes)
                val present = parsed.scopes()
                val ordered = BackupScope.entries.filter { it in present }
                OpResult(value = ordered)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "无法读取配置文件。")
            }
        }

    suspend fun importBackup(
        context: Context,
        rawJson: String,
        scopeKeys: Set<String>,
    ): OpResult<Int> = withContext(Dispatchers.IO) {
        lock.withLock {
            try {
                val app = context.applicationContext
                val scopes = scopeKeys.mapNotNull(BackupScope::fromKey).toSet()
                val parsed = ConfigurationBackup.read(rawJson.toByteArray(Charsets.UTF_8))
                    .selecting(scopes)
                var st = loadStationFromDisk(app)
                var skipped = 0
                if (parsed.hasStationData()) {
                    val (merged, count) = parsed.mergeStation(st, swiftNow())
                    st = saveStationToDisk(app, merged)
                    skipped = count
                }
                parsed.schedules?.let { schedules ->
                    val store = openScheduleStore(app)
                    val imported = store.prepareConfigurationImport(schedules)
                    store.importConfiguration(imported)
                }
                _station.value = st
                OpResult(value = skipped)
            } catch (err: Exception) {
                OpResult(error = err.message ?: "导入配置失败。")
            }
        }
    }
}
