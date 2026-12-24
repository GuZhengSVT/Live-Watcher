package com.guzhengsvt.livewatcher.eink.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.OpenableColumns
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.guzhengsvt.livewatcher.eink.core.BackupScope
import com.guzhengsvt.livewatcher.eink.core.EinkPrefs
import com.guzhengsvt.livewatcher.eink.core.Room
import com.guzhengsvt.livewatcher.eink.core.Station
import com.guzhengsvt.livewatcher.eink.core.TimelineEvent
import com.guzhengsvt.livewatcher.eink.core.TimelineViewData
import com.guzhengsvt.livewatcher.eink.data.LinkOpener
import com.guzhengsvt.livewatcher.eink.data.StationRepository
import com.guzhengsvt.livewatcher.eink.data.WatchWorker
import com.guzhengsvt.livewatcher.sync.WebDavSync
import java.io.ByteArrayOutputStream
import java.time.LocalTime
import java.time.ZoneId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class MainActivity : ComponentActivity(), EinkHost {
    private enum class Page(val label: String) {
        Dashboard("看板"),
        Watch("关注"),
        Timeline("时间线"),
        Settings("设置"),
    }

    private lateinit var rootFrame: FrameLayout
    private lateinit var shellContainer: LinearLayout
    private lateinit var navHost: LinearLayout
    private lateinit var contentHost: FrameLayout
    private lateinit var refreshOverlay: View
    private lateinit var refreshHelper: EinkRefreshHelper

    private lateinit var dashboardView: DashboardView
    private lateinit var watchView: WatchView
    private lateinit var channelDetailView: ChannelDetailView
    private lateinit var timelineView: TimelineView
    private lateinit var settingsView: SettingsView

    private var activePage: Page = Page.Dashboard
    private var restoredTabFromBundle = false
    private var detailUid: Long? = null
    private var settingsSection: SettingsSection? = null
    private var weekOffset: Int = 0
    private var dashboardFullscreen: Boolean = false
    private var pageTurnsSinceRefresh: Int = 0

    private var station: Station = Station()
    private var einkPrefs: EinkPrefs = EinkPrefs()
    private var timeline: TimelineViewData = TimelineViewData()
    private var dashboardUpcoming: List<TimelineEvent> = emptyList()
    private var detailUpcoming: com.guzhengsvt.livewatcher.eink.core.ChannelUpcomingData =
        com.guzhengsvt.livewatcher.eink.core.ChannelUpcomingData()

    private var loaded: Boolean = false
    private var timelineRead: Boolean = false
    private var busy: Boolean = false
    private var refreshing: Boolean = false
    private var syncingFeeds: Boolean = false
    private var loadError: String? = null
    private var issue: String? = null
    private var timelineIssue: String? = null

    private var exportPendingText: String? = null
    private var importDraft: EinkImportDraft? = null
    private var configStatus: String? = null
    private var configError: String? = null
    private val webDav by lazy { WebDavSync(this, StationRepository) }
    private var requestedNotificationPermission: Boolean = false

    private var pollJob: Job? = null

    private val requestNotificationLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { renderCurrent() }

    private val createBackupLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        val text = exportPendingText
        exportPendingText = null
        if (uri == null || text == null) return@registerForActivityResult
        lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(text.toByteArray(Charsets.UTF_8))
                    } ?: error("无法打开输出流")
                }.isSuccess
            }
            if (ok) {
                configError = null
                configStatus = "已导出配置。"
            } else {
                configStatus = null
                configError = "无法保存配置文件。"
            }
            renderCurrent()
        }
    }

    private val openBackupLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@registerForActivityResult
        lifecycleScope.launch {
            val readRes = withContext(Dispatchers.IO) {
                runCatching {
                    val stream = contentResolver.openInputStream(uri) ?: error("无法打开文件")
                    val max = 16 * 1024 * 1024
                    val buffer = ByteArray(16 * 1024)
                    val out = ByteArrayOutputStream()
                    var total = 0
                    stream.use { input ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            total += read
                            if (total > max) throw IllegalArgumentException("配置文件超过 16 MB 上限。")
                            out.write(buffer, 0, read)
                        }
                    }
                    val filename = queryDisplayName(this@MainActivity, uri)
                    filename to out.toByteArray()
                }
            }
            readRes.onSuccess { (filename, bytes) ->
                val inspect = StationRepository.inspectBackup(bytes)
                if (inspect.error != null || inspect.value == null) {
                    configStatus = null
                    configError = inspect.error ?: "配置文件无法识别。"
                } else {
                    configStatus = null
                    configError = null
                    importDraft = EinkImportDraft(
                        filename = filename,
                        rawJson = bytes.toString(Charsets.UTF_8),
                        availableScopes = inspect.value,
                    )
                }
            }.onFailure { err ->
                configStatus = null
                configError = err.message ?: "无法读取配置文件。"
            }
            renderCurrent()
        }
    }

    private val backCallback = object : OnBackPressedCallback(true) {
        override fun handleOnBackPressed() {
            when {
                dashboardFullscreen -> {
                    dashboardFullscreen = false
                    renderCurrent()
                }
                detailUid != null -> {
                    detailUid = null
                    renderCurrent()
                }
                activePage == Page.Settings && settingsSection != null -> {
                    settingsSection = null
                    renderCurrent()
                }
                activePage != defaultHomePage() -> {
                    activePage = defaultHomePage()
                    renderCurrent()
                }
                else -> {
                    isEnabled = false
                    onBackPressedDispatcher.onBackPressed()
                    isEnabled = true
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        rootFrame = FrameLayout(this)
        shellContainer = LinearLayout(this)
        navHost = LinearLayout(this)
        contentHost = FrameLayout(this)
        refreshOverlay = View(this).apply { visibility = View.GONE }
        refreshHelper = EinkRefreshHelper(refreshOverlay)

        rootFrame.addView(
            shellContainer,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        rootFrame.addView(
            refreshOverlay,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            ),
        )
        setContentView(rootFrame)

        dashboardView = DashboardView(this, this)
        watchView = WatchView(this, this)
        channelDetailView = ChannelDetailView(this, this)
        timelineView = TimelineView(this, this)
        settingsView = SettingsView(this, this)

        if (savedInstanceState != null) {
            restoredTabFromBundle = true
            activePage = savedInstanceState.getString(KEY_PAGE)
                ?.let { name -> Page.entries.firstOrNull { it.name == name } }
                ?: Page.Dashboard
            detailUid = if (savedInstanceState.containsKey(KEY_DETAIL_UID)) {
                savedInstanceState.getLong(KEY_DETAIL_UID)
            } else null
            settingsSection = savedInstanceState.getString(KEY_SETTINGS_SECTION)
                ?.let { name -> SettingsSection.entries.firstOrNull { it.name == name } }
            weekOffset = savedInstanceState.getInt(KEY_WEEK_OFFSET, 0)
            watchView.restoreState(
                savedInstanceState.getInt(KEY_WATCH_FILTER, 0),
                savedInstanceState.getInt(KEY_WATCH_PAGE, 0),
            )
            dashboardView.restorePage(savedInstanceState.getInt(KEY_DASHBOARD_PAGE, 0))
            dashboardFullscreen = savedInstanceState.getBoolean(KEY_FULLSCREEN, false)
        }

        onBackPressedDispatcher.addCallback(this, backCallback)
        setupShellLayout()
        observeDataAndLoops()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PAGE, activePage.name)
        detailUid?.let { outState.putLong(KEY_DETAIL_UID, it) }
        settingsSection?.let { outState.putString(KEY_SETTINGS_SECTION, it.name) }
        outState.putInt(KEY_WEEK_OFFSET, weekOffset)
        outState.putInt(KEY_WATCH_FILTER, watchView.currentFilter())
        outState.putInt(KEY_WATCH_PAGE, watchView.currentPage())
        outState.putInt(KEY_DASHBOARD_PAGE, dashboardView.currentPage())
        outState.putBoolean(KEY_FULLSCREEN, dashboardFullscreen)
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (einkPrefs.volumeKeyPaging && currentFocus !is EditText) {
            val isNext = event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_PAGE_DOWN ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_RIGHT
            val isPrev = event.keyCode == KeyEvent.KEYCODE_VOLUME_UP ||
                event.keyCode == KeyEvent.KEYCODE_PAGE_UP ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_LEFT
            if (isNext || isPrev) {
                if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                    if (isNext) dispatchPageNext() else dispatchPagePrev()
                }
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun dispatchPageNext() {
        when {
            detailUid != null -> channelDetailView.pageNext()
            activePage == Page.Dashboard -> dashboardView.pageNext()
            activePage == Page.Watch -> watchView.pageNext()
            activePage == Page.Timeline -> timelineView.pageNext()
            activePage == Page.Settings -> settingsView.pageNext()
        }
    }

    private fun dispatchPagePrev() {
        when {
            detailUid != null -> channelDetailView.pagePrev()
            activePage == Page.Dashboard -> dashboardView.pagePrev()
            activePage == Page.Watch -> watchView.pagePrev()
            activePage == Page.Timeline -> timelineView.pagePrev()
            activePage == Page.Settings -> settingsView.pagePrev()
        }
    }

    private fun defaultHomePage(): Page =
        if (einkPrefs.startOnDashboard) Page.Dashboard else Page.Watch

    private fun isLandscape(): Boolean = resources.configuration.screenWidthDp >= 560

    private fun currentStyle(): EinkStyle {
        val scale = (station.preferences.appearance.fontSize.toFloat().coerceIn(12f, 22f) / 14f)
        return EinkStyle(
            context = this,
            palette = EinkPalette.of(einkPrefs.highContrastDark),
            fontScale = scale,
            textOnly = einkPrefs.textOnlyMode,
        )
    }

    private fun setupShellLayout() {
        shellContainer.removeAllViews()
        val style = currentStyle()
        shellContainer.setBackgroundColor(style.palette.canvas)

        val landscape = isLandscape()
        val showNav = !(dashboardFullscreen && activePage == Page.Dashboard && detailUid == null)

        if (landscape) {
            shellContainer.orientation = LinearLayout.HORIZONTAL
            if (showNav) {
                shellContainer.addView(
                    navHost,
                    LinearLayout.LayoutParams(style.dp(82), ViewGroup.LayoutParams.MATCH_PARENT),
                )
                shellContainer.addView(style.vDivider(1.5f, style.palette.strongBorder))
            }
            shellContainer.addView(
                contentHost,
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f),
            )
        } else {
            shellContainer.orientation = LinearLayout.VERTICAL
            shellContainer.addView(
                contentHost,
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f),
            )
            if (showNav) {
                shellContainer.addView(style.divider(1.5f, style.palette.strongBorder))
                shellContainer.addView(
                    navHost,
                    LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ),
                )
            }
        }
    }

    private fun observeDataAndLoops() {
        lifecycleScope.launch {
            val res = StationRepository.load(this@MainActivity)
            loadError = res.error
            loaded = res.error == null
            if (!restoredTabFromBundle) {
                activePage = if (StationRepository.einkPrefs.value.startOnDashboard) {
                    Page.Dashboard
                } else {
                    Page.Watch
                }
            }
            reloadTimelineData()
            renderCurrent()
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                webDav.foreground(::appliedWebDav)
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    webDav.state.collect {
                        if (activePage == Page.Settings && settingsSection == SettingsSection.WebDav) renderCurrent()
                    }
                }
                launch {
                    StationRepository.station.collect { st ->
                        val intervalChanged = station.preferences.interval != st.preferences.interval
                        val channelsChanged = station.channels.size != st.channels.size
                        station = st
                        if (detailUid != null && st.channels.none { it.id == detailUid }) {
                            detailUid = null
                        }
                        if (loaded && (st.channels.isNotEmpty() || timelineRead)) {
                            WatchWorker.schedule(
                                this@MainActivity,
                                st,
                                timeline.feeds.isNotEmpty().takeIf { timelineRead },
                            )
                        }
                        if (intervalChanged || channelsChanged) restartPollingLoop()
                        renderCurrent()
                    }
                }
                launch {
                    StationRepository.einkPrefs.collect { prefs ->
                        einkPrefs = prefs
                        renderCurrent()
                    }
                }
                launch {
                    // Minute-aligned clock update for Dashboard & Timeline
                    while (true) {
                        val now = LocalTime.now()
                        val waitMs = ((60 - now.second) * 1000L).coerceAtLeast(1000L) + 50L
                        delay(waitMs)
                        dashboardView.updateClock()
                        timelineView.updateClock()
                    }
                }
            }
        }
    }

    private fun appliedWebDav() {
        reloadTimelineData()
        refreshInternal(force = true)
    }

    private fun restartPollingLoop() {
        pollJob?.cancel()
        if (station.channels.isEmpty()) return
        pollJob = lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (true) {
                    refreshInternal(force = false)
                    delay(station.preferences.interval * 1000L)
                }
            }
        }
    }

    private fun reloadTimelineData() {
        lifecycleScope.launch {
            val res = StationRepository.getTimeline(this@MainActivity, weekOffset, ZoneId.systemDefault())
            if (res.error != null) toast(res.error)
            res.value?.let {
                timeline = it
                timelineRead = res.issue == null
            }
            timelineIssue = res.issue
            dashboardUpcoming = StationRepository.getDashboardUpcoming(this@MainActivity, ZoneId.systemDefault())
            detailUid?.let { uid ->
                StationRepository.getChannelUpcoming(this@MainActivity, uid, ZoneId.systemDefault()).value?.let {
                    detailUpcoming = it
                }
            }
            if (loaded && (station.channels.isNotEmpty() || timelineRead)) {
                WatchWorker.schedule(
                    this@MainActivity,
                    station,
                    timeline.feeds.isNotEmpty().takeIf { timelineRead },
                )
            }
            renderCurrent()
        }
    }

    private fun refreshInternal(force: Boolean) {
        if (refreshing || station.channels.isEmpty()) return
        refreshing = true
        renderCurrent()
        lifecycleScope.launch {
            try {
                val res = StationRepository.refresh(this@MainActivity, force)
                issue = res.error ?: res.issue
                dashboardUpcoming = StationRepository.getDashboardUpcoming(this@MainActivity, ZoneId.systemDefault())
            } finally {
                refreshing = false
                renderCurrent()
            }
        }
    }

    private fun applyWindowPolicy(style: EinkStyle) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val lightIcons = !style.palette.isDark
        controller.isAppearanceLightStatusBars = lightIcons
        controller.isAppearanceLightNavigationBars = lightIcons
        window.statusBarColor = style.palette.canvas
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            window.navigationBarColor = style.palette.canvas
        }

        val inDashboard = activePage == Page.Dashboard && detailUid == null
        if (inDashboard && einkPrefs.keepScreenOnDashboard) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }

        if (inDashboard && dashboardFullscreen) {
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    private fun renderCurrent() {
        val style = currentStyle()
        applyWindowPolicy(style)
        setupShellLayout()
        renderNavigation(style)

        val detailChannel = detailUid?.let { uid -> station.channels.firstOrNull { it.id == uid } }
        contentHost.removeAllViews()
        contentHost.setBackgroundColor(style.palette.canvas)

        val landscape = isLandscape()
        if (detailChannel != null) {
            channelDetailView.bind(
                style = style,
                channel = detailChannel,
                globalAlerts = station.preferences.alerts,
                upcoming = detailUpcoming,
                busy = busy,
                onToggleAlerts = { enabled ->
                    runBusy { StationRepository.updateChannelAlerts(this, detailChannel.id, enabled) }
                },
                onRemove = {
                    runBusy {
                        val res = StationRepository.removeChannel(this, detailChannel.id)
                        if (res.error == null) {
                            detailUid = null
                            reloadTimelineData()
                        }
                        res
                    }
                },
            )
            contentHost.addView(
                channelDetailView,
                FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
            )
            return
        }

        when (activePage) {
            Page.Dashboard -> {
                dashboardView.bind(
                    style = style,
                    station = station,
                    upcoming = dashboardUpcoming,
                    showSchedule = einkPrefs.dashboardShowSchedule,
                    refreshing = refreshing,
                    fullscreen = dashboardFullscreen,
                    isLandscape = landscape,
                )
                contentHost.addView(
                    dashboardView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
            Page.Watch -> {
                watchView.bind(
                    style = style,
                    station = station,
                    refreshing = refreshing,
                    issue = loadError ?: issue,
                    isLandscape = landscape,
                    onDismissIssue = {
                        loadError = null
                        issue = null
                        renderCurrent()
                    },
                )
                contentHost.addView(
                    watchView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
            Page.Timeline -> {
                timelineView.bind(
                    style = style,
                    timeline = timeline,
                    offset = weekOffset,
                    syncing = syncingFeeds,
                    issue = timelineIssue,
                    onMoveWeek = { nextOffset ->
                        weekOffset = nextOffset
                        reloadTimelineData()
                    },
                    onDismissIssue = {
                        timelineIssue = null
                        renderCurrent()
                    },
                )
                contentHost.addView(
                    timelineView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
            Page.Settings -> {
                settingsView.bind(
                    style = style,
                    section = settingsSection,
                    preferences = station.preferences,
                    einkPrefs = einkPrefs,
                    importDraft = importDraft,
                    configStatus = configStatus,
                    configError = configError,
                    davState = webDav.state.value,
                    onWebDav = { action, account, password ->
                        lifecycleScope.launch {
                            if (webDav.execute(action, account, password)) appliedWebDav()
                        }
                    },
                    busy = busy,
                    onSelectSection = { next ->
                        settingsSection = next
                        renderCurrent()
                    },
                    onSavePreferences = { nextPrefs ->
                        runBusy { StationRepository.updatePreferences(this) { nextPrefs } }
                    },
                    onSaveEinkPrefs = { updater ->
                        lifecycleScope.launch {
                            StationRepository.updateEinkPrefs(this@MainActivity, updater)
                        }
                    },
                    onAlertsChanged = { enabled ->
                        runBusy {
                            val res = StationRepository.updatePreferences(this) { it.copy(alerts = enabled) }
                            if (res.error == null && enabled) askNotificationPermissionIfNeeded()
                            res
                        }
                    },
                    onRequestNotificationPermission = { openOrRequestNotificationPermission() },
                    onExport = { scopeKeys ->
                        if (busy) return@bind
                        busy = true
                        renderCurrent()
                        lifecycleScope.launch {
                            try {
                                val res = StationRepository.exportBackup(this@MainActivity, scopeKeys)
                                if (res.error != null || res.value == null) {
                                    toast(res.error ?: "导出失败")
                                } else {
                                    exportPendingText = res.value
                                    createBackupLauncher.launch("Live-Watcher-配置.json")
                                }
                            } finally {
                                busy = false
                                renderCurrent()
                            }
                        }
                    },
                    onPickImport = {
                        openBackupLauncher.launch(
                            arrayOf("application/json", "text/plain", "application/octet-stream"),
                        )
                    },
                    onConfirmImport = { rawJson, scopeKeys ->
                        if (busy) return@bind
                        busy = true
                        renderCurrent()
                        lifecycleScope.launch {
                            try {
                                val res = StationRepository.importBackup(this@MainActivity, rawJson, scopeKeys)
                                if (res.error != null) {
                                    configStatus = null
                                    configError = res.error
                                } else {
                                    importDraft = null
                                    reloadTimelineData()
                                    refreshInternal(force = true)
                                    val skipped = res.value ?: 0
                                    configError = null
                                    configStatus = if (skipped > 0) {
                                        "导入完成。已跳过 $skipped 条未关注主播的单独提醒。"
                                    } else {
                                        "已导入所选项目。"
                                    }
                                }
                            } finally {
                                busy = false
                                renderCurrent()
                            }
                        }
                    },
                    onCancelImport = {
                        importDraft = null
                        configError = null
                        renderCurrent()
                    },
                    onClearConfigFeedback = {
                        configStatus = null
                        configError = null
                    },
                )
                contentHost.addView(
                    settingsView,
                    FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                )
            }
        }
    }

    private fun renderNavigation(style: EinkStyle) {
        navHost.removeAllViews()
        val landscape = isLandscape()
        navHost.setBackgroundColor(style.palette.canvas)
        val liveCount = station.live().size

        if (landscape) {
            navHost.orientation = LinearLayout.VERTICAL
            val p = style.dp(6)
            navHost.setPadding(p, style.dp(8), p, style.dp(8))
            Page.entries.forEach { tab ->
                val selected = detailUid == null && activePage == tab
                val btn = TextView(this).apply {
                    text = buildTabLabel(tab, liveCount)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sp(13.5f))
                    typeface = if (selected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(if (selected) style.palette.accentFg else style.palette.ink)
                    background = if (selected) {
                        style.boxDrawable(style.palette.accentBg, style.palette.strongBorder, 1.5f, 5f)
                    } else {
                        style.pressableDrawable(
                            style.palette.surface,
                            style.palette.pressedFill,
                            style.palette.hairline,
                            1f,
                            5f,
                        )
                    }
                    val pv = style.dp(11)
                    setPadding(style.dp(4), pv, style.dp(4), pv)
                    setOnClickListener { switchTab(tab) }
                }
                navHost.addView(
                    btn,
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = style.dp(6)
                    },
                )
            }
            navHost.addView(View(this), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            navHost.addView(
                style.button("清残", compact = true) { triggerFullRefresh() },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
            )
        } else {
            navHost.orientation = LinearLayout.HORIZONTAL
            val p = style.dp(5)
            navHost.setPadding(p, p, p, p)
            Page.entries.forEachIndexed { idx, tab ->
                val selected = detailUid == null && activePage == tab
                val btn = TextView(this).apply {
                    text = buildTabLabel(tab, liveCount)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sp(13f))
                    typeface = if (selected) android.graphics.Typeface.DEFAULT_BOLD else android.graphics.Typeface.DEFAULT
                    gravity = Gravity.CENTER
                    includeFontPadding = false
                    setTextColor(if (selected) style.palette.accentFg else style.palette.ink)
                    background = if (selected) {
                        style.boxDrawable(style.palette.accentBg, style.palette.strongBorder, 1.5f, 4f)
                    } else {
                        style.pressableDrawable(
                            style.palette.surface,
                            style.palette.pressedFill,
                            0,
                            0f,
                            4f,
                        )
                    }
                    val pv = style.dp(9)
                    setPadding(style.dp(4), pv, style.dp(4), pv)
                    setOnClickListener { switchTab(tab) }
                }
                navHost.addView(
                    btn,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) marginStart = style.dp(4)
                    },
                )
            }
        }
    }

    private fun buildTabLabel(tab: Page, liveCount: Int): String =
        if ((tab == Page.Dashboard || tab == Page.Watch) && liveCount > 0) {
            "${tab.label}·$liveCount"
        } else {
            tab.label
        }

    private fun switchTab(tab: Page) {
        dashboardFullscreen = false
        detailUid = null
        settingsSection = null
        activePage = tab
        renderCurrent()
    }

    private fun runBusy(block: suspend () -> com.guzhengsvt.livewatcher.eink.data.OpResult<*>) {
        if (busy) return
        busy = true
        renderCurrent()
        lifecycleScope.launch {
            try {
                val res = block()
                res.error?.let(::toast)
            } finally {
                busy = false
                renderCurrent()
            }
        }
    }

    private fun askNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestedNotificationPermission = true
            requestNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openOrRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !requestedNotificationPermission &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestedNotificationPermission = true
            requestNotificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
        try {
            startActivity(intent)
        } catch (_: ActivityNotFoundException) {
            toast("请在系统设置中管理应用通知权限。")
        }
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    // EinkHost implementation

    override fun openRoomAction(room: Room) {
        EinkDialogs.showRoomActionDialog(this, currentStyle(), room, this)
    }

    override fun openRoomDirect(roomId: Long) {
        LinkOpener.openRoom(this, roomId)
    }

    override fun openProfile(uid: Long) {
        LinkOpener.openProfile(this, uid)
    }

    override fun showQrCode(title: String, url: String) {
        EinkDialogs.showQrCodeDialog(this, currentStyle(), title, url)
    }

    override fun copyUrl(label: String, url: String) {
        LinkOpener.copyUrl(this, label, url)
    }

    override fun openDetail(uid: Long) {
        detailUid = uid
        dashboardFullscreen = false
        lifecycleScope.launch {
            StationRepository.getChannelUpcoming(this@MainActivity, uid, ZoneId.systemDefault()).value?.let {
                detailUpcoming = it
            }
            renderCurrent()
        }
        renderCurrent()
    }

    override fun closeDetail() {
        detailUid = null
        renderCurrent()
    }

    override fun openFollowDialog() {
        EinkDialogs.showFollowDialog(this, currentStyle()) { input, done ->
            lifecycleScope.launch {
                val res = StationRepository.follow(this@MainActivity, input)
                if (res.error == null) {
                    if (station.preferences.alerts) askNotificationPermissionIfNeeded()
                    done(null)
                } else {
                    done(res.error)
                }
            }
        }
    }

    override fun openFeedDialog(feedId: String?, defaultUid: Long?) {
        val feed = feedId?.let { id -> timeline.feeds.firstOrNull { it.id == id } }
        EinkDialogs.showFeedDialog(
            context = this,
            style = currentStyle(),
            feed = feed,
            defaultUid = defaultUid,
            channels = station.channels,
            onSave = { url, uid, done ->
                lifecycleScope.launch {
                    val res = StationRepository.saveFeed(this@MainActivity, feed?.id, url, uid)
                    if (res.error == null) reloadTimelineData()
                    done(res.error)
                }
            },
            onToggleVisible = { target, visible, done ->
                lifecycleScope.launch {
                    val res = StationRepository.setFeedVisible(this@MainActivity, target.id, visible)
                    if (res.error == null) reloadTimelineData()
                    done(res.error)
                }
            },
            onRemove = { target, done ->
                lifecycleScope.launch {
                    val res = StationRepository.removeFeed(this@MainActivity, target.id)
                    if (res.error == null) reloadTimelineData()
                    done(res.error)
                }
            },
        )
    }

    override fun openTimelineSourcesDialog() {
        EinkDialogs.showTimelineSourcesDialog(
            context = this,
            style = currentStyle(),
            feeds = timeline.feeds,
        ) { feed, visible ->
            lifecycleScope.launch {
                val res = StationRepository.setFeedVisible(this@MainActivity, feed.id, visible)
                if (res.error != null) toast(res.error) else reloadTimelineData()
            }
        }
    }

    override fun openManageFeedsDialog() {
        EinkDialogs.showManageFeedsDialog(
            context = this,
            style = currentStyle(),
            feeds = timeline.feeds,
            onAdd = { openFeedDialog(null, null) },
            onEdit = { feed -> openFeedDialog(feed.id, feed.uid) },
        )
    }

    override fun openChannelScheduleDialog(uid: Long) {
        val ch = station.channels.firstOrNull { it.id == uid } ?: return
        lifecycleScope.launch {
            val initial = StationRepository.getTimeline(
                this@MainActivity,
                0,
                ZoneId.systemDefault(),
                uid,
            ).value ?: TimelineViewData()

            EinkDialogs.showChannelScheduleDialog(
                context = this@MainActivity,
                style = currentStyle(),
                channel = ch,
                initialOffset = 0,
                initialTimeline = initial,
                loadWeek = { offset, cb ->
                    lifecycleScope.launch {
                        val res = StationRepository.getTimeline(
                            this@MainActivity,
                            offset,
                            ZoneId.systemDefault(),
                            uid,
                        )
                        res.value?.let(cb)
                    }
                },
                onRefreshFeeds = { cb ->
                    lifecycleScope.launch {
                        val refreshRes = StationRepository.refreshFeeds(this@MainActivity, force = true)
                        refreshRes.error?.let(::toast)
                        refreshRes.issue?.let(::toast)
                        reloadTimelineData()
                        val updated = StationRepository.getTimeline(
                            this@MainActivity,
                            0,
                            ZoneId.systemDefault(),
                            uid,
                        ).value
                        if (updated != null) cb(updated)
                    }
                },
                onAddFeed = { openFeedDialog(null, uid) },
                onEditFeed = { feed -> openFeedDialog(feed.id, feed.uid) },
            )
        }
    }

    override fun openRulesDialog(uid: Long?) {
        lifecycleScope.launch {
            val areas = StationRepository.loadAreas()
            EinkDialogs.showRulesDialog(
                context = this@MainActivity,
                style = currentStyle(),
                initialAreas = areas,
                initialStation = station,
                uid = uid,
                onInherit = { done ->
                    val targetUid = uid ?: return@showRulesDialog
                    lifecycleScope.launch {
                        val res = StationRepository.inheritChannelRules(this@MainActivity, targetUid)
                        res.value?.let(done)
                        res.error?.let(::toast)
                    }
                },
                onReset = { done ->
                    lifecycleScope.launch {
                        val res = StationRepository.resetRules(this@MainActivity, uid)
                        res.value?.let(done)
                        res.error?.let(::toast)
                    }
                },
                onSetRule = { group, subgroup, allowed, done ->
                    lifecycleScope.launch {
                        val res = StationRepository.setRule(this@MainActivity, uid, group, subgroup, allowed)
                        res.value?.let(done)
                        res.error?.let(::toast)
                    }
                },
            )
        }
    }

    override fun refreshNow() {
        refreshInternal(force = true)
    }

    override fun refreshFeedsNow() {
        if (syncingFeeds) return
        syncingFeeds = true
        renderCurrent()
        lifecycleScope.launch {
            try {
                val res = StationRepository.refreshFeeds(this@MainActivity, force = true)
                if (res.error != null) toast(res.error)
                else {
                    timelineIssue = res.issue
                    reloadTimelineData()
                }
            } finally {
                syncingFeeds = false
                renderCurrent()
            }
        }
    }

    override fun triggerFullRefresh() {
        pageTurnsSinceRefresh = 0
        refreshHelper.purgeGhosting()
    }

    override fun recordPageTurn() {
        val threshold = einkPrefs.autoFullRefreshPages
        if (threshold <= 0) return
        pageTurnsSinceRefresh++
        if (pageTurnsSinceRefresh >= threshold) {
            pageTurnsSinceRefresh = 0
            refreshHelper.purgeGhosting()
        }
    }

    override fun toggleFullscreen() {
        dashboardFullscreen = !dashboardFullscreen
        renderCurrent()
    }

    private fun queryDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { return it }
                }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } ?: "配置文件.json"
    }

    companion object {
        private const val KEY_PAGE = "page"
        private const val KEY_DETAIL_UID = "detailUid"
        private const val KEY_SETTINGS_SECTION = "settingsSection"
        private const val KEY_WEEK_OFFSET = "weekOffset"
        private const val KEY_WATCH_FILTER = "watchFilter"
        private const val KEY_WATCH_PAGE = "watchPage"
        private const val KEY_DASHBOARD_PAGE = "dashboardPage"
        private const val KEY_FULLSCREEN = "dashboardFullscreen"
    }
}
