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
import com.guzhengsvt.livewatcher.eink.core.Channel
import com.guzhengsvt.livewatcher.eink.core.Station
import java.time.ZoneId
import java.time.format.DateTimeFormatter

internal class WatchView(
    private val context: Context,
    private val host: EinkHost,
) : LinearLayout(context) {
    private var style: EinkStyle = EinkStyle(context, EinkPalette.of(false), 1f, false)
    private var station: Station = Station()
    private var refreshing: Boolean = false
    private var issue: String? = null
    private var isLandscape: Boolean = false

    private var filterIndex: Int = 0 // 0=全部, 1=直播中, 2=未开播
    private var searching: Boolean = false
    private var query: String = ""
    private var pageIndex: Int = 0

    private var onDismissIssue: (() -> Unit)? = null
    private var listBody: LinearLayout? = null
    private var footerHost: LinearLayout? = null
    private var scrollView: ScrollView? = null

    private sealed interface RowEntry {
        data class Heading(val title: String, val count: Int) : RowEntry
        data class LiveGridRow(val items: List<Channel>, val columns: Int) : RowEntry
        data class TileGridRow(val items: List<Channel>, val columns: Int) : RowEntry
    }

    init {
        orientation = VERTICAL
    }

    fun currentFilter(): Int = filterIndex
    fun currentPage(): Int = pageIndex
    fun restoreState(filter: Int, page: Int) {
        filterIndex = filter.coerceIn(0, 2)
        pageIndex = page.coerceAtLeast(0)
    }

    fun bind(
        style: EinkStyle,
        station: Station,
        refreshing: Boolean,
        issue: String?,
        isLandscape: Boolean,
        onDismissIssue: () -> Unit,
    ) {
        this.style = style
        this.station = station
        this.refreshing = refreshing
        this.issue = issue
        this.isLandscape = isLandscape
        this.onDismissIssue = onDismissIssue
        renderAll()
    }

    fun pageNext() {
        val pages = buildPages()
        if (pageIndex + 1 < pages.size) {
            pageIndex++
            renderListAndFooter()
            scrollView?.scrollTo(0, 0)
            host.recordPageTurn()
        }
    }

    fun pagePrev() {
        if (pageIndex > 0) {
            pageIndex--
            renderListAndFooter()
            scrollView?.scrollTo(0, 0)
            host.recordPageTurn()
        }
    }

    private fun filteredChannels(): List<Channel> {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            station.channels
        } else {
            station.channels.filter { ch ->
                ch.room.displayName.contains(trimmed, ignoreCase = true) ||
                    (ch.isLiveNow && ch.room.title.contains(trimmed, ignoreCase = true)) ||
                    ch.room.uid.toString() == trimmed ||
                    ch.room.id.toString() == trimmed
            }
        }
    }

    private fun buildPages(): List<List<RowEntry>> {
        val filtered = filteredChannels()
        val online = filtered.filter { it.isLiveNow }
        val others = filtered.filter { !it.isLiveNow }

        val liveColumns = if (isLandscape) 3 else 2
        val tileColumns = if (isLandscape) 5 else 4

        val entries = mutableListOf<RowEntry>()
        if (filterIndex != 2 && online.isNotEmpty()) {
            entries.add(RowEntry.Heading("正在直播", online.size))
            online.chunked(liveColumns).forEach { row ->
                entries.add(RowEntry.LiveGridRow(row, liveColumns))
            }
        }
        if (filterIndex != 1 && others.isNotEmpty()) {
            val title = when {
                filterIndex == 2 -> "未开播"
                online.isEmpty() -> "全部关注"
                else -> "其他关注"
            }
            entries.add(RowEntry.Heading(title, others.size))
            others.chunked(tileColumns).forEach { row ->
                entries.add(RowEntry.TileGridRow(row, tileColumns))
            }
        }

        if (entries.isEmpty()) return listOf(emptyList())

        val weightBudget = if (isLandscape) 5 else 7
        fun entryWeight(e: RowEntry): Int = when (e) {
            is RowEntry.Heading -> 1
            is RowEntry.LiveGridRow -> 3
            is RowEntry.TileGridRow -> 2
        }

        val pages = mutableListOf<List<RowEntry>>()
        var current = mutableListOf<RowEntry>()
        var used = 0
        for (i in entries.indices) {
            val entry = entries[i]
            val w = entryWeight(entry)
            val nextWeight = if (entry is RowEntry.Heading && i + 1 < entries.size) {
                entryWeight(entries[i + 1])
            } else {
                0
            }
            if (current.isNotEmpty() && used + w + nextWeight > weightBudget) {
                pages.add(current)
                current = mutableListOf()
                used = 0
            }
            current.add(entry)
            used += w
        }
        if (current.isNotEmpty()) pages.add(current)
        return pages
    }

    private fun renderAll() {
        removeAllViews()
        setBackgroundColor(style.palette.canvas)

        val totalCount = station.channels.size
        val liveTotal = station.live().size
        val offlineTotal = totalCount - liveTotal
        val subtitle = when {
            refreshing -> "正在检测…"
            totalCount == 0 -> "关注直播与周表"
            liveTotal == 0 -> "$totalCount 位 UP 主"
            else -> "$totalCount 位 UP 主 · $liveTotal 位直播中"
        }

        val padH = style.dp(14)
        val padV = style.dp(10)

        // Header
        val topBar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(padH, padV, padH, style.dp(6))

            val titleCol = LinearLayout(context).apply {
                orientation = VERTICAL
                addView(style.label("关注", 19.5f, bold = true, maxLines = 1))
                addView(style.label(subtitle, 12f, color = style.palette.secondaryInk, maxLines = 1, tnum = true))
            }
            addView(titleCol, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

            if (totalCount > 0) {
                addView(
                    style.button(if (searching) "取消搜" else "搜索", compact = true, primary = searching) {
                        searching = !searching
                        if (!searching) query = ""
                        pageIndex = 0
                        renderAll()
                    },
                    LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        marginEnd = style.dp(5)
                    },
                )
            }
            addView(
                style.button(
                    if (refreshing) "检测中" else "刷新",
                    compact = true,
                    enabled = totalCount > 0 && !refreshing,
                ) { host.refreshNow() },
                LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    marginEnd = style.dp(5)
                },
            )
            addView(style.button("+ 添加", primary = true, compact = true) { host.openFollowDialog() })
        }
        addView(topBar)
        addView(style.divider(1f, style.palette.strongBorder))

        if (searching && totalCount > 0) {
            val searchRow = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(padH, style.dp(6), padH, style.dp(6))
                val edit = EditText(context).apply {
                    setText(query)
                    setSelection(query.length)
                    hint = "搜索 UP 主、标题或 UID"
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
                                pageIndex = 0
                                renderListAndFooter()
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
                    pageIndex = 0
                    renderAll()
                })
            }
            addView(searchRow)
        }

        if (totalCount > 0) {
            val seg = style.segmentedControl(
                tabs = listOf("全部 ($totalCount)", "直播中 ($liveTotal)", "未开播 ($offlineTotal)"),
                selectedIndex = filterIndex,
            ) { idx ->
                filterIndex = idx
                pageIndex = 0
                renderAll()
            }
            addView(
                seg,
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(padH, style.dp(8), padH, style.dp(4))
                },
            )
        }

        val body = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padH, style.dp(6), padH, style.dp(6))
        }
        listBody = body
        val sv = style.scrollView().apply {
            addView(body, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        scrollView = sv
        addView(sv, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        addView(style.divider(1f, style.palette.hairline))
        val footer = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(padH, style.dp(4), padH, style.dp(4))
        }
        footerHost = footer
        addView(footer)

        renderListAndFooter()
    }

    private fun renderListAndFooter() {
        val body = listBody ?: return
        val footer = footerHost ?: return
        body.removeAllViews()
        footer.removeAllViews()

        issue?.let { text ->
            body.addView(
                style.issueBanner(text) { onDismissIssue?.invoke() },
                LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = style.dp(8)
                },
            )
        }

        val totalCount = station.channels.size
        val filtered = filteredChannels()
        val liveFiltered = filtered.filter { it.isLiveNow }
        val offlineFiltered = filtered.filter { !it.isLiveNow }

        when {
            totalCount == 0 -> {
                body.addView(
                    style.emptyBox(
                        title = "还没有关注的 UP 主",
                        description = "添加 B 站 UID 或直播间链接，开始接收开播提醒。",
                        actionLabel = "添加 UP 主",
                    ) { host.openFollowDialog() },
                )
                return
            }
            filtered.isEmpty() -> {
                body.addView(
                    style.emptyBox("没有匹配的 UP 主", "试试其他关键词、UID 或直播间号。"),
                )
                return
            }
            filterIndex == 1 && liveFiltered.isEmpty() -> {
                body.addView(
                    style.emptyBox("当前没有正在直播的主播", "已关注的主播目前都未开播。"),
                )
                return
            }
            filterIndex == 2 && offlineFiltered.isEmpty() -> {
                body.addView(
                    style.emptyBox("全部都在直播中", "你关注的 UP 主当前都已开播。"),
                )
                return
            }
        }

        val pages = buildPages()
        pageIndex = pageIndex.coerceIn(0, (pages.size - 1).coerceAtLeast(0))
        val currentRows = pages[pageIndex]
        val avatarSizeDp = if (isLandscape) 52 else 58

        currentRows.forEachIndexed { idx, row ->
            when (row) {
                is RowEntry.Heading -> {
                    val h = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        addView(style.label(row.title, 16.5f, bold = true))
                        addView(
                            style.label(row.count.toString(), 14f, color = style.palette.mutedInk, tnum = true),
                            LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                marginStart = style.dp(6)
                            },
                        )
                    }
                    body.addView(
                        h,
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            if (idx > 0) topMargin = style.dp(8)
                            bottomMargin = style.dp(5)
                        },
                    )
                }
                is RowEntry.LiveGridRow -> {
                    val gridRow = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        gravity = Gravity.TOP
                    }
                    val gapPx = style.dp(12)
                    for (col in 0 until row.columns) {
                        val lp = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (col < row.columns - 1) marginEnd = gapPx
                        }
                        val ch = row.items.getOrNull(col)
                        if (ch != null) {
                            gridRow.addView(style.liveCard(ch, compact = true, host = host), lp)
                        } else {
                            gridRow.addView(View(context), lp)
                        }
                    }
                    body.addView(
                        gridRow,
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = style.dp(12)
                        },
                    )
                }
                is RowEntry.TileGridRow -> {
                    val gridRow = LinearLayout(context).apply {
                        orientation = HORIZONTAL
                        gravity = Gravity.TOP
                    }
                    val gapPx = style.dp(8)
                    for (col in 0 until row.columns) {
                        val lp = LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                            if (col < row.columns - 1) marginEnd = gapPx
                        }
                        val ch = row.items.getOrNull(col)
                        if (ch != null) {
                            gridRow.addView(style.followingTile(ch, avatarSizeDp, host), lp)
                        } else {
                            gridRow.addView(View(context), lp)
                        }
                    }
                    body.addView(
                        gridRow,
                        LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                            bottomMargin = style.dp(4)
                        },
                    )
                }
            }
        }

        val lastCheck = station.checkedAt?.let {
            "上次检测 ${TIME_FMT.withZone(ZoneId.systemDefault()).format(it)}"
        }
        footer.addView(
            style.paginationBar(
                pageIndex = pageIndex,
                pageCount = pages.size,
                extraStatus = lastCheck,
                onPrev = { pagePrev() },
                onNext = { pageNext() },
            ),
        )
    }

    companion object {
        private val TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss")
    }
}
