package com.guzhengsvt.livewatcher

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.guzhengsvt.livewatcher.sync.WebDavSync
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

internal class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val station by Repository.station.collectAsStateWithLifecycle()
            val dark = useDark(station.preferences.appearance)
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            val density = LocalDensity.current
            val scale = (station.preferences.appearance.fontSize.coerceIn(12.0, 22.0) / 14).toFloat()
            CompositionLocalProvider(LocalDensity provides Density(density.density, density.fontScale * scale)) {
                StationTheme(dark, station.preferences.appearance.palette) {
                    StationScreen(station, dark)
                }
            }
        }
    }
}

internal enum class Page(val label: String) {
    Watch("关注"), Timeline("时间线"), Settings("设置"),
}

@Composable
private fun StationScreen(station: Station, dark: Boolean) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val scope = rememberCoroutineScope()
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    var page by rememberSaveable { mutableStateOf(Page.Watch) }
    var settingsSection by rememberSaveable { mutableStateOf<SettingsSection?>(null) }
    var detailUid by rememberSaveable { mutableStateOf<Long?>(null) }
    var style by remember { mutableStateOf(MaterialStyle.read(context)) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var syncingFeeds by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var timelineRead by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    var timelineIssue by remember { mutableStateOf<String?>(null) }

    var follow by rememberSaveable { mutableStateOf(false) }
    var rulesOpen by rememberSaveable { mutableStateOf(false) }
    var rulesTargetUid by rememberSaveable { mutableStateOf<Long?>(null) }
    var areas by remember { mutableStateOf(emptyList<Area>()) }

    var channelScheduleUid by rememberSaveable { mutableStateOf<Long?>(null) }
    var channelScheduleOffset by rememberSaveable { mutableIntStateOf(0) }
    var channelTimeline by remember { mutableStateOf(Timeline()) }
    var channelUpcoming by remember { mutableStateOf(ChannelUpcoming()) }

    var feedEditor by remember { mutableStateOf<Feed?>(null) }
    var feedDefaultUid by rememberSaveable { mutableStateOf<Long?>(null) }
    var editingFeed by rememberSaveable { mutableStateOf(false) }
    var timeline by remember { mutableStateOf(Timeline()) }
    var weekOffset by rememberSaveable { mutableIntStateOf(0) }
    var timelineVersion by remember { mutableIntStateOf(0) }

    var exportText by remember { mutableStateOf<String?>(null) }
    var importDraft by remember { mutableStateOf<ImportDraft?>(null) }
    var configStatus by remember { mutableStateOf<String?>(null) }
    var configError by remember { mutableStateOf<String?>(null) }
    val webDav = remember { WebDavSync(context, Repository) }
    val davState by webDav.state.collectAsStateWithLifecycle()

    fun show(message: String) = Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    fun askNotifications() {
        if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    fun perform(command: JsonObject, complete: (CoreResponse) -> Unit = {}) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val response = Repository.run(context, command)
                val error = response.error
                if (error == null) complete(response) else show(error)
            } finally {
                busy = false
            }
        }
    }

    val exportBackup = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val backup = exportText
        exportText = null
        if (uri != null && backup != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        requireNotNull(context.contentResolver.openOutputStream(uri)).use {
                            it.write(backup.encodeToByteArray())
                        }
                    }
                }
                if (result.isSuccess) {
                    configError = null
                    configStatus = "已导出配置。"
                } else {
                    configStatus = null
                    configError = "无法保存配置文件。"
                }
            }
        }
    }

    val chooseBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val readResult = withContext(Dispatchers.IO) {
                    runCatching {
                        val stream = requireNotNull(context.contentResolver.openInputStream(uri))
                        val max = 16 * 1024 * 1024
                        val bytes = stream.use { it.readNBytes(max + 1) }
                        require(bytes.size <= max) { "配置文件超过 16 MB 上限。" }
                        val filename = queryDisplayName(context, uri)
                        filename to bytes.decodeToString()
                    }
                }
                readResult.onSuccess { (filename, text) ->
                    val response = Repository.run(context, command("inspectBackup", "backup" to JsonPrimitive(text)))
                    val error = response.error
                    if (error != null) {
                        configStatus = null
                        configError = error
                    } else {
                        val inspection = response.data?.takeUnless { it == JsonNull }?.let {
                            runCatching { wire.decodeFromJsonElement(BackupInspection.serializer(), it) }.getOrNull()
                        }
                        val scopes = inspection?.scopes?.mapNotNull(BackupScope::fromKey).orEmpty()
                        if (scopes.isEmpty()) {
                            configStatus = null
                            configError = "配置文件中没有可导入的项目。"
                        } else {
                            configStatus = null
                            configError = null
                            importDraft = ImportDraft(filename, text, scopes)
                        }
                    }
                }.onFailure {
                    configStatus = null
                    configError = "无法读取配置文件。"
                }
            }
        }
    }

    fun refresh(force: Boolean) {
        if (refreshing || station.channels.isEmpty()) return
        refreshing = true
        scope.launch {
            try {
                val response = Repository.refresh(context, force)
                if (response.station != null || response.error != null) {
                    issue = response.error ?: response.issue
                }
            } finally {
                refreshing = false
            }
        }
    }

    fun refreshFeeds() {
        if (syncingFeeds) return
        syncingFeeds = true
        scope.launch {
            try {
                val response = Repository.run(context, command("refreshFeeds", "force" to JsonPrimitive(true)))
                if (response.error != null) {
                    show(response.error)
                } else {
                    timelineVersion++
                    timelineIssue = response.issue
                }
            } finally {
                syncingFeeds = false
            }
        }
    }

    fun openRules(uid: Long?) {
        rulesTargetUid = uid
        rulesOpen = true
        if (areas.isEmpty()) {
            scope.launch {
                Repository.run(context, command("areas")).data?.let {
                    areas = wire.decodeFromJsonElement(ListSerializer(Area.serializer()), it)
                }
            }
        }
    }

    val detailChannel = detailUid?.let { uid -> station.channels.firstOrNull { it.room.uid == uid } }
    val scheduleChannel = channelScheduleUid?.let { uid -> station.channels.firstOrNull { it.room.uid == uid } }
    val rulesChannel = rulesTargetUid?.let { uid -> station.channels.firstOrNull { it.room.uid == uid } }

    LaunchedEffect(detailUid, station.channels) {
        if (detailUid != null && detailChannel == null) {
            detailUid = null
        }
    }
    LaunchedEffect(channelScheduleUid, station.channels) {
        if (channelScheduleUid != null && scheduleChannel == null) {
            channelScheduleUid = null
        }
    }

    LaunchedEffect(Unit) {
        loadError = Repository.run(context, command("load")).error
        loaded = loadError == null
        withContext(Dispatchers.IO) { LiveWidget.publishPreviews(context) }
    }
    fun appliedWebDav() {
        timelineVersion++
        refresh(true)
    }
    LaunchedEffect(lifecycle, loaded, loadError) {
        if (loaded || loadError != null) lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            webDav.foreground(::appliedWebDav)
        }
    }
    LaunchedEffect(loaded, timelineRead, station.channels.isNotEmpty(), station.preferences.interval, timeline.feeds.isNotEmpty()) {
        if (loaded && (station.channels.isNotEmpty() || timelineRead)) {
            WatchWorker.schedule(context, station, timeline.feeds.isNotEmpty().takeIf { timelineRead })
        }
    }
    LaunchedEffect(lifecycle, station.channels.isNotEmpty(), station.preferences.interval) {
        if (station.channels.isEmpty()) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                refresh(false)
                delay(station.preferences.interval * 1000L)
            }
        }
    }
    LaunchedEffect(page, weekOffset, timelineVersion) {
        val response = Repository.run(
            context,
            command("timeline", "offset" to JsonPrimitive(weekOffset), "zone" to JsonPrimitive(ZoneId.systemDefault().id)),
        )
        if (response.error != null) show(response.error)
        response.data?.takeUnless { it == JsonNull }?.let {
            timeline = wire.decodeFromJsonElement(Timeline.serializer(), it)
            timelineRead = response.issue == null
        }
        timelineIssue = response.issue
    }
    LaunchedEffect(detailUid, timelineVersion) {
        val uid = detailUid ?: return@LaunchedEffect
        val response = Repository.run(
            context,
            command("channelUpcoming", "uid" to JsonPrimitive(uid), "zone" to JsonPrimitive(ZoneId.systemDefault().id)),
        )
        response.data?.takeUnless { it == JsonNull }?.let {
            channelUpcoming = runCatching {
                wire.decodeFromJsonElement(ChannelUpcoming.serializer(), it)
            }.getOrDefault(ChannelUpcoming())
        }
    }
    LaunchedEffect(channelScheduleUid, channelScheduleOffset, timelineVersion) {
        val uid = channelScheduleUid ?: return@LaunchedEffect
        val response = Repository.run(
            context,
            command(
                "timeline",
                "offset" to JsonPrimitive(channelScheduleOffset),
                "zone" to JsonPrimitive(ZoneId.systemDefault().id),
                "uid" to JsonPrimitive(uid),
            ),
        )
        response.data?.takeUnless { it == JsonNull }?.let {
            channelTimeline = runCatching {
                wire.decodeFromJsonElement(Timeline.serializer(), it)
            }.getOrDefault(Timeline())
        }
    }

    BackHandler(detailUid != null || settingsSection != null || page != Page.Watch) {
        when {
            detailUid != null -> detailUid = null
            settingsSection != null -> settingsSection = null
            else -> page = Page.Watch
        }
    }

    var dockHeight by remember { mutableIntStateOf(0) }
    val showDock = detailChannel == null && settingsSection == null
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val bottomInset = if (showDock) {
        with(LocalDensity.current) { dockHeight.toDp().coerceAtLeast(72.dp) + 12.dp }
    } else {
        navBottom + 16.dp
    }
    val backdrop = rememberLayerBackdrop()
    val sc = LocalStationColors.current

    Box(Modifier.fillMaxSize().imePadding()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop)
                .background(sc.canvas)
                .statusBarsPadding(),
        ) {
            if (detailChannel != null) {
                ChannelDetailPage(
                    channel = detailChannel,
                    globalAlerts = station.preferences.alerts,
                    upcoming = channelUpcoming,
                    busy = busy,
                    bottomInset = bottomInset,
                    onBack = { detailUid = null },
                    onOpenRoom = { OpenRoomActivity.open(context, detailChannel.room.id) },
                    onOpenProfile = { OpenRoomActivity.profile(context, detailChannel.room.uid) },
                    onOpenSchedule = {
                        channelScheduleOffset = 0
                        channelScheduleUid = detailChannel.room.uid
                    },
                    onToggleAlerts = { enabled ->
                        perform(
                            command(
                                "channelAlerts",
                                "uid" to JsonPrimitive(detailChannel.room.uid),
                                "enabled" to JsonPrimitive(enabled),
                            )
                        )
                    },
                    onOpenRules = { openRules(detailChannel.room.uid) },
                    onRemove = {
                        perform(command("remove", "uid" to JsonPrimitive(detailChannel.room.uid))) {
                            detailUid = null
                            timelineVersion++
                        }
                    },
                )
            } else {
                when (page) {
                    Page.Watch -> WatchPage(
                        station = station,
                        refreshing = refreshing,
                        issue = loadError ?: issue,
                        onDismissIssue = {
                            loadError = null
                            issue = null
                        },
                        bottomInset = bottomInset,
                        add = { follow = true },
                        refresh = { refresh(true) },
                        openRoom = { OpenRoomActivity.open(context, it) },
                        openDetail = { detailUid = it },
                    )

                    Page.Timeline -> TimelinePage(
                        timeline = timeline,
                        offset = weekOffset,
                        syncing = syncingFeeds,
                        issue = timelineIssue,
                        onDismissIssue = { timelineIssue = null },
                        bottomInset = bottomInset,
                        move = { weekOffset = it },
                        onAdd = {
                            feedEditor = null
                            feedDefaultUid = null
                            editingFeed = true
                        },
                        onEdit = {
                            feedEditor = it
                            feedDefaultUid = it.uid
                            editingFeed = true
                        },
                        onToggleFeedVisible = { feed, visible ->
                            perform(
                                command(
                                    "showFeed",
                                    "id" to JsonPrimitive(feed.id),
                                    "visible" to JsonPrimitive(visible),
                                )
                            ) {
                                timelineVersion++
                            }
                        },
                        onRefresh = ::refreshFeeds,
                    )

                    Page.Settings -> SettingsPage(
                        section = settingsSection,
                        select = { settingsSection = it },
                        bottomInset = bottomInset,
                        preferences = station.preferences,
                        style = style,
                        setStyle = {
                            runCatching { MaterialStyle.save(context, it) }
                                .onSuccess { _ -> style = it; LiveWidget.refreshAll(context) }
                                .onFailure { show("无法保存材质设置") }
                        },
                        save = { perform(it) },
                        onAlerts = { enabled ->
                            perform(command("alerts", "enabled" to JsonPrimitive(enabled))) {
                                if (enabled) askNotifications()
                            }
                        },
                        onRules = { openRules(null) },
                        onRequestPermission = ::askNotifications,
                        importDraft = importDraft,
                        configStatus = configStatus,
                        configError = configError,
                        davState = davState,
                        onWebDav = { action, account, password ->
                            scope.launch {
                                if (webDav.execute(action, account, password)) appliedWebDav()
                            }
                        },
                        busy = busy,
                        onExport = { scopes ->
                            perform(
                                command("export", "scopes" to JsonArray(scopes.map(::JsonPrimitive)))
                            ) { response ->
                                exportText = response.data?.jsonPrimitive?.content
                                if (exportText != null) exportBackup.launch("Live-Watcher-配置.json")
                            }
                        },
                        onPickImportFile = {
                            chooseBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream"))
                        },
                        onConfirmImport = { backup, scopes ->
                            perform(
                                command(
                                    "import",
                                    "backup" to JsonPrimitive(backup),
                                    "scopes" to JsonArray(scopes.map(::JsonPrimitive)),
                                )
                            ) { response ->
                                importDraft = null
                                timelineVersion++
                                refresh(true)
                                val skipped = response.data?.takeUnless { it == JsonNull }?.let {
                                    runCatching { wire.decodeFromJsonElement(ImportResult.serializer(), it).skippedReminders }
                                        .getOrDefault(0)
                                } ?: 0
                                configError = null
                                configStatus = if (skipped > 0) {
                                    "导入完成。已跳过 $skipped 条未关注主播的单独提醒。"
                                } else {
                                    "已导入所选项目。"
                                }
                            }
                        },
                        onCancelImport = {
                            importDraft = null
                            configError = null
                        },
                        onClearConfigFeedback = {
                            configStatus = null
                            configError = null
                        },
                    )
                }
            }
        }

        if (showDock) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .onSizeChanged { dockHeight = it.height }
                    .navigationBarsPadding(),
            ) {
                StationNavigation(
                    page = page,
                    liveCount = station.live.size,
                    change = {
                        settingsSection = null
                        detailUid = null
                        page = it
                    },
                    backdrop = backdrop,
                    style = style,
                    dark = dark,
                )
            }
        }
    }

    if (follow) {
        FollowSheet(
            busy = busy,
            dismiss = { follow = false },
        ) { input ->
            perform(command("follow", "input" to JsonPrimitive(input))) {
                follow = false
                if (station.preferences.alerts) askNotifications()
            }
        }
    }

    if (scheduleChannel != null && !editingFeed) {
        ChannelScheduleSheet(
            channel = scheduleChannel,
            timeline = channelTimeline,
            offset = channelScheduleOffset,
            syncing = syncingFeeds,
            move = { channelScheduleOffset = it },
            dismiss = { channelScheduleUid = null },
            onAddFeed = {
                feedEditor = null
                feedDefaultUid = scheduleChannel.room.uid
                editingFeed = true
            },
            onEditFeed = { feed ->
                feedEditor = feed
                feedDefaultUid = feed.uid
                editingFeed = true
            },
            onRefresh = ::refreshFeeds,
        )
    }

    if (rulesOpen) {
        RulesSheet(
            areas = availableAreas(areas, station.channels),
            globalRules = station.preferences.effectiveRules,
            channel = rulesChannel,
            busy = busy,
            dismiss = { rulesOpen = false },
            inheritRules = { uid ->
                perform(command("inheritRules", "uid" to JsonPrimitive(uid)))
            },
            resetRules = { uid ->
                perform(command("resetRules", "uid" to nullable(uid)))
            },
            setRule = { uid, group, subgroup, allowed ->
                perform(
                    command(
                        "rule",
                        "uid" to nullable(uid),
                        "group" to nullable(group),
                        "subgroup" to nullable(subgroup),
                        "allowed" to JsonPrimitive(allowed),
                    )
                )
            },
        )
    }

    if (editingFeed) {
        FeedSheet(
            feed = feedEditor,
            defaultUid = feedDefaultUid,
            channels = station.channels,
            busy = busy,
            dismiss = { editingFeed = false },
            save = { url, uid ->
                perform(command("saveFeed", "id" to nullable(feedEditor?.id), "url" to JsonPrimitive(url), "uid" to nullable(uid))) {
                    editingFeed = false
                    timelineVersion++
                }
            },
            showOnTimeline = { feed, visible ->
                perform(command("showFeed", "id" to JsonPrimitive(feed.id), "visible" to JsonPrimitive(visible))) {
                    editingFeed = false
                    timelineVersion++
                }
            },
            remove = { feed ->
                perform(command("removeFeed", "id" to JsonPrimitive(feed.id))) {
                    editingFeed = false
                    timelineVersion++
                }
            },
        )
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String {
    context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
        if (cursor.moveToFirst()) {
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0) {
                cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
    }
    return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "配置文件.json"
}

private fun nullable(value: Number?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull
private fun nullable(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull
