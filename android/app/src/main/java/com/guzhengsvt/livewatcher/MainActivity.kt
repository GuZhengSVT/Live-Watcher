package com.guzhengsvt.livewatcher

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
    var style by remember { mutableStateOf(MaterialStyle.read(context)) }
    var busy by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var loaded by remember { mutableStateOf(false) }
    var timelineRead by remember { mutableStateOf(false) }
    var issue by remember { mutableStateOf<String?>(null) }
    var follow by rememberSaveable { mutableStateOf(false) }
    var selectedUid by rememberSaveable { mutableStateOf<Long?>(null) }
    var rules by rememberSaveable { mutableStateOf(false) }
    var areas by remember { mutableStateOf(emptyList<Area>()) }
    var feedEditor by remember { mutableStateOf<Feed?>(null) }
    var editingFeed by rememberSaveable { mutableStateOf(false) }
    var timeline by remember { mutableStateOf(Timeline()) }
    var weekOffset by rememberSaveable { mutableStateOf(0) }
    var timelineVersion by remember { mutableStateOf(0) }
    var exportText by remember { mutableStateOf<String?>(null) }
    var importText by remember { mutableStateOf<String?>(null) }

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
                        requireNotNull(context.contentResolver.openOutputStream(uri)).use { it.write(backup.encodeToByteArray()) }
                    }
                }
                show(if (result.isSuccess) "配置已导出" else "无法保存配置文件")
            }
        }
    }
    val chooseBackup = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    runCatching {
                        val stream = requireNotNull(context.contentResolver.openInputStream(uri))
                        val max = 16 * 1024 * 1024
                        val bytes = stream.use { it.readNBytes(max + 1) }
                        require(bytes.size <= max)
                        bytes.decodeToString()
                    }
                }
                result.onSuccess { importText = it }.onFailure { show("无法读取配置文件") }
            }
        }
    }
    val channel = station.channels.firstOrNull { it.room.uid == selectedUid }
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
    fun openRules() {
        rules = true
        if (areas.isEmpty()) {
            scope.launch {
                Repository.run(context, command("areas")).data?.let {
                    areas = wire.decodeFromJsonElement(kotlinx.serialization.builtins.ListSerializer(Area.serializer()), it)
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        loadError = Repository.run(context, command("load")).error
        loaded = loadError == null
        withContext(Dispatchers.IO) { LiveWidget.publishPreviews(context) }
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
        val response = Repository.run(context, command("timeline",
            "offset" to JsonPrimitive(weekOffset), "zone" to JsonPrimitive(ZoneId.systemDefault().id)))
        if (response.error != null) show(response.error)
        response.data?.takeUnless { it == JsonNull }?.let {
            timeline = wire.decodeFromJsonElement(Timeline.serializer(), it)
            timelineRead = response.issue == null
        }
        if (page == Page.Timeline && response.issue != null) show(response.issue)
    }
    BackHandler(page != Page.Watch) {
        if (settingsSection != null) settingsSection = null else page = Page.Watch
    }

    var dockHeight by remember { mutableIntStateOf(0) }
    val bottomInset = with(LocalDensity.current) { dockHeight.toDp().coerceAtLeast(72.dp) + 12.dp }
    val backdrop = rememberLayerBackdrop()
    val scheme = MiuixTheme.colorScheme
    val background = Brush.verticalGradient(listOf(
        scheme.background, scheme.background,
        if (station.preferences.appearance.palette in setOf("white", "black")) scheme.background
        else scheme.primary.copy(alpha = .06f),
    ))
    Box(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.fillMaxSize().layerBackdrop(backdrop).background(scheme.background)
            .background(background).statusBarsPadding()) {
            StationHeader(page, settingsSection) { settingsSection = null }
            when (page) {
                Page.Watch -> WatchPage(station, refreshing, loadError ?: issue, bottomInset, { follow = true }, { refresh(true) },
                    { OpenRoomActivity.open(context, it) }, { selectedUid = it })
                Page.Timeline -> TimelinePage(timeline, weekOffset, bottomInset, { weekOffset = it },
                    onAdd = { feedEditor = null; editingFeed = true },
                    onEdit = { feedEditor = it; editingFeed = true },
                    onRefresh = {
                        perform(command("refreshFeeds", "force" to JsonPrimitive(true))) {
                            timelineVersion++
                            it.issue?.let(::show)
                        }
                    },
                )
                Page.Settings -> SettingsPage(
                    settingsSection, { settingsSection = it }, bottomInset, station.preferences, style,
                    setStyle = {
                        runCatching { MaterialStyle.save(context, it) }
                            .onSuccess { _ -> style = it; LiveWidget.refreshAll(context) }
                            .onFailure { show("无法保存材质设置") }
                    },
                    save = { perform(it) },
                    onAlerts = {
                        perform(command("alerts", "enabled" to JsonPrimitive(it))) { _ ->
                            if (it) askNotifications()
                        }
                    },
                    onRules = { selectedUid = null; openRules() },
                    onExport = {
                        perform(command("export")) {
                            exportText = it.data?.jsonPrimitive?.content
                            if (exportText != null) exportBackup.launch("live-watcher-configuration.json")
                        }
                    },
                    onImport = { chooseBackup.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                    onRequestPermission = ::askNotifications,
                )
            }
        }
        Box(Modifier.align(Alignment.BottomCenter).onSizeChanged { dockHeight = it.height }.navigationBarsPadding()) {
            StationNavigation(page, {
                settingsSection = null
                page = it
            }, backdrop, style, dark)
        }
    }

    if (follow) {
        TextEntryDialog("添加 UP 主", "UID、个人空间或直播间链接", "", busy, { follow = false }) { input ->
            perform(command("follow", "input" to JsonPrimitive(input))) {
                follow = false
                if (station.preferences.alerts) askNotifications()
            }
        }
    }
    if (channel != null && !rules && !editingFeed) {
        ChannelDialog(channel, busy, { selectedUid = null },
            onAlert = { perform(command("channelAlerts", "uid" to JsonPrimitive(channel.room.uid), "enabled" to JsonPrimitive(it))) },
            onRules = ::openRules,
            onSchedule = {
                feedEditor = timeline.feeds.firstOrNull { it.uid == channel.room.uid }
                editingFeed = true
            },
            onProfile = { OpenRoomActivity.profile(context, channel.room.uid) },
            onRemove = {
                perform(command("remove", "uid" to JsonPrimitive(channel.room.uid))) {
                    selectedUid = null
                    timelineVersion++
                }
            },
        )
    }
    if (rules) {
        val dismiss = { rules = false }
        RulesDialog(areas, channel?.categoryRules ?: station.preferences.effectiveRules, channel, busy, dismiss,
            reset = { uid -> perform(command("inheritRules", "uid" to JsonPrimitive(uid))) },
            set = { group, subgroup, allowed ->
                perform(command("rule", "uid" to nullable(channel?.room?.uid), "group" to nullable(group),
                    "subgroup" to nullable(subgroup), "allowed" to JsonPrimitive(allowed)))
            },
        )
    }
    if (editingFeed) {
        FeedDialog(feedEditor, channel?.room?.uid, station.channels, busy,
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
    importText?.let { backup ->
        ConfirmDialog("导入配置", "将文件中的关注、提醒、外观和周表合并到现有配置。", "导入", busy,
            dismiss = { importText = null }) {
            perform(command("import", "backup" to JsonPrimitive(backup))) {
                importText = null
                timelineVersion++
                refresh(true)
                show("配置已导入")
            }
        }
    }
}

private fun nullable(value: Number?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull
private fun nullable(value: String?): JsonElement = value?.let(::JsonPrimitive) ?: JsonNull
