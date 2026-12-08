package com.guzhengsvt.livewatcher.eink.ui

import android.content.Context
import android.view.Gravity
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import com.guzhengsvt.livewatcher.eink.core.Channel
import com.guzhengsvt.livewatcher.eink.core.ChannelUpcomingData
import com.guzhengsvt.livewatcher.eink.core.TimelineEvent
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class ChannelDetailView(
    private val context: Context,
    private val host: EinkHost,
) : LinearLayout(context) {
    private var style: EinkStyle = EinkStyle(context, EinkPalette.of(false), 1f, false)
    private var channel: Channel? = null
    private var globalAlerts: Boolean = true
    private var upcoming: ChannelUpcomingData = ChannelUpcomingData()
    private var busy: Boolean = false
    private var onToggleAlerts: ((Boolean) -> Unit)? = null
    private var onRemove: (() -> Unit)? = null
    private var scrollView: ScrollView? = null

    init {
        orientation = VERTICAL
    }

    fun bind(
        style: EinkStyle,
        channel: Channel,
        globalAlerts: Boolean,
        upcoming: ChannelUpcomingData,
        busy: Boolean,
        onToggleAlerts: (Boolean) -> Unit,
        onRemove: () -> Unit,
    ) {
        this.style = style
        this.channel = channel
        this.globalAlerts = globalAlerts
        this.upcoming = upcoming
        this.busy = busy
        this.onToggleAlerts = onToggleAlerts
        this.onRemove = onRemove
        render()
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

    private fun render() {
        val ch = channel ?: return
        val room = ch.room
        removeAllViews()
        setBackgroundColor(style.palette.canvas)

        val padH = style.dp(14)
        val padV = style.dp(10)

        // Top bar
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, style.dp(6))
            addView(
                style.button("← 返回", compact = true) { host.closeDetail() },
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = style.dp(10)
                },
            )
            val titleCol = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(style.label(room.displayName, 17.5f, bold = true, maxLines = 1))
                addView(
                    style.label(
                        if (ch.isLiveNow) "直播中" else ch.statusText,
                        12f,
                        color = style.palette.secondaryInk,
                        maxLines = 1,
                    ),
                )
            }
            addView(titleCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        addView(topBar)
        addView(style.divider(1f, style.palette.strongBorder))

        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padH, style.dp(12), padH, style.dp(16))
        }
        val sv = style.scrollView().apply {
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        scrollView = sv

        // Profile header
        val profileRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val avatarView = style.avatarView(room, 68, liveBorder = ch.isLiveNow)
            val avatarLp = (avatarView.layoutParams as? ViewGroup.MarginLayoutParams
                ?: LayoutParams(avatarView.layoutParams.width, avatarView.layoutParams.height))
                .apply { marginEnd = style.dp(14) }
            addView(avatarView, avatarLp)
            val info = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(
                    style.badge(
                        if (ch.isLiveNow) "直播" else ch.statusText,
                        inverted = ch.isLiveNow,
                        compact = true,
                    ),
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT),
                )
                addView(
                    style.label(room.displayName, 19f, bold = true, maxLines = 2),
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(5)
                    },
                )
                ch.cleanSignature?.let { sig ->
                    addView(
                        style.label(sig, 12.5f, color = style.palette.secondaryInk, maxLines = 4),
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = style.dp(3)
                        },
                    )
                }
            }
            addView(info, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        body.addView(profileRow)

        // Actions
        val actionsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            addView(
                style.button(if (ch.isLiveNow) "观看直播" else "打开直播间", primary = true) {
                    host.openRoomDirect(room.id)
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.3f).apply { marginEnd = style.dp(6) },
            )
            addView(
                style.button("扫码") {
                    host.showQrCode("${room.displayName} · 直播间 ${room.id}", room.webUrl)
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f).apply { marginEnd = style.dp(6) },
            )
            addView(
                style.button("空间") { host.openProfile(room.uid) },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f).apply { marginEnd = style.dp(6) },
            )
            addView(
                style.button("周表") { host.openChannelScheduleDialog(room.uid) },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.85f),
            )
        }
        body.addView(
            actionsRow,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(12)
            },
        )

        // Live status block
        if (ch.isLiveNow) {
            val liveCard = style.card(paddingDp = 12, borderDp = 1.5f)
            liveCard.addView(style.label("正在直播", 13.5f, bold = true))
            if (!style.textOnly) {
                val maxPreviewWidth = minOf(
                    (context.resources.displayMetrics.widthPixels - style.dp(64)).coerceAtLeast(style.dp(240)),
                    style.dp(420),
                )
                liveCard.addView(
                    style.livePreview(
                        room = room,
                        cornerDp = 12f,
                        compact = false,
                        onClick = { host.openRoomDirect(room.id) },
                        onLongClick = { host.openRoomAction(room) },
                    ),
                    LayoutParams(maxPreviewWidth, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(8)
                    },
                )
            }
            liveCard.addView(
                style.label(room.displayTitle, 15.5f, bold = true),
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(8)
                },
            )
            room.liveMeta(includingViewers = true)?.let { meta ->
                liveCard.addView(
                    style.label(meta, 12.5f, color = style.palette.secondaryInk, tnum = true),
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(3)
                    },
                )
            }
            liveCard.addView(
                style.button("复制直播间链接", compact = true) {
                    host.copyUrl("直播间链接", room.webUrl)
                },
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(8)
                },
            )
            body.addView(
                liveCard,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = style.dp(14)
                },
            )
        }

        // Alert settings
        body.addView(
            style.label("开播提醒", 13.5f, bold = true, color = style.palette.secondaryInk),
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(14)
                bottomMargin = style.dp(6)
            },
        )
        val alertCard = style.card(paddingDp = 12, borderDp = 1f)
        val switchRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val col = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(style.label("此 UP 主的开播提醒", 14.5f, bold = true))
                addView(
                    style.label(
                        if (globalAlerts) "开播时发送系统通知。" else "全局开播通知已关闭，此处设置会保留。",
                        12f,
                        color = style.palette.secondaryInk,
                    ),
                )
            }
            addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = style.dp(8) })
            addView(
                style.switchWidget(ch.alerts, enabled = !busy) { enabled ->
                    onToggleAlerts?.invoke(enabled)
                },
            )
        }
        alertCard.addView(switchRow)
        alertCard.addView(
            style.divider(1f, style.palette.hairline),
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(1)).apply {
                topMargin = style.dp(8)
                bottomMargin = style.dp(8)
            },
        )
        val rulesRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            val col = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(style.label("分区规则", 14.5f, bold = true))
                addView(
                    style.label(
                        if (ch.categoryRules == null) "跟随全局设置" else "使用自定义分区",
                        12f,
                        color = style.palette.secondaryInk,
                    ),
                )
            }
            addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(style.label("设置 ›", 13f, bold = true))
            setOnClickListener { host.openRulesDialog(room.uid) }
        }
        alertCard.addView(rulesRow)
        body.addView(alertCard)

        // Upcoming schedules
        val upHead = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                style.label("近期日程", 13.5f, bold = true, color = style.palette.secondaryInk),
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (upcoming.hasFeeds) {
                addView(style.button("查看周表", compact = true) { host.openChannelScheduleDialog(room.uid) })
            }
        }
        body.addView(
            upHead,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(14)
                bottomMargin = style.dp(6)
            },
        )
        val upCard = style.card(paddingDp = 12, borderDp = 1f)
        when {
            !upcoming.hasFeeds -> {
                val emptyRow = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    val col = LinearLayout(context).apply {
                        orientation = VERTICAL
                        addView(style.label("尚未关联周表", 14.5f, bold = true))
                        addView(style.label("导入 ICS 订阅后，近期日程会显示在这里。", 12f, color = style.palette.secondaryInk))
                    }
                    addView(col, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { marginEnd = style.dp(8) })
                    addView(style.button("导入", compact = true) { host.openChannelScheduleDialog(room.uid) })
                }
                upCard.addView(emptyRow)
            }
            upcoming.entries.isEmpty() -> {
                upCard.addView(style.label("未来两周暂无日程", 13.5f, color = style.palette.secondaryInk))
            }
            else -> {
                upcoming.entries.forEachIndexed { idx, entry ->
                    if (idx > 0) {
                        upCard.addView(
                            style.divider(1f, style.palette.hairline),
                            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(1)).apply {
                                topMargin = style.dp(6)
                                bottomMargin = style.dp(6)
                            },
                        )
                    }
                    upCard.addView(upcomingRow(entry))
                }
            }
        }
        body.addView(upCard)

        // Remove button
        body.addView(
            style.button("移除关注", enabled = !busy) {
                EinkDialogs.showConfirmDialog(
                    context = context,
                    style = style,
                    title = "移除「${room.displayName}」？",
                    message = "移除后将停止检测该直播间，也不会再收到开播提醒。",
                    confirmLabel = "移除",
                ) { onRemove?.invoke() }
            },
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(16)
            },
        )

        body.addView(
            style.label(detailFootnote(ch), 11.5f, color = style.palette.mutedInk, tnum = true).apply {
                setTextIsSelectable(true)
            },
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = style.dp(10)
            },
        )

        addView(sv, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    private fun upcomingRow(entry: TimelineEvent): LinearLayout =
        LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                style.label(formatUpcomingDate(entry), 12f, color = style.palette.secondaryInk, maxLines = 1, tnum = true),
                LayoutParams(style.dp(82), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = style.dp(6) },
            )
            addView(
                style.label(entry.time, 12f, color = style.palette.secondaryInk, maxLines = 1, tnum = true),
                LayoutParams(style.dp(42), ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = style.dp(6) },
            )
            addView(
                style.label(entry.title, 13.5f, maxLines = 2),
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            if (entry.ongoing) {
                addView(
                    style.badge("进行中", inverted = true, compact = true),
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = style.dp(6)
                    },
                )
            }
        }

    private fun formatUpcomingDate(entry: TimelineEvent): String {
        if (entry.isoDate.isNotBlank()) {
            runCatching {
                val date = LocalDate.parse(entry.isoDate)
                return date.format(DateTimeFormatter.ofPattern("M月d日 E", Locale.SIMPLIFIED_CHINESE))
            }
        }
        return entry.date
    }

    private fun detailFootnote(channel: Channel): String {
        val parts = mutableListOf("UID ${channel.room.uid}", "直播间 ${channel.room.id}")
        channel.checkedAt?.let { instant ->
            val label = if (channel.unavailable) "最近成功检测 " else "最近检测 "
            val formatted = DateTimeFormatter.ofPattern("M月d日 HH:mm")
                .withZone(ZoneId.systemDefault())
                .format(instant)
            parts += label + formatted
        }
        return parts.joinToString(" · ")
    }
}
