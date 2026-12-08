package com.guzhengsvt.livewatcher.eink.ui

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import com.guzhengsvt.livewatcher.eink.core.TimelineEvent
import com.guzhengsvt.livewatcher.eink.core.TimelineViewData
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as TimeTextStyle
import java.util.Locale

internal class TimelineView(
    private val context: Context,
    private val host: EinkHost,
) : LinearLayout(context) {
    private var style: EinkStyle = EinkStyle(context, EinkPalette.of(false), 1f, false)
    private var timeline: TimelineViewData = TimelineViewData()
    private var offset: Int = 0
    private var syncing: Boolean = false
    private var issue: String? = null
    private var searching: Boolean = false
    private var query: String = ""
    private var showPast: Boolean = false
    private var nowClock: String = formatClock()

    private var onMoveWeek: ((Int) -> Unit)? = null
    private var onDismissIssue: (() -> Unit)? = null
    private var scrollView: ScrollView? = null

    init {
        orientation = VERTICAL
    }

    fun bind(
        style: EinkStyle,
        timeline: TimelineViewData,
        offset: Int,
        syncing: Boolean,
        issue: String?,
        onMoveWeek: (Int) -> Unit,
        onDismissIssue: () -> Unit,
    ) {
        this.style = style
        this.timeline = timeline
        if (this.offset != offset) {
            this.offset = offset
            this.showPast = false
        }
        this.syncing = syncing
        this.issue = issue
        this.nowClock = formatClock()
        this.onMoveWeek = onMoveWeek
        this.onDismissIssue = onDismissIssue
        render()
    }

    fun updateClock() {
        nowClock = formatClock()
        if (timeline.isCurrent) render()
    }

    fun pageNext() {
        val sv = scrollView ?: return
        val step = (sv.height * 0.85f).toInt().coerceAtLeast(style.dp(180))
        sv.scrollBy(0, step)
        host.recordPageTurn()
    }

    fun pagePrev() {
        val sv = scrollView ?: return
        val step = (sv.height * 0.85f).toInt().coerceAtLeast(style.dp(180))
        sv.scrollBy(0, -step)
        host.recordPageTurn()
    }

    private fun render() {
        val prevScrollY = scrollView?.scrollY ?: 0
        removeAllViews()
        setBackgroundColor(style.palette.canvas)

        val tzLabel = ZoneId.systemDefault().getDisplayName(TimeTextStyle.SHORT, Locale.SIMPLIFIED_CHINESE)
        val hasFeeds = timeline.feeds.isNotEmpty()
        val visibleFeeds = timeline.feeds.filter { it.visible }
        val filtering = timeline.feeds.any { !it.visible }
        val trimmedQuery = query.trim()
        val filteredEntries = if (trimmedQuery.isEmpty()) {
            timeline.entries
        } else {
            timeline.entries.filter {
                it.title.contains(trimmedQuery, ignoreCase = true) ||
                    it.source.contains(trimmedQuery, ignoreCase = true)
            }
        }

        val padH = style.dp(14)
        val padV = style.dp(10)

        // Top toolbar
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, style.dp(6))

            val titleCol = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(style.label("时间线", 19.5f, bold = true, maxLines = 1))
                addView(
                    style.label(
                        if (syncing) "正在同步…" else "按${tzLabel}显示",
                        12f,
                        color = style.palette.secondaryInk,
                        maxLines = 1,
                    ),
                )
            }
            addView(titleCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            if (hasFeeds) {
                addView(
                    style.button(if (searching) "取消搜" else "搜索", compact = true, primary = searching) {
                        searching = !searching
                        if (!searching) query = ""
                        render()
                    },
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = style.dp(5)
                    },
                )
            }
            addView(
                style.button(
                    if (syncing) "同步中" else "刷新",
                    compact = true,
                    enabled = hasFeeds && !syncing,
                ) { host.refreshFeedsNow() },
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = style.dp(5)
                },
            )
            if (hasFeeds) {
                addView(
                    style.button(if (filtering) "筛选*" else "筛选", compact = true) {
                        host.openTimelineSourcesDialog()
                    },
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = style.dp(5)
                    },
                )
                addView(
                    style.button("管理", compact = true) { host.openManageFeedsDialog() },
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = style.dp(5)
                    },
                )
            }
            addView(
                style.button("+ 订阅", primary = true, compact = true) {
                    host.openFeedDialog(null, null)
                },
            )
        }
        addView(topBar)
        addView(style.divider(1f, style.palette.strongBorder))

        // Inline search bar
        if (searching && hasFeeds) {
            val searchRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, style.dp(6), padH, style.dp(6))
                val edit = EditText(context).apply {
                    setText(query)
                    setSelection(query.length)
                    hint = "搜索日程或 UP 主"
                    isSingleLine = true
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, style.sp(13.5f))
                    setTextColor(style.palette.ink)
                    setHintTextColor(style.palette.mutedInk)
                    background = style.boxDrawable(style.palette.surface, style.palette.strongBorder, 1.25f, 4f)
                    val p = style.dp(8)
                    setPadding(p, p, p, p)
                    addTextChangedListener(object : TextWatcher {
                        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
                        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
                        override fun afterTextChanged(s: Editable?) {
                            val next = s?.toString().orEmpty()
                            if (next != query) {
                                query = next
                                refreshListOnly()
                            }
                        }
                    })
                }
                addView(edit, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = style.dp(6)
                })
                addView(style.button("清空", compact = true) {
                    query = ""
                    searching = false
                    render()
                })
            }
            addView(searchRow)
            addView(style.divider(1f, style.palette.hairline))
        }

        // Scrollable content body
        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padH, style.dp(10), padH, style.dp(12))
        }
        val sv = style.scrollView().apply {
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        scrollView = sv

        populateBody(body, hasFeeds, visibleFeeds.isNotEmpty(), filteredEntries, trimmedQuery)

        addView(sv, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // Bottom page jump footer for e-ink convenience
        addView(style.divider(1f, style.palette.hairline))
        val footer = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, style.dp(5), padH, style.dp(5))
            addView(style.button("▲ 上翻页", compact = true) { pagePrev() })
            addView(
                style.label("周次翻页 / 音量键滚屏", 11.5f, color = style.palette.mutedInk).apply {
                    gravity = Gravity.CENTER
                },
                LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
            )
            addView(style.button("▼ 下翻页", compact = true) { pageNext() })
        }
        addView(footer)

        if (prevScrollY > 0) {
            sv.post { sv.scrollTo(0, prevScrollY) }
        }
    }

    private fun refreshListOnly() {
        val sv = scrollView ?: return
        val body = sv.getChildAt(0) as? LinearLayout ?: return
        val hasFeeds = timeline.feeds.isNotEmpty()
        val visibleFeeds = timeline.feeds.filter { it.visible }
        val trimmedQuery = query.trim()
        val filteredEntries = if (trimmedQuery.isEmpty()) {
            timeline.entries
        } else {
            timeline.entries.filter {
                it.title.contains(trimmedQuery, ignoreCase = true) ||
                    it.source.contains(trimmedQuery, ignoreCase = true)
            }
        }
        body.removeAllViews()
        populateBody(body, hasFeeds, visibleFeeds.isNotEmpty(), filteredEntries, trimmedQuery)
    }

    private fun populateBody(
        body: LinearLayout,
        hasFeeds: Boolean,
        hasVisibleFeeds: Boolean,
        filteredEntries: List<TimelineEvent>,
        trimmedQuery: String,
    ) {
        issue?.let { text ->
            body.addView(
                style.issueBanner(text) { onDismissIssue?.invoke() },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = style.dp(10)
                },
            )
        }

        if (hasFeeds) {
            val weekRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                val infoCol = LinearLayout(context).apply {
                    orientation = VERTICAL
                    addView(style.label(timeline.label, 17f, bold = true, tnum = true))
                    val caption = buildString {
                        if (timeline.year > 0) append("${timeline.year}年")
                        if (timeline.weekNumber > 0) {
                            if (isNotEmpty()) append(" · ")
                            append("第 ${timeline.weekNumber} 周")
                        }
                        if (timeline.isCurrent) {
                            if (isNotEmpty()) append(" · ")
                            append("本周")
                        }
                    }
                    if (caption.isNotEmpty()) {
                        addView(style.label(caption, 12f, color = style.palette.secondaryInk, tnum = true))
                    }
                }
                addView(infoCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(style.button("◀", compact = true, enabled = offset > -520) {
                    onMoveWeek?.invoke(offset - 1)
                })
                addView(
                    style.button("本周", compact = true, enabled = offset != 0) {
                        onMoveWeek?.invoke(0)
                    },
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginStart = style.dp(4)
                        marginEnd = style.dp(4)
                    },
                )
                addView(style.button("▶", compact = true, enabled = offset < 520) {
                    onMoveWeek?.invoke(offset + 1)
                })
            }
            body.addView(
                weekRow,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = style.dp(12)
                },
            )
        }

        when {
            !hasFeeds -> body.addView(
                style.emptyBox(
                    title = "还没有订阅日程",
                    description = "导入 ICS 订阅链接后，日程会显示在这里。",
                    actionLabel = "导入订阅",
                ) { host.openFeedDialog(null, null) },
            )
            !hasVisibleFeeds -> body.addView(
                style.emptyBox(
                    title = "时间线未选择周表",
                    description = "在「筛选」中勾选要查看的周表。",
                    actionLabel = "选择周表",
                ) { host.openTimelineSourcesDialog() },
            )
            filteredEntries.isEmpty() && trimmedQuery.isNotEmpty() -> body.addView(
                style.emptyBox("没有匹配的日程", "试试其他关键词或切换周次。"),
            )
            filteredEntries.isEmpty() -> body.addView(
                style.emptyBox("这一周暂无日程", "可以切换到其他周，或刷新订阅。"),
            )
            else -> renderAgendaInto(
                context = context,
                style = style,
                target = body,
                entries = filteredEntries,
                isCurrentWeek = timeline.isCurrent,
                singleChannel = false,
                showPast = showPast,
                onTogglePast = {
                    showPast = !showPast
                    render()
                },
                nowClock = nowClock,
            )
        }
    }

    companion object {
        private val CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm")
        private val WEEKDAY_FMT = DateTimeFormatter.ofPattern("E", Locale.SIMPLIFIED_CHINESE)

        fun formatClock(): String = LocalTime.now().format(CLOCK_FMT)

        fun renderAgendaInto(
            context: Context,
            style: EinkStyle,
            target: LinearLayout,
            entries: List<TimelineEvent>,
            isCurrentWeek: Boolean,
            singleChannel: Boolean,
            showPast: Boolean,
            onTogglePast: () -> Unit,
            nowClock: String = formatClock(),
        ) {
            if (isCurrentWeek) {
                val remaining = entries.filter { !it.ended }
                val past = entries.filter { it.ended }

                // Now indicator bar
                val nowRow = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    addView(style.badge("现在 $nowClock", inverted = true, compact = true))
                    addView(
                        style.divider(1.5f, style.palette.strongBorder),
                        LayoutParams(0, style.dp(1.5f), 1f).apply { marginStart = style.dp(8) },
                    )
                }
                target.addView(
                    nowRow,
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = style.dp(10)
                    },
                )

                if (remaining.isEmpty()) {
                    target.addView(
                        style.label("本周后续暂无日程", 13.5f, color = style.palette.secondaryInk),
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = style.dp(10)
                        },
                    )
                } else {
                    renderDayGroups(context, style, target, remaining, singleChannel, muted = false)
                }

                if (past.isNotEmpty()) {
                    val toggleBtn = style.button(
                        if (showPast) "▼ 收起已结束（${past.size}）" else "▶ 已结束（${past.size}）",
                        compact = true,
                        onClick = onTogglePast,
                    )
                    target.addView(
                        toggleBtn,
                        LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            topMargin = style.dp(4)
                            bottomMargin = style.dp(8)
                        },
                    )
                    if (showPast) {
                        renderDayGroups(context, style, target, past, singleChannel, muted = true)
                    }
                }
            } else {
                renderDayGroups(context, style, target, entries, singleChannel, muted = false)
            }
        }

        private fun renderDayGroups(
            context: Context,
            style: EinkStyle,
            target: LinearLayout,
            entries: List<TimelineEvent>,
            singleChannel: Boolean,
            muted: Boolean,
        ) {
            val grouped = entries.groupBy { it.isoDate.ifBlank { it.date } }
            val today = LocalDate.now(ZoneId.systemDefault())

            for ((_, dayEvents) in grouped) {
                val first = dayEvents.first()
                val row = LinearLayout(context).apply {
                    orientation = HORIZONTAL
                    gravity = Gravity.TOP
                }

                // Day badge
                val dayCol = LinearLayout(context).apply {
                    orientation = VERTICAL
                    gravity = Gravity.CENTER_HORIZONTAL
                    val parsed = first.isoDate.takeIf { it.isNotBlank() }
                        ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    if (parsed != null) {
                        val isToday = parsed == today
                        addView(
                            style.label(
                                parsed.format(WEEKDAY_FMT),
                                11.5f,
                                bold = isToday,
                                color = if (isToday) style.palette.ink else style.palette.secondaryInk,
                            ),
                        )
                        val dayBox = style.label(
                            parsed.dayOfMonth.toString(),
                            15f,
                            bold = true,
                            color = if (isToday) style.palette.accentFg else style.palette.ink,
                            tnum = true,
                        ).apply {
                            gravity = Gravity.CENTER
                            background = style.boxDrawable(
                                fillColor = if (isToday) style.palette.accentBg else style.palette.surface,
                                borderColor = style.palette.strongBorder,
                                borderDp = if (isToday) 0f else 1f,
                                cornerDp = 4f,
                            )
                            val sz = style.dp(32)
                            layoutParams = LayoutParams(sz, sz).apply { topMargin = style.dp(3) }
                        }
                        addView(dayBox)
                    } else {
                        addView(style.label(first.date, 12f, bold = true, color = style.palette.secondaryInk, tnum = true))
                    }
                }
                row.addView(dayCol, LayoutParams(style.dp(46), ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = style.dp(10)
                })

                // Event cards column
                val eventsCol = LinearLayout(context).apply {
                    orientation = VERTICAL
                }
                dayEvents.forEachIndexed { idx, event ->
                    val card = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        background = style.boxDrawable(
                            fillColor = if (event.ongoing) style.palette.subtleFill else style.palette.surface,
                            borderColor = if (muted) style.palette.hairline else style.palette.strongBorder,
                            borderDp = if (event.ongoing) 1.75f else 1f,
                            cornerDp = 4f,
                        )
                        val bar = View(context).apply {
                            setBackgroundColor(if (muted) style.palette.hairline else style.palette.strongBorder)
                        }
                        addView(bar, LayoutParams(style.dp(4), ViewGroup.LayoutParams.MATCH_PARENT))

                        val content = LinearLayout(context).apply {
                            orientation = VERTICAL
                            val p = style.dp(8)
                            setPadding(style.dp(10), p, p, p)

                            val top = LinearLayout(context).apply {
                                orientation = HORIZONTAL
                                gravity = Gravity.CENTER_VERTICAL
                                addView(
                                    style.label(
                                        event.title,
                                        14f,
                                        bold = !muted,
                                        color = if (muted) style.palette.mutedInk else style.palette.ink,
                                        maxLines = 2,
                                    ),
                                    LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f),
                                )
                                if (event.ongoing) {
                                    addView(
                                        style.badge("进行中", inverted = true, compact = true),
                                        LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                            marginStart = style.dp(6)
                                        },
                                    )
                                }
                            }
                            addView(top)

                            val meta = buildList {
                                add(event.displayTime)
                                if (!singleChannel && event.source.isNotBlank()) add(event.source)
                            }.joinToString(" · ")
                            addView(
                                style.label(
                                    meta,
                                    12f,
                                    color = if (muted) style.palette.mutedInk else style.palette.secondaryInk,
                                    maxLines = 1,
                                    tnum = true,
                                ),
                                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                    topMargin = style.dp(2)
                                },
                            )
                        }
                        addView(content, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    }
                    eventsCol.addView(
                        card,
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            if (idx > 0) topMargin = style.dp(6)
                        },
                    )
                }
                row.addView(eventsCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

                target.addView(
                    row,
                    LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = style.dp(10)
                    },
                )
            }
        }
    }
}
