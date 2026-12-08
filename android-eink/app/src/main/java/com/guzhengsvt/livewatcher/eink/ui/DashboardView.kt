package com.guzhengsvt.livewatcher.eink.ui

import android.content.Context
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.guzhengsvt.livewatcher.eink.core.Channel
import com.guzhengsvt.livewatcher.eink.core.Station
import com.guzhengsvt.livewatcher.eink.core.TimelineEvent
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class DashboardView(
    private val context: Context,
    private val host: EinkHost,
) : LinearLayout(context) {
    private var style: EinkStyle = EinkStyle(context, EinkPalette.of(false), 1f, false)
    private var station: Station = Station()
    private var upcoming: List<TimelineEvent> = emptyList()
    private var showSchedule: Boolean = true
    private var refreshing: Boolean = false
    private var fullscreen: Boolean = false
    private var isLandscape: Boolean = false
    private var pageIndex: Int = 0
    private var clockLabel: TextView? = null
    private var dateLabel: TextView? = null

    init {
        orientation = VERTICAL
    }

    fun bind(
        style: EinkStyle,
        station: Station,
        upcoming: List<TimelineEvent>,
        showSchedule: Boolean,
        refreshing: Boolean,
        fullscreen: Boolean,
        isLandscape: Boolean,
    ) {
        this.style = style
        this.station = station
        this.upcoming = upcoming
        this.showSchedule = showSchedule
        this.refreshing = refreshing
        this.fullscreen = fullscreen
        this.isLandscape = isLandscape
        render()
    }

    fun currentPage(): Int = pageIndex
    fun restorePage(page: Int) {
        pageIndex = page.coerceAtLeast(0)
    }

    fun updateClock() {
        val nowTime = LocalTime.now().format(CLOCK_FMT)
        val nowDate = LocalDate.now().format(DATE_FMT)
        clockLabel?.text = nowTime
        dateLabel?.text = nowDate
    }

    fun pageNext() {
        val total = pageCount()
        if (pageIndex + 1 < total) {
            pageIndex++
            render()
            host.recordPageTurn()
        }
    }

    fun pagePrev() {
        if (pageIndex > 0) {
            pageIndex--
            render()
            host.recordPageTurn()
        }
    }

    private fun hasSplitSchedule(): Boolean =
        isLandscape && showSchedule && upcoming.isNotEmpty()

    private fun liveColumns(): Int = when {
        hasSplitSchedule() -> 2
        isLandscape -> 3
        else -> 2
    }

    private fun pageSize(): Int = when {
        hasSplitSchedule() -> 2
        isLandscape -> 3
        else -> 4
    }

    private fun pageCount(): Int {
        val liveCount = station.live().size
        val size = pageSize()
        return if (liveCount == 0) 1 else (liveCount + size - 1) / size
    }

    private fun render() {
        removeAllViews()
        setBackgroundColor(style.palette.canvas)

        val live = station.live()
        val size = pageSize()
        val totalPages = if (live.isEmpty()) 1 else (live.size + size - 1) / size
        pageIndex = pageIndex.coerceIn(0, (totalPages - 1).coerceAtLeast(0))
        val slice = live.drop(pageIndex * size).take(size)

        val padH = style.dp(14)
        val padV = style.dp(10)

        // Header: Big crisp clock + live stats + desk controls
        val header = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, style.dp(8))

            val clockText = style.label(LocalTime.now().format(CLOCK_FMT), 30f, bold = true, tnum = true)
            clockLabel = clockText
            addView(clockText, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                marginEnd = style.dp(12)
            })

            val metaCol = LinearLayout(context).apply {
                orientation = VERTICAL
                val d = style.label(LocalDate.now().format(DATE_FMT), 13.5f, bold = true)
                dateLabel = d
                addView(d)
                val lastCheckStr = station.checkedAt?.let {
                    "上次检测 ${TIME_FMT.withZone(ZoneId.systemDefault()).format(it)}"
                } ?: "尚未检测"
                val stats = if (refreshing) {
                    "正在检测直播状态…"
                } else {
                    "直播中 ${live.size} / 共 ${station.channels.size} · $lastCheckStr"
                }
                addView(
                    style.label(stats, 12f, color = style.palette.secondaryInk, maxLines = 1, tnum = true),
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(2)
                    },
                )
            }
            addView(metaCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            addView(
                style.button(if (refreshing) "检测中" else "刷新", compact = true, enabled = !refreshing) {
                    host.refreshNow()
                },
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = style.dp(5)
                },
            )
            addView(
                style.button("清残", compact = true) { host.triggerFullRefresh() },
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = style.dp(5)
                },
            )
            addView(
                style.button(if (fullscreen) "退出全屏" else "全屏", compact = true, primary = fullscreen) {
                    host.toggleFullscreen()
                },
            )
        }
        addView(header)
        addView(style.divider(1.5f, style.palette.strongBorder))

        // Main dashboard workspace
        val bodyScroll = style.scrollView()
        val bodyWrapper = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padH, style.dp(10), padH, style.dp(6))
        }
        bodyScroll.addView(
            bodyWrapper,
            ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )

        val splitSchedule = hasSplitSchedule()
        val cols = liveColumns()
        if (splitSchedule) {
            val splitRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
            }
            val leftCol = LinearLayout(context).apply { orientation = VERTICAL }
            renderLiveSection(leftCol, live, slice, columns = cols)
            splitRow.addView(leftCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.45f).apply {
                marginEnd = style.dp(12)
            })

            val rightCol = LinearLayout(context).apply { orientation = VERTICAL }
            renderUpcomingSection(rightCol, maxItems = 7)
            splitRow.addView(rightCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            bodyWrapper.addView(splitRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            renderLiveSection(bodyWrapper, live, slice, columns = cols)
            if (showSchedule && upcoming.isNotEmpty()) {
                val sec = LinearLayout(context).apply { orientation = VERTICAL }
                renderUpcomingSection(sec, maxItems = 4)
                bodyWrapper.addView(
                    sec,
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(10)
                    },
                )
            }
        }

        addView(bodyScroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Footer pagination bar
        addView(style.divider(1f, style.palette.hairline))
        val footer = style.paginationBar(
            pageIndex = pageIndex,
            pageCount = totalPages,
            extraStatus = if (live.isEmpty()) "无开播" else "共 ${live.size} 场直播",
            onPrev = { pagePrev() },
            onNext = { pageNext() },
        ).apply {
            setPadding(padH, style.dp(5), padH, style.dp(5))
        }
        addView(footer)
    }

    private fun renderLiveSection(
        container: LinearLayout,
        allLive: List<Channel>,
        slice: List<Channel>,
        columns: Int,
    ) {
        val headRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(style.label("正在直播", 16f, bold = true))
            addView(
                style.label(allLive.size.toString(), 14f, color = style.palette.mutedInk, tnum = true),
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginStart = style.dp(6)
                },
            )
        }
        container.addView(
            headRow,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = style.dp(8)
            },
        )

        if (station.channels.isEmpty()) {
            container.addView(
                style.emptyBox(
                    title = "还没有关注的 UP 主",
                    description = "添加 B 站 UID 或直播间链接后，桌面看板会自动展示开播状态。",
                    actionLabel = "+ 添加 UP 主",
                ) { host.openFollowDialog() },
            )
            return
        }

        if (allLive.isEmpty()) {
            container.addView(
                style.emptyBox(
                    title = "当前没有主播开播",
                    description = "已关注 ${station.channels.size} 位 UP 主，检测到开播时会自动置顶并提醒。",
                    actionLabel = "立即检测",
                ) { host.refreshNow() },
            )
            return
        }

        val gapPx = style.dp(12)
        slice.chunked(columns).forEachIndexed { rowIdx, rowItems ->
            val row = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.TOP
            }
            for (col in 0 until columns) {
                val lp = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    if (col < columns - 1) marginEnd = gapPx
                }
                val ch = rowItems.getOrNull(col)
                if (ch != null) {
                    row.addView(style.liveCard(ch, compact = true, host = host), lp)
                } else {
                    row.addView(View(context), lp)
                }
            }
            container.addView(
                row,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    if (rowIdx > 0) topMargin = style.dp(12)
                },
            )
        }
    }

    private fun renderUpcomingSection(container: LinearLayout, maxItems: Int) {
        val headRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(
                style.label("近期日程（7天内）", 15f, bold = true),
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(style.badge("${upcoming.size} 条", inverted = false, compact = true))
        }
        container.addView(
            headRow,
            LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = style.dp(8)
            },
        )

        val card = style.card(paddingDp = 10, borderDp = 1.25f)
        upcoming.take(maxItems).forEachIndexed { idx, event ->
            if (idx > 0) {
                card.addView(
                    style.divider(1f, style.palette.hairline),
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, style.dp(1)).apply {
                        topMargin = style.dp(6)
                        bottomMargin = style.dp(6)
                    },
                )
            }
            val row = LinearLayout(context).apply {
                orientation = VERTICAL
                val top = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(
                        style.label("${event.date} ${event.time}", 11.5f, bold = true, color = style.palette.secondaryInk, tnum = true),
                        LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                    )
                    if (event.ongoing) {
                        addView(style.badge("进行中", inverted = true, compact = true))
                    }
                }
                addView(top)
                val titleText = if (event.source.isNotBlank()) "${event.title} · ${event.source}" else event.title
                addView(
                    style.label(titleText, 13f, bold = event.ongoing, maxLines = 1),
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = style.dp(2)
                    },
                )
            }
            card.addView(row)
        }
        container.addView(card)
    }

    companion object {
        private val CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private val DATE_FMT = DateTimeFormatter.ofPattern("M月d日 EEEE", Locale.SIMPLIFIED_CHINESE)
    }
}
