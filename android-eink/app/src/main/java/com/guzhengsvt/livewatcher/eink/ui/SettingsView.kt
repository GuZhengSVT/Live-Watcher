package com.guzhengsvt.livewatcher.eink.ui

import android.content.Context
import android.graphics.Outline
import android.os.Build
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import androidx.core.widget.doAfterTextChanged
import com.guzhengsvt.livewatcher.eink.BuildConfig
import com.guzhengsvt.livewatcher.eink.R
import com.guzhengsvt.livewatcher.eink.core.BackupScope
import com.guzhengsvt.livewatcher.eink.core.EinkPrefs
import com.guzhengsvt.livewatcher.eink.core.Preferences
import com.guzhengsvt.livewatcher.eink.data.EinkImageLoader
import com.guzhengsvt.livewatcher.eink.data.LinkOpener
import com.guzhengsvt.livewatcher.eink.data.LiveNotifier
import com.guzhengsvt.livewatcher.links.BiliClients
import com.guzhengsvt.livewatcher.sync.DavAccount
import com.guzhengsvt.livewatcher.sync.DavAction
import com.guzhengsvt.livewatcher.sync.DavState
import com.guzhengsvt.livewatcher.sync.HTTP_WARNING
import kotlin.math.roundToInt

internal enum class SettingsSection(val title: String) {
    Display("墨水屏显示与操控"),
    BiliClient(BiliClients.TITLE),
    Detection("检测与提醒"),
    Configuration("导入导出"),
    WebDav("WebDAV 同步"),
    About("关于与设备信息"),
}

internal data class EinkImportDraft(
    val filename: String,
    val rawJson: String,
    val availableScopes: List<BackupScope>,
)

internal class SettingsView(
    private val context: Context,
    private val host: EinkHost,
) : LinearLayout(context) {
    private var style: EinkStyle = EinkStyle(context, EinkPalette.of(false), 1f, false)
    private var section: SettingsSection? = null
    private var preferences: Preferences = Preferences()
    private var einkPrefs: EinkPrefs = EinkPrefs()
    private var importDraft: EinkImportDraft? = null
    private var configStatus: String? = null
    private var configError: String? = null
    private var busy: Boolean = false
    private var davState = DavState()
    private var davDraft = DavAccount()
    private var davPassword = ""
    private var onWebDav: ((DavAction, DavAccount, String) -> Unit)? = null

    private var exportScopes: Set<String> = BackupScope.entries.map { it.key }.toSet()
    private var importScopes: Set<String> = emptySet()

    private var onSelectSection: ((SettingsSection?) -> Unit)? = null
    private var onSavePreferences: ((Preferences) -> Unit)? = null
    private var onSaveEinkPrefs: (((EinkPrefs) -> EinkPrefs) -> Unit)? = null
    private var onAlertsChanged: ((Boolean) -> Unit)? = null
    private var onRequestNotificationPermission: (() -> Unit)? = null
    private var onExport: ((Set<String>) -> Unit)? = null
    private var onPickImport: (() -> Unit)? = null
    private var onConfirmImport: ((String, Set<String>) -> Unit)? = null
    private var onCancelImport: (() -> Unit)? = null
    private var onClearConfigFeedback: (() -> Unit)? = null

    private var scrollView: ScrollView? = null

    init {
        orientation = VERTICAL
    }

    fun bind(
        style: EinkStyle,
        section: SettingsSection?,
        preferences: Preferences,
        einkPrefs: EinkPrefs,
        importDraft: EinkImportDraft?,
        configStatus: String?,
        configError: String?,
        davState: DavState,
        onWebDav: (DavAction, DavAccount, String) -> Unit,
        busy: Boolean,
        onSelectSection: (SettingsSection?) -> Unit,
        onSavePreferences: (Preferences) -> Unit,
        onSaveEinkPrefs: ((EinkPrefs) -> EinkPrefs) -> Unit,
        onAlertsChanged: (Boolean) -> Unit,
        onRequestNotificationPermission: () -> Unit,
        onExport: (Set<String>) -> Unit,
        onPickImport: () -> Unit,
        onConfirmImport: (String, Set<String>) -> Unit,
        onCancelImport: () -> Unit,
        onClearConfigFeedback: () -> Unit,
    ) {
        this.style = style
        val sectionChanged = this.section != section
        this.section = section
        this.preferences = preferences
        this.einkPrefs = einkPrefs
        if (this.importDraft != importDraft) {
            this.importDraft = importDraft
            this.importScopes = importDraft?.availableScopes?.map { it.key }?.toSet().orEmpty()
        }
        this.configStatus = configStatus
        this.configError = configError
        if (sectionChanged || davState.account != this.davState.account) {
            davDraft = davState.account
            davPassword = ""
        }
        this.davState = davState
        this.onWebDav = onWebDav
        this.busy = busy
        this.onSelectSection = onSelectSection
        this.onSavePreferences = onSavePreferences
        this.onSaveEinkPrefs = onSaveEinkPrefs
        this.onAlertsChanged = onAlertsChanged
        this.onRequestNotificationPermission = onRequestNotificationPermission
        this.onExport = onExport
        this.onPickImport = onPickImport
        this.onConfirmImport = onConfirmImport
        this.onCancelImport = onCancelImport
        this.onClearConfigFeedback = onClearConfigFeedback
        render(resetScroll = sectionChanged)
    }

    fun pageNext() {
        val sv = scrollView ?: return
        sv.scrollBy(0, (sv.height * 0.85f).toInt().coerceAtLeast(style.dp(180)))
        host.recordPageTurn()
    }

    fun pagePrev() {
        val sv = scrollView ?: return
        sv.scrollBy(0, -(sv.height * 0.85f).toInt().coerceAtLeast(style.dp(180)))
        host.recordPageTurn()
    }

    private fun render(resetScroll: Boolean) {
        val prevScrollY = if (resetScroll) 0 else (scrollView?.scrollY ?: 0)
        removeAllViews()
        setBackgroundColor(style.palette.canvas)

        val padH = style.dp(14)
        val padV = style.dp(10)

        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, style.dp(6))
            if (section != null) {
                addView(
                    style.button("← 返回", compact = true) { onSelectSection?.invoke(null) },
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = style.dp(10)
                    },
                )
            }
            addView(
                style.label(section?.title ?: "设置", 19f, bold = true, maxLines = 1),
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
        }
        addView(topBar)
        addView(style.divider(1f, style.palette.strongBorder))

        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padH, style.dp(10), padH, style.dp(16))
        }
        val sv = style.scrollView().apply {
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        scrollView = sv

        when (section) {
            null -> renderRoot(body)
            SettingsSection.Display -> renderDisplaySettings(body)
            SettingsSection.BiliClient -> renderBiliClientSettings(body)
            SettingsSection.Detection -> renderDetectionSettings(body)
            SettingsSection.Configuration -> renderConfigurationSettings(body)
            SettingsSection.WebDav -> renderWebDavSettings(body)
            SettingsSection.About -> renderAboutSettings(body)
        }

        addView(sv, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        if (prevScrollY > 0) sv.post { sv.scrollTo(0, prevScrollY) }
    }

    private fun addSectionHeader(body: LinearLayout, text: String, topMarginDp: Int = 0) {
        body.addView(
            style.label(text, 13f, bold = true, color = style.palette.secondaryInk),
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                if (topMarginDp > 0) topMargin = style.dp(topMarginDp)
                bottomMargin = style.dp(6)
            },
        )
    }

    private fun toggleRow(
        title: String,
        subtitle: String? = null,
        checked: Boolean,
        enabled: Boolean = true,
        onToggle: (Boolean) -> Unit,
    ): LinearLayout = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        val pv = style.dp(5)
        setPadding(0, pv, 0, pv)
        val col = LinearLayout(context).apply {
            orientation = VERTICAL
            addView(style.label(title, 14.5f, bold = true, color = if (enabled) style.palette.ink else style.palette.mutedInk))
            if (!subtitle.isNullOrBlank()) {
                addView(
                    style.label(subtitle, 12f, color = style.palette.secondaryInk),
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(2)
                    },
                )
            }
        }
        addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = style.dp(10) })
        addView(style.switchWidget(checked, enabled = enabled, onToggle = onToggle))
    }

    private fun navRow(title: String, summary: String, onClick: () -> Unit): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = style.pressableDrawable(
                style.palette.surface,
                style.palette.pressedFill,
                0,
                0f,
                4f,
            )
            val pv = style.dp(8)
            setPadding(style.dp(2), pv, style.dp(2), pv)
            val col = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(style.label(title, 15f, bold = true))
                addView(
                    style.label(summary, 12f, color = style.palette.secondaryInk, maxLines = 1, tnum = true),
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(2)
                    },
                )
            }
            addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(style.label("›", 18f, bold = true, color = style.palette.secondaryInk))
            setOnClickListener { onClick() }
        }

    private fun renderRoot(body: LinearLayout) {
        val displaySummary = buildList {
            add(if (einkPrefs.textOnlyMode) "纯文字省流" else "低内存灰度图")
            if (einkPrefs.highContrastDark) add("反色黑底")
            add("${preferences.appearance.fontSize.roundToInt()} pt")
        }.joinToString(" · ")
        val detectionSummary = "每 ${preferences.interval} 秒 · ${if (preferences.alerts) "已开启提醒" else "提醒已关闭"}"

        addSectionHeader(body, "通用")
        val card1 = style.card(paddingDp = 12, borderDp = 1f).apply {
            addView(navRow("墨水屏显示与操控", displaySummary) {
                onSelectSection?.invoke(SettingsSection.Display)
            })
            addView(style.divider(1f, style.palette.hairline))
            addView(navRow(BiliClients.TITLE, BiliClients.label(context, BiliClients.preferred(context))) {
                onSelectSection?.invoke(SettingsSection.BiliClient)
            })
        }
        body.addView(card1)

        addSectionHeader(body, "检测与提醒", topMarginDp = 14)
        val card2 = style.card(paddingDp = 12, borderDp = 1f).apply {
            addView(navRow("检测与提醒", detectionSummary) {
                onSelectSection?.invoke(SettingsSection.Detection)
            })
            addView(style.divider(1f, style.palette.hairline))
            addView(navRow("提醒分区", "全局默认分区规则") {
                host.openRulesDialog(null)
            })
        }
        body.addView(card2)

        addSectionHeader(body, "数据与关于", topMarginDp = 14)
        val card3 = style.card(paddingDp = 12, borderDp = 1f).apply {
            addView(navRow("导入导出", "与 macOS、Linux、Android 13+ 配置互通") {
                onSelectSection?.invoke(SettingsSection.Configuration)
            })
            addView(style.divider(1f, style.palette.hairline))
            addView(navRow("WebDAV 同步", "跨设备同步关注、提醒、外观和周表") {
                onSelectSection?.invoke(SettingsSection.WebDav)
            })
            addView(style.divider(1f, style.palette.hairline))
            addView(navRow("关于与设备信息", "v${BuildConfig.VERSION_NAME}") {
                onSelectSection?.invoke(SettingsSection.About)
            })
        }
        body.addView(card3)
    }

    private fun renderBiliClientSettings(body: LinearLayout) {
        val preferred = BiliClients.preferred(context)
        for ((pkg, title) in BiliClients.options(context)) {
            body.addView(
                style.button(title, primary = pkg == preferred) {
                    BiliClients.select(context, pkg)
                    render(resetScroll = false)
                },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = style.dp(8)
                },
            )
        }
        body.addView(style.label(
            "选择打开直播间和个人空间的客户端。所选客户端不支持该链接时，会尝试其他客户端，最后用浏览器打开。",
            12f, color = style.palette.secondaryInk,
        ))
    }

    private fun renderDisplaySettings(body: LinearLayout) {
        addSectionHeader(body, "墨水屏画面")
        val card1 = style.card(paddingDp = 12, borderDp = 1f)
        card1.addView(
            toggleRow(
                title = "纯文字省流模式",
                subtitle = "停用所有图片请求，头像和直播预览显示纯文字块，最省电且无图片残影。",
                checked = einkPrefs.textOnlyMode,
            ) { enabled ->
                onSaveEinkPrefs?.invoke { it.copy(textOnlyMode = enabled) }
            },
        )
        card1.addView(style.divider(1f, style.palette.hairline))
        card1.addView(
            toggleRow(
                title = "高对比反色模式（黑底白字）",
                subtitle = "适合夜间床头桌搭或强光反光环境。",
                checked = einkPrefs.highContrastDark,
            ) { enabled ->
                onSaveEinkPrefs?.invoke { it.copy(highContrastDark = enabled) }
            },
        )
        card1.addView(style.divider(1f, style.palette.hairline))

        val curFont = preferences.appearance.fontSize.roundToInt().coerceIn(12, 22)
        val fontRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, style.dp(6), 0, style.dp(6))
            addView(
                style.label("全局字号", 14.5f, bold = true),
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(style.button("A-", compact = true, enabled = curFont > 12) {
                onSavePreferences?.invoke(
                    preferences.copy(appearance = preferences.appearance.copy(fontSize = (curFont - 1).toDouble()))
                )
            })
            addView(
                style.label("$curFont pt", 14f, bold = true, tnum = true).apply {
                    gravity = Gravity.CENTER
                },
                LayoutParams(style.dp(60), ViewGroup.LayoutParams.WRAP_CONTENT),
            )
            addView(style.button("A+", compact = true, enabled = curFont < 22) {
                onSavePreferences?.invoke(
                    preferences.copy(appearance = preferences.appearance.copy(fontSize = (curFont + 1).toDouble()))
                )
            })
        }
        card1.addView(fontRow)
        body.addView(card1)

        addSectionHeader(body, "翻页与残影清理", topMarginDp = 14)
        val card2 = style.card(paddingDp = 12, borderDp = 1f)
        card2.addView(
            toggleRow(
                title = "实体按键翻页",
                subtitle = "使用音量键、翻页键或方向键切换分页（输入框聚焦时自动让出）。",
                checked = einkPrefs.volumeKeyPaging,
            ) { enabled ->
                onSaveEinkPrefs?.invoke { it.copy(volumeKeyPaging = enabled) }
            },
        )
        card2.addView(style.divider(1f, style.palette.hairline))
        card2.addView(
            style.label("自动全刷清残影频率", 14.5f, bold = true),
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(8)
                bottomMargin = style.dp(6)
            },
        )
        val refreshOptions = listOf(0, 5, 10, 20)
        val curIdx = refreshOptions.indexOf(einkPrefs.autoFullRefreshPages).takeIf { it >= 0 } ?: 2
        card2.addView(
            style.segmentedControl(
                tabs = listOf("仅手动", "每5页", "每10页", "每20页"),
                selectedIndex = curIdx,
            ) { idx ->
                onSaveEinkPrefs?.invoke { it.copy(autoFullRefreshPages = refreshOptions[idx]) }
            },
        )
        card2.addView(
            style.button("立即全刷清残影", primary = false) { host.triggerFullRefresh() },
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(10)
            },
        )
        body.addView(card2)

        addSectionHeader(body, "桌面看板设置", topMarginDp = 14)
        val card3 = style.card(paddingDp = 12, borderDp = 1f)
        card3.addView(
            toggleRow(
                title = "看板保持屏幕常亮",
                subtitle = "停留在「看板」页面时防止自动休眠，适合固定放桌面当电子桌搭。",
                checked = einkPrefs.keepScreenOnDashboard,
            ) { enabled ->
                onSaveEinkPrefs?.invoke { it.copy(keepScreenOnDashboard = enabled) }
            },
        )
        card3.addView(style.divider(1f, style.palette.hairline))
        card3.addView(
            toggleRow(
                title = "看板展示近期日程",
                subtitle = "横屏时右侧分栏展示 7 天内日程；关闭后直播卡片以双列满宽展示。",
                checked = einkPrefs.dashboardShowSchedule,
            ) { enabled ->
                onSaveEinkPrefs?.invoke { it.copy(dashboardShowSchedule = enabled) }
            },
        )
        card3.addView(style.divider(1f, style.palette.hairline))
        card3.addView(
            toggleRow(
                title = "启动时默认进入看板",
                checked = einkPrefs.startOnDashboard,
            ) { enabled ->
                onSaveEinkPrefs?.invoke { it.copy(startOnDashboard = enabled) }
            },
        )
        body.addView(card3)
    }

    private fun renderDetectionSettings(body: LinearLayout) {
        addSectionHeader(body, "检测")
        val card1 = style.card(paddingDp = 12, borderDp = 1f)
        card1.addView(style.label("前台检测间隔（15–3600 秒）", 14.5f, bold = true))

        val input = EditText(context).apply {
            setText(preferences.interval.toString())
            setSelection(text.length)
            inputType = InputType.TYPE_CLASS_NUMBER
            filters = arrayOf(InputFilter.LengthFilter(4))
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sp(14.5f))
            setTextColor(style.palette.ink)
            background = style.boxDrawable(style.palette.surface, style.palette.strongBorder, 1.25f, 4f)
            val p = style.dp(8)
            setPadding(p, p, p, p)
        }
        val errLabel = style.label("", 12f, color = style.palette.ink).apply {
            visibility = android.view.View.GONE
        }
        val inputRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(input, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = style.dp(8) })
            addView(style.button("应用", primary = true) {
                val v = input.text.toString().toIntOrNull()
                if (v == null || v !in Preferences.INTERVAL_RANGE) {
                    errLabel.text = "请输入 15 到 3600 之间的整数。"
                    errLabel.visibility = android.view.View.VISIBLE
                } else {
                    errLabel.visibility = android.view.View.GONE
                    onSavePreferences?.invoke(preferences.copy(interval = v))
                }
            })
        }
        card1.addView(
            inputRow,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(8)
            },
        )
        card1.addView(
            errLabel,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(4)
            },
        )
        val presets = LinearLayout(context).apply {
            orientation = HORIZONTAL
            listOf(30, 60, 180, 300).forEachIndexed { idx, sec ->
                addView(
                    style.button("${sec}s", compact = true, primary = preferences.interval == sec) {
                        onSavePreferences?.invoke(preferences.copy(interval = sec))
                    },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        if (idx > 0) marginStart = style.dp(6)
                    },
                )
            }
        }
        card1.addView(
            presets,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(8)
            },
        )
        body.addView(card1)
        body.addView(
            style.label(
                "退出应用后，Android 后台调度定期检测（最短 15 分钟）。",
                12f,
                color = style.palette.secondaryInk,
            ),
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(6)
            },
        )

        addSectionHeader(body, "开播提醒", topMarginDp = 14)
        val card2 = style.card(paddingDp = 12, borderDp = 1f)
        card2.addView(
            toggleRow(
                title = "开播通知",
                checked = preferences.alerts,
            ) { enabled -> onAlertsChanged?.invoke(enabled) },
        )
        card2.addView(style.divider(1f, style.palette.hairline))
        card2.addView(
            toggleRow(
                title = "播放提醒声音",
                checked = preferences.sound,
                enabled = preferences.alerts,
            ) { enabled ->
                onSavePreferences?.invoke(preferences.copy(sound = enabled))
            },
        )
        card2.addView(style.divider(1f, style.palette.hairline))
        val notifAllowed = LiveNotifier.hasPermission(context)
        card2.addView(
            navRow(
                title = "系统通知权限",
                summary = if (notifAllowed) "已允许系统显示开播提醒" else "点按请求权限或前往系统设置开启",
            ) { onRequestNotificationPermission?.invoke() },
        )
        body.addView(card2)

        addSectionHeader(body, "提醒分区", topMarginDp = 14)
        val card3 = style.card(paddingDp = 12, borderDp = 1f)
        card3.addView(
            navRow("全局默认分区", "适用于未单独自定义的 UP 主，不影响直播列表显示") {
                host.openRulesDialog(null)
            },
        )
        body.addView(card3)
    }

    private fun renderConfigurationSettings(body: LinearLayout) {
        val draft = importDraft
        if (draft != null) {
            addSectionHeader(body, "从「${draft.filename}」导入")
            val card = style.card(paddingDp = 12, borderDp = 1f)
            draft.availableScopes.forEachIndexed { idx, scope ->
                if (idx > 0) card.addView(style.divider(1f, style.palette.hairline))
                val row = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val cb = CheckBox(context).apply {
                        isChecked = scope.key in importScopes
                        isEnabled = !busy
                        setOnCheckedChangeListener { _, checked ->
                            importScopes = if (checked) importScopes + scope.key else importScopes - scope.key
                            render(resetScroll = false)
                        }
                    }
                    addView(cb)
                    addView(style.label(scope.title, 14.5f), LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    setOnClickListener { if (!busy) cb.toggle() }
                }
                card.addView(row)
            }
            body.addView(card)
            body.addView(
                style.label(
                    "关注和周表会合并到现有列表；匹配主播的提醒、匹配链接的周表设置以及全局设置会以文件为准。",
                    12f,
                    color = style.palette.secondaryInk,
                ),
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(6)
                },
            )
            val btnRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                addView(
                    style.button("取消", enabled = !busy) { onCancelImport?.invoke() },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = style.dp(8) },
                )
                addView(
                    style.button(
                        if (busy) "正在导入…" else "导入所选项目",
                        primary = true,
                        enabled = !busy && importScopes.isNotEmpty(),
                    ) { onConfirmImport?.invoke(draft.rawJson, importScopes) },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            body.addView(
                btnRow,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(12)
                },
            )
        } else {
            addSectionHeader(body, "选择要导出的项目")
            val card = style.card(paddingDp = 12, borderDp = 1f)
            BackupScope.entries.forEachIndexed { idx, scope ->
                if (idx > 0) card.addView(style.divider(1f, style.palette.hairline))
                val row = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val cb = CheckBox(context).apply {
                        isChecked = scope.key in exportScopes
                        isEnabled = !busy
                        setOnCheckedChangeListener { _, checked ->
                            onClearConfigFeedback?.invoke()
                            exportScopes = if (checked) exportScopes + scope.key else exportScopes - scope.key
                            render(resetScroll = false)
                        }
                    }
                    addView(cb)
                    addView(style.label(scope.title, 14.5f), LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    setOnClickListener { if (!busy) cb.toggle() }
                }
                card.addView(row)
            }
            body.addView(card)
            body.addView(
                style.label(
                    "导出的 JSON 配置文件可与 macOS、Arch Linux 及 Android 13+ 版 Live Watcher 完全互通。",
                    12f,
                    color = style.palette.secondaryInk,
                ),
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(6)
                },
            )

            val btnRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                addView(
                    style.button("选取配置文件…", enabled = !busy) {
                        onClearConfigFeedback?.invoke()
                        onPickImport?.invoke()
                    },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = style.dp(8) },
                )
                addView(
                    style.button(
                        "导出所选项目…",
                        primary = true,
                        enabled = !busy && exportScopes.isNotEmpty(),
                    ) { onExport?.invoke(exportScopes) },
                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                )
            }
            body.addView(
                btnRow,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(12)
                },
            )
        }

        if (configError != null || configStatus != null) {
            val fbCard = style.card(paddingDp = 12, borderDp = 1.25f)
            configError?.let { fbCard.addView(style.label("错误：$it", 13f, bold = true)) }
            configStatus?.let { fbCard.addView(style.label(it, 13f)) }
            body.addView(
                fbCard,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(12)
                },
            )
        }
    }

    private fun renderWebDavSettings(body: LinearLayout) {
        val card = style.card(paddingDp = 12, borderDp = 1f)
        val enabled = !davState.busy
        fun field(label: String, value: String, type: Int, update: (String) -> Unit) {
            card.addView(style.label(label, 13f, bold = true))
            card.addView(EditText(context).apply {
                isSingleLine = true
                inputType = InputType.TYPE_CLASS_TEXT or type
                isEnabled = enabled
                isSaveEnabled = false
                setText(value)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sp(14f))
                setTextColor(style.palette.ink)
                background = style.boxDrawable(style.palette.surface, style.palette.strongBorder, 1.25f, 4f)
                val pad = style.dp(8)
                setPadding(pad, pad, pad, pad)
                doAfterTextChanged { update(it.toString()) }
            }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(5)
                bottomMargin = style.dp(10)
            })
        }
        val warning = style.label(HTTP_WARNING, 13f, bold = true).apply {
            setPadding(0, 0, 0, style.dp(8))
        }
        fun displayWarning(address: String) {
            warning.visibility = if (address.trimStart().startsWith("http://", true)) View.VISIBLE else View.GONE
        }
        displayWarning(davDraft.address)
        field("WebDAV 目录或 JSON 文件地址", davDraft.address, InputType.TYPE_TEXT_VARIATION_URI) {
            davDraft = davDraft.copy(address = it)
            displayWarning(it)
        }
        card.addView(warning)
        field("用户名", davDraft.username, InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS) {
            davDraft = davDraft.copy(username = it)
        }
        field(if (davState.hasPassword) "密码（同一账号留空沿用）" else "密码或应用密码",
            davPassword, InputType.TYPE_TEXT_VARIATION_PASSWORD) { davPassword = it }
        card.addView(toggleRow("自动同步", "首次手动同步后，进入前台及前台每 5 分钟同步",
            davDraft.automatic, enabled) { davDraft = davDraft.copy(automatic = it) })
        body.addView(card)
        body.addView(style.label("支持 HTTPS 和 HTTP。已有目录默认使用 LiveWatcher-config.json。同步全部五项配置，取消关注和移除周表也会同步。账号和密码不写入配置文件。",
            12f, color = style.palette.secondaryInk).apply { setPadding(0, style.dp(8), 0, 0) })

        fun submit(action: DavAction) {
            val password = davPassword
            davPassword = ""
            onWebDav?.invoke(action, davDraft, password)
        }
        fun actions(vararg items: DavAction) {
            val row = LinearLayout(context)
            items.forEachIndexed { index, action ->
                row.addView(style.button(action.title, primary = action == DavAction.Sync, enabled = enabled) {
                    if (action.confirmation == null) submit(action)
                    else android.app.AlertDialog.Builder(context)
                        .setMessage(action.confirmation)
                        .setNegativeButton("取消", null)
                        .setPositiveButton("确认${action.title}") { _, _ -> submit(action) }
                        .show()
                }, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (index > 0) marginStart = style.dp(8)
                })
            }
            body.addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(10)
            })
        }
        actions(DavAction.Save, DavAction.Sync)
        if (davState.message.isNotEmpty()) body.addView(
            style.label(davState.message, 14f, bold = true).apply { setPadding(0, style.dp(10), 0, 0) })
        if (davState.lastSync.isNotEmpty()) body.addView(style.label("上次同步  ${davState.lastSync}", 12f))
        actions(DavAction.Upload, DavAction.Download)
        actions(DavAction.Clear)
    }

    private fun renderAboutSettings(body: LinearLayout) {
        val header = style.card(paddingDp = 14, borderDp = 1.5f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
            val iconSize = style.dp(56)
            val iconView = ImageView(context).apply {
                setImageResource(R.drawable.ic_app)
                scaleType = ImageView.ScaleType.CENTER_CROP
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(0, 0, view.width, view.height, style.dp(12).toFloat())
                    }
                }
                clipToOutline = true
            }
            addView(
                iconView,
                LayoutParams(iconSize, iconSize).apply { bottomMargin = style.dp(8) },
            )
            addView(style.label("Live Watcher 墨水屏版", 19f, bold = true).apply { gravity = Gravity.CENTER })
            addView(
                style.badge("v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})", inverted = false, compact = false),
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(6)
                },
            )
            addView(
                style.label("纯原生轻量视图 · 无动效无残影 · 最低支持 Android 8.0", 12f, color = style.palette.secondaryInk).apply {
                    gravity = Gravity.CENTER
                },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(6)
                },
            )
        }
        body.addView(header)

        addSectionHeader(body, "项目信息", topMarginDp = 14)
        val infoCard = style.card(paddingDp = 12, borderDp = 1f)
        val authorRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(style.label("作者", 14.5f, bold = true), LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(style.label("GuZhengSVT", 14f, color = style.palette.secondaryInk))
        }
        infoCard.addView(authorRow)
        infoCard.addView(
            style.divider(1f, style.palette.hairline),
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(1)).apply {
                topMargin = style.dp(8)
                bottomMargin = style.dp(8)
            },
        )
        infoCard.addView(
            navRow("GitHub 仓库", "github.com/GuZhengSVT/Live-Watcher") {
                LinkOpener.openWeb(context, "https://github.com/GuZhengSVT/Live-Watcher")
            },
        )
        body.addView(infoCard)

        addSectionHeader(body, "设备与缓存", topMarginDp = 14)
        val dm = context.resources.displayMetrics
        val cacheKb = EinkImageLoader.cacheSizeBytes(context) / 1024L
        val devCard = style.card(paddingDp = 12, borderDp = 1f)
        devCard.addView(
            style.label(
                "设备：${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
                12.5f,
                color = style.palette.secondaryInk,
                tnum = true,
            ),
        )
        devCard.addView(
            style.label(
                "屏幕：${dm.widthPixels}×${dm.heightPixels} px · ${dm.densityDpi} dpi · 图片缓存 ${cacheKb} KB",
                12.5f,
                color = style.palette.secondaryInk,
                tnum = true,
            ),
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(4)
            },
        )
        devCard.addView(
            style.button("清理图片缓存", compact = true) {
                EinkImageLoader.clearCache(context)
                render(resetScroll = false)
            },
            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(10)
            },
        )
        body.addView(devCard)
    }
}
