package com.guzhengsvt.livewatcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as TimeTextStyle
import java.util.Locale
import kotlinx.coroutines.delay
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.ChevronBackward
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.ContactsCircle
import top.yukonga.miuix.kmp.icon.symbol.ExpandMore1
import top.yukonga.miuix.kmp.icon.symbol.Filter
import top.yukonga.miuix.kmp.icon.symbol.ListView
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Schedule
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.window.WindowBottomSheet
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
internal fun TimelinePage(
    timeline: Timeline,
    offset: Int,
    syncing: Boolean,
    issue: String?,
    onDismissIssue: () -> Unit,
    bottomInset: Dp,
    move: (Int) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Feed) -> Unit,
    onToggleFeedVisible: (Feed, Boolean) -> Unit,
    onRefresh: () -> Unit,
) {
    val sc = LocalStationColors.current
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var showSources by rememberSaveable { mutableStateOf(false) }
    var showManage by rememberSaveable { mutableStateOf(false) }
    var showPast by rememberSaveable(offset) { mutableStateOf(false) }
    var nowClock by remember { mutableStateOf(formatNowClock()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowClock = formatNowClock()
            delay(15_000L)
        }
    }

    val tzLabel = remember {
        ZoneId.systemDefault().getDisplayName(TimeTextStyle.SHORT, Locale.SIMPLIFIED_CHINESE)
    }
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

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "时间线",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    color = sc.primaryText,
                    maxLines = 1,
                )
                Text(
                    text = if (syncing) "正在同步…" else "按${tzLabel}显示",
                    fontSize = 13.sp,
                    color = sc.secondaryText,
                    maxLines = 1,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (hasFeeds) {
                    ToolbarIconButton(
                        symbol = MiuixIcons.Symbol.Search,
                        contentDescription = if (searching) "关闭搜索" else "搜索日程",
                        tint = if (searching) sc.accent else sc.primaryText,
                        onClick = {
                            if (searching) {
                                searching = false
                                query = ""
                            } else {
                                searching = true
                            }
                        },
                    )
                }
                if (syncing) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                    }
                } else {
                    ToolbarIconButton(
                        symbol = MiuixIcons.Symbol.Refresh,
                        contentDescription = "刷新日程",
                        enabled = hasFeeds,
                        onClick = onRefresh,
                    )
                }
                if (hasFeeds) {
                    ToolbarIconButton(
                        symbol = MiuixIcons.Symbol.Filter,
                        contentDescription = "显示主播",
                        badgeDot = filtering,
                        onClick = { showSources = true },
                    )
                    ToolbarIconButton(
                        symbol = MiuixIcons.Symbol.ListView,
                        contentDescription = "管理订阅",
                        onClick = { showManage = true },
                    )
                }
                ToolbarIconButton(
                    symbol = MiuixIcons.Symbol.Add,
                    contentDescription = "导入订阅",
                    tint = sc.accent,
                    onClick = onAdd,
                )
            }
        }

        AnimatedVisibility(visible = searching && hasFeeds) {
            InlineSearchBar(
                query = query,
                placeholder = "搜索日程或 UP 主",
                onQueryChange = { query = it },
                onClose = {
                    searching = false
                    query = ""
                },
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
            )
        }

        PullToRefresh(
            isRefreshing = syncing,
            onRefresh = onRefresh,
            modifier = Modifier.weight(1f),
            color = sc.accent,
        ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = bottomInset),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                if (issue != null) {
                    item(key = "issue") {
                        IssueBanner(text = issue, onDismiss = onDismissIssue)
                    }
                }

                if (hasFeeds) {
                    item(key = "week-header") {
                        WeekHeader(timeline = timeline, offset = offset, move = move)
                    }
                }

                when {
                    !hasFeeds -> {
                        item(key = "empty-feeds") {
                            EmptyState(
                                symbol = MiuixIcons.Symbol.Schedule,
                                title = "还没有订阅日程",
                                description = "导入 ICS 订阅链接后，日程会显示在这里。",
                                actionLabel = "导入订阅",
                                onAction = onAdd,
                            )
                        }
                    }

                    visibleFeeds.isEmpty() -> {
                        item(key = "empty-sources") {
                            EmptyState(
                                symbol = MiuixIcons.Symbol.Filter,
                                title = "时间线未选择周表",
                                description = "在「显示主播」中勾选要查看的周表。",
                                actionLabel = "选择周表",
                                onAction = { showSources = true },
                            )
                        }
                    }

                    filteredEntries.isEmpty() && trimmedQuery.isNotEmpty() -> {
                        item(key = "empty-search") {
                            EmptyState(
                                symbol = MiuixIcons.Symbol.Search,
                                title = "没有匹配的日程",
                                description = "试试其他关键词或切换周次。",
                            )
                        }
                    }

                    filteredEntries.isEmpty() -> {
                        item(key = "empty-week") {
                            EmptyState(
                                symbol = MiuixIcons.Symbol.Schedule,
                                title = "这一周暂无日程",
                                description = "可以切换到其他周，或刷新订阅。",
                            )
                        }
                    }

                    else -> {
                        scheduleAgendaItems(
                            entries = filteredEntries,
                            isCurrentWeek = timeline.isCurrent,
                            singleChannel = false,
                            showPast = showPast,
                            onTogglePast = { showPast = !showPast },
                            nowClock = nowClock,
                            sc = sc,
                        )
                    }
                }
            }
        }
    }

    if (showSources) {
        TimelineSourcesSheet(
            feeds = timeline.feeds,
            dismiss = { showSources = false },
            onToggleVisible = onToggleFeedVisible,
        )
    }

    if (showManage) {
        ManageFeedsSheet(
            feeds = timeline.feeds,
            dismiss = { showManage = false },
            onAdd = {
                showManage = false
                onAdd()
            },
            onEdit = {
                showManage = false
                onEdit(it)
            },
        )
    }
}

@Composable
internal fun ChannelScheduleSheet(
    channel: Channel,
    timeline: Timeline,
    offset: Int,
    syncing: Boolean,
    move: (Int) -> Unit,
    dismiss: () -> Unit,
    onAddFeed: () -> Unit,
    onEditFeed: (Feed) -> Unit,
    onRefresh: () -> Unit,
) {
    val sc = LocalStationColors.current
    var showPast by rememberSaveable(channel.room.uid, offset) { mutableStateOf(false) }
    var nowClock by remember { mutableStateOf(formatNowClock()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowClock = formatNowClock()
            delay(15_000L)
        }
    }

    WindowBottomSheet(
        show = true,
        title = "周表 · ${channel.room.displayName}",
        startAction = {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = "关闭",
                onClick = dismiss,
            )
        },
        endAction = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (timeline.feeds.isNotEmpty()) {
                    if (syncing) {
                        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                            CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                        }
                    } else {
                        ToolbarIconButton(
                            symbol = MiuixIcons.Symbol.Refresh,
                            contentDescription = "刷新日程",
                            onClick = onRefresh,
                        )
                    }
                }
                ToolbarIconButton(
                    symbol = MiuixIcons.Symbol.Add,
                    contentDescription = "导入订阅",
                    tint = sc.accent,
                    onClick = onAddFeed,
                )
            }
        },
        onDismissRequest = dismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (timeline.feeds.isEmpty()) {
                EmptyState(
                    symbol = MiuixIcons.Symbol.Schedule,
                    title = "这位 UP 主还没有周表",
                    description = "导入 ICS 订阅链接后，日程会显示在这里。",
                    actionLabel = "导入订阅",
                    onAction = onAddFeed,
                )
            } else {
                WeekHeader(timeline = timeline, offset = offset, move = move)
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 420.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                    contentPadding = PaddingValues(bottom = 8.dp),
                ) {
                    if (timeline.entries.isEmpty()) {
                        item(key = "channel-empty-week") {
                            EmptyState(
                                symbol = MiuixIcons.Symbol.Schedule,
                                title = "这一周暂无日程",
                                description = "可以切换到其他周，或刷新订阅。",
                            )
                        }
                    } else {
                        scheduleAgendaItems(
                            entries = timeline.entries,
                            isCurrentWeek = timeline.isCurrent,
                            singleChannel = true,
                            showPast = showPast,
                            onTogglePast = { showPast = !showPast },
                            nowClock = nowClock,
                            sc = sc,
                        )
                    }
                    item(key = "channel-feeds") {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "已关联订阅",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = sc.secondaryText,
                            )
                            GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                                timeline.feeds.forEachIndexed { index, feed ->
                                    if (index > 0) GroupedDivider()
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 46.dp)
                                            .clickable(role = Role.Button) { onEditFeed(feed) }
                                            .padding(vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = feed.name,
                                                fontSize = 14.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = sc.primaryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            Text(
                                                text = feed.url,
                                                fontSize = 12.sp,
                                                color = sc.secondaryText,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        Symbol(
                                            symbol = MiuixIcons.Symbol.ChevronForward,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                            weight = SymbolWeights.Medium,
                                            tint = sc.tertiaryText,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekHeader(
    timeline: Timeline,
    offset: Int,
    move: (Int) -> Unit,
) {
    val sc = LocalStationColors.current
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
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = timeline.label,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = sc.primaryText,
                style = TabularDigits,
            )
            if (caption.isNotEmpty()) {
                Text(
                    text = caption,
                    fontSize = 13.sp,
                    color = sc.secondaryText,
                    style = TabularDigits,
                )
            }
        }
        val stepperShape = RoundedCornerShape(11.dp)
        Row(
            modifier = Modifier
                .clip(stepperShape)
                .background(sc.raised)
                .border(0.5.dp, sc.hairline, stepperShape)
                .height(34.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight()
                    .clickable(enabled = offset > -520, role = Role.Button) { move(offset - 1) }
                    .semantics { contentDescription = "上一周" },
                contentAlignment = Alignment.Center,
            ) {
                Symbol(
                    symbol = MiuixIcons.Symbol.ChevronBackward,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    weight = SymbolWeights.Medium,
                    tint = if (offset > -520) sc.primaryText else sc.tertiaryText,
                )
            }
            Box(Modifier.width(0.5.dp).fillMaxHeight().background(sc.divider))
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .clickable(enabled = offset != 0, role = Role.Button) { move(0) }
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "本周",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (offset != 0) sc.primaryText else sc.tertiaryText,
                )
            }
            Box(Modifier.width(0.5.dp).fillMaxHeight().background(sc.divider))
            Box(
                modifier = Modifier
                    .width(34.dp)
                    .fillMaxHeight()
                    .clickable(enabled = offset < 520, role = Role.Button) { move(offset + 1) }
                    .semantics { contentDescription = "下一周" },
                contentAlignment = Alignment.Center,
            ) {
                Symbol(
                    symbol = MiuixIcons.Symbol.ChevronForward,
                    contentDescription = null,
                    modifier = Modifier.size(15.dp),
                    weight = SymbolWeights.Medium,
                    tint = if (offset < 520) sc.primaryText else sc.tertiaryText,
                )
            }
        }
    }
}

private fun LazyListScope.scheduleAgendaItems(
    entries: List<Event>,
    isCurrentWeek: Boolean,
    singleChannel: Boolean,
    showPast: Boolean,
    onTogglePast: () -> Unit,
    nowClock: String,
    sc: StationColors,
) {
    if (isCurrentWeek) {
        val remaining = entries.filter { !it.ended }
        val past = entries.filter { it.ended }
        item(key = "now-indicator") {
            NowIndicator(nowClock)
        }
        if (remaining.isEmpty()) {
            item(key = "no-remaining") {
                Text(
                    text = "本周后续暂无日程",
                    fontSize = 14.sp,
                    color = sc.secondaryText,
                    modifier = Modifier.padding(start = 60.dp, top = 4.dp, bottom = 4.dp),
                )
            }
        } else {
            agendaDayGroups(
                prefix = "upcoming",
                entries = remaining,
                singleChannel = singleChannel,
                endedGroup = false,
                sc = sc,
            )
        }
        if (past.isNotEmpty()) {
            item(key = "past-toggle") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClick = onTogglePast)
                        .padding(vertical = 8.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Symbol(
                        symbol = if (showPast) MiuixIcons.Symbol.ExpandMore1 else MiuixIcons.Symbol.ChevronForward,
                        contentDescription = null,
                        modifier = Modifier.size(15.dp),
                        weight = SymbolWeights.Medium,
                        tint = sc.secondaryText,
                    )
                    Text(
                        text = "已结束（${past.size}）",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = sc.secondaryText,
                    )
                }
            }
            if (showPast) {
                agendaDayGroups(
                    prefix = "past",
                    entries = past,
                    singleChannel = singleChannel,
                    endedGroup = true,
                    sc = sc,
                )
            }
        }
    } else {
        agendaDayGroups(
            prefix = "week",
            entries = entries,
            singleChannel = singleChannel,
            endedGroup = false,
            sc = sc,
        )
    }
}

private fun LazyListScope.agendaDayGroups(
    prefix: String,
    entries: List<Event>,
    singleChannel: Boolean,
    endedGroup: Boolean,
    sc: StationColors,
) {
    val grouped = entries.groupBy { it.isoDate.ifBlank { it.date } }
    items(
        items = grouped.entries.toList(),
        key = { "$prefix-${it.key}" },
    ) { (dayKey, dayEvents) ->
        val first = dayEvents.first()
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            DayBadge(isoDate = first.isoDate, fallbackDate = first.date)
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                dayEvents.forEach { event ->
                    val color = if (singleChannel) {
                        sc.accent
                    } else {
                        scheduleSourceColor(event.sourceId, sc.isDark)
                    }
                    ScheduleEventRow(
                        event = event,
                        color = color,
                        showSource = !singleChannel,
                        muted = endedGroup || event.ended,
                    )
                }
            }
        }
    }
}

@Composable
private fun NowIndicator(clock: String) {
    val sc = LocalStationColors.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(sc.live)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) {
            Text(
                text = "现在 $clock",
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                style = TabularDigits,
            )
        }
        Box(
            modifier = Modifier
                .weight(1f)
                .height(1.dp)
                .background(sc.live),
        )
    }
}

@Composable
private fun DayBadge(isoDate: String, fallbackDate: String) {
    val sc = LocalStationColors.current
    val parsed = remember(isoDate) {
        isoDate.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
    }
    if (parsed != null) {
        val today = LocalDate.now(ZoneId.systemDefault())
        val isToday = parsed == today
        val weekday = parsed.format(DateTimeFormatter.ofPattern("E", Locale.SIMPLIFIED_CHINESE))
        Column(
            modifier = Modifier.width(48.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(
                text = weekday,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (isToday) sc.accent else sc.secondaryText,
            )
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .then(if (isToday) Modifier.clip(CircleShape).background(sc.accent) else Modifier),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = parsed.dayOfMonth.toString(),
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isToday) sc.onAccent else sc.primaryText,
                    style = TabularDigits,
                )
            }
        }
    } else {
        Text(
            text = fallbackDate,
            modifier = Modifier.width(48.dp),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = sc.secondaryText,
            style = TabularDigits,
        )
    }
}

@Composable
private fun ScheduleEventRow(
    event: Event,
    color: Color,
    showSource: Boolean,
    muted: Boolean,
) {
    val sc = LocalStationColors.current
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .alpha(if (muted) 0.68f else 1f)
            .clip(shape)
            .background(color.copy(alpha = if (event.ongoing) 0.20f else 0.11f)),
    ) {
        Box(
            modifier = Modifier
                .padding(start = 6.dp, top = 7.dp, bottom = 7.dp)
                .width(3.5.dp)
                .fillMaxHeight()
                .clip(CircleShape)
                .background(color),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = event.title,
                    modifier = Modifier.weight(1f),
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = sc.primaryText,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (event.ongoing) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(sc.live),
                        )
                        Text(
                            text = "进行中",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = sc.live,
                        )
                    }
                }
            }
            val meta = buildList {
                add(event.displayTime)
                if (showSource && event.source.isNotBlank()) add(event.source)
            }.joinToString(" · ")
            Text(
                text = meta,
                fontSize = 12.sp,
                color = sc.secondaryText,
                style = TabularDigits,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun TimelineSourcesSheet(
    feeds: List<Feed>,
    dismiss: () -> Unit,
    onToggleVisible: (Feed, Boolean) -> Unit,
) {
    val sc = LocalStationColors.current
    val sources = remember(feeds) {
        feeds.distinctBy { it.sourceId.ifBlank { it.id } }
            .sortedBy { it.name.lowercase(Locale.getDefault()) }
    }
    WindowBottomSheet(
        show = true,
        title = "在时间线中显示",
        endAction = {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = "关闭",
                onClick = dismiss,
            )
        },
        onDismissRequest = dismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    sources.forEachIndexed { index, feed ->
                        if (index > 0) GroupedDivider()
                        val dotColor = scheduleSourceColor(feed.sourceId.ifBlank { feed.id }, sc.isDark)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(dotColor),
                            )
                            Text(
                                text = feed.name,
                                modifier = Modifier.weight(1f),
                                fontSize = 15.sp,
                                color = sc.primaryText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Switch(
                                checked = feed.visible,
                                onCheckedChange = { onToggleVisible(feed, it) },
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionPillButton(
                    text = "全部显示",
                    onClick = {
                        sources.filter { !it.visible }.forEach { onToggleVisible(it, true) }
                    },
                    modifier = Modifier.weight(1f),
                    enabled = sources.any { !it.visible },
                )
                ActionPillButton(
                    text = "完成",
                    onClick = dismiss,
                    modifier = Modifier.weight(1f),
                    primary = true,
                )
            }
        }
    }
}

@Composable
private fun ManageFeedsSheet(
    feeds: List<Feed>,
    dismiss: () -> Unit,
    onAdd: () -> Unit,
    onEdit: (Feed) -> Unit,
) {
    val sc = LocalStationColors.current
    WindowBottomSheet(
        show = true,
        title = "管理订阅",
        startAction = {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = "关闭",
                onClick = dismiss,
            )
        },
        endAction = {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Add,
                contentDescription = "导入订阅",
                tint = sc.accent,
                onClick = onAdd,
            )
        },
        onDismissRequest = dismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    feeds.forEachIndexed { index, feed ->
                        if (index > 0) GroupedDivider()
                        val subtitle = buildString {
                            if (!feed.visible) append("已隐藏 · ")
                            append(feed.url)
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable(role = Role.Button) { onEdit(feed) }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = feed.name,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        color = sc.primaryText,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (feed.warnings.isNotEmpty()) {
                                        Text(
                                            text = "${feed.warnings.size} 提示",
                                            fontSize = 11.sp,
                                            color = sc.warning,
                                        )
                                    }
                                }
                                Text(
                                    text = subtitle,
                                    fontSize = 12.sp,
                                    color = sc.secondaryText,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            Symbol(
                                symbol = MiuixIcons.Symbol.ChevronForward,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                weight = SymbolWeights.Medium,
                                tint = sc.tertiaryText,
                            )
                        }
                    }
                }
            }
            ActionPillButton(
                text = "完成",
                onClick = dismiss,
                modifier = Modifier.fillMaxWidth(),
                primary = true,
            )
        }
    }
}

@Composable
internal fun FollowSheet(
    busy: Boolean,
    dismiss: () -> Unit,
    submit: (String) -> Unit,
) {
    val sc = LocalStationColors.current
    val input = rememberTextFieldState("")
    WindowBottomSheet(
        show = true,
        title = "添加 UP 主",
        endAction = {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = "关闭",
                enabled = !busy,
                onClick = dismiss,
            )
        },
        allowDismiss = !busy,
        onDismissRequest = { if (!busy) dismiss() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(sc.accent.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Symbol(
                        symbol = MiuixIcons.Symbol.ContactsCircle,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp),
                        weight = SymbolWeights.Medium,
                        tint = sc.accent,
                    )
                }
                Text(
                    text = "输入 UID，或粘贴 B 站个人空间、直播间链接。",
                    fontSize = 13.sp,
                    color = sc.secondaryText,
                    modifier = Modifier.weight(1f),
                )
            }
            TextField(
                state = input,
                modifier = Modifier.fillMaxWidth(),
                label = "UID、个人空间或直播间链接",
                lineLimits = TextFieldLineLimits.SingleLine,
                enabled = !busy,
            )
            if (busy) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    CircularProgressIndicator(size = 16.dp, strokeWidth = 2.dp)
                    Text(
                        text = "正在查找直播间…",
                        fontSize = 13.sp,
                        color = sc.secondaryText,
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionPillButton(
                    text = "取消",
                    onClick = dismiss,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
                ActionPillButton(
                    text = if (busy) "添加中…" else "添加关注",
                    onClick = { submit(input.text.toString()) },
                    modifier = Modifier.weight(1f),
                    primary = true,
                    enabled = !busy && input.text.isNotBlank(),
                )
            }
        }
    }
}

@Composable
internal fun FeedSheet(
    feed: Feed?,
    defaultUid: Long?,
    channels: List<Channel>,
    busy: Boolean,
    dismiss: () -> Unit,
    save: (String, Long?) -> Unit,
    showOnTimeline: (Feed, Boolean) -> Unit,
    remove: (Feed) -> Unit,
) {
    val sc = LocalStationColors.current
    val input = rememberTextFieldState(feed?.url.orEmpty())
    var uid by rememberSaveable(feed?.id) { mutableStateOf(if (feed == null) defaultUid else feed.uid) }
    var chooseChannel by rememberSaveable { mutableStateOf(false) }
    var showWarnings by rememberSaveable { mutableStateOf(false) }
    var confirmRemoval by remember { mutableStateOf(false) }

    if (confirmRemoval && feed != null) {
        ConfirmDialog(
            title = "取消这份日程订阅？",
            message = "已同步的日程会一并移除。",
            label = "取消订阅",
            busy = busy,
            destructive = true,
            dismiss = { confirmRemoval = false },
            confirm = { remove(feed) },
        )
        return
    }

    val selectedName = uid?.let { target ->
        channels.firstOrNull { it.room.uid == target }?.room?.displayName ?: "UID $target"
    }
    val showSampleButton = feed == null &&
        (defaultUid == null || channels.any { it.room.uid == defaultUid && it.room.id == 25034104L })

    WindowBottomSheet(
        show = true,
        title = if (feed == null) "导入 ICS 订阅" else "编辑订阅",
        endAction = {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = "关闭",
                enabled = !busy,
                onClick = dismiss,
            )
        },
        allowDismiss = !busy,
        onDismissRequest = { if (!busy) dismiss() },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .imePadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "支持 https:// 与 webcal:// 开头的日历链接，日程按本机时区显示。",
                    fontSize = 13.sp,
                    color = sc.secondaryText,
                )
                TextField(
                    state = input,
                    modifier = Modifier.fillMaxWidth(),
                    label = "https://…/schedule.ics",
                    lineLimits = TextFieldLineLimits.SingleLine,
                    enabled = !busy,
                )
                if (showSampleButton) {
                    Text(
                        text = "使用明前奶绿的示例周表",
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = !busy, role = Role.Button) {
                                input.setTextAndPlaceCursorAtEnd("https://laplace.live/schedule.ics")
                                if (uid == null) {
                                    uid = channels.firstOrNull { it.room.id == 25034104L }?.room?.uid
                                }
                            }
                            .padding(vertical = 4.dp, horizontal = 2.dp),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = sc.accent,
                    )
                }

                GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable(enabled = !busy, role = Role.Button) { chooseChannel = !chooseChannel }
                            .padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "关联 UP 主",
                            fontSize = 15.sp,
                            color = sc.primaryText,
                            modifier = Modifier.weight(1f),
                        )
                        Text(
                            text = selectedName ?: "独立订阅",
                            fontSize = 14.sp,
                            color = sc.secondaryText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Symbol(
                            symbol = if (chooseChannel) MiuixIcons.Symbol.ExpandMore1 else MiuixIcons.Symbol.ChevronForward,
                            contentDescription = null,
                            modifier = Modifier.size(15.dp),
                            weight = SymbolWeights.Medium,
                            tint = sc.tertiaryText,
                        )
                    }
                    AnimatedVisibility(visible = chooseChannel) {
                        Column {
                            GroupedDivider()
                            FeedChannelOption(
                                label = "独立订阅",
                                selected = uid == null,
                                onClick = { uid = null; chooseChannel = false },
                            )
                            channels.forEach { ch ->
                                GroupedDivider()
                                FeedChannelOption(
                                    label = ch.room.displayName,
                                    selected = uid == ch.room.uid,
                                    onClick = { uid = ch.room.uid; chooseChannel = false },
                                )
                            }
                        }
                    }
                    if (feed != null) {
                        GroupedDivider()
                        SettingToggleRow(
                            title = "在时间线显示",
                            checked = feed.visible,
                            onCheckedChange = { showOnTimeline(feed, it) },
                            enabled = !busy,
                        )
                    }
                }

                if (feed != null) {
                    feed.updatedAt?.let { instant ->
                        val formatted = DateTimeFormatter.ofPattern("M月d日 HH:mm")
                            .withZone(ZoneId.systemDefault())
                            .format(instant)
                        Text(
                            text = "最近同步 · $formatted",
                            fontSize = 12.sp,
                            color = sc.secondaryText,
                            style = TabularDigits,
                        )
                    }
                    if (feed.warnings.isNotEmpty()) {
                        GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(role = Role.Button) { showWarnings = !showWarnings },
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "日历解析提示（${feed.warnings.size}）",
                                    modifier = Modifier.weight(1f),
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = sc.warning,
                                )
                                Symbol(
                                    symbol = if (showWarnings) MiuixIcons.Symbol.ExpandMore1 else MiuixIcons.Symbol.ChevronForward,
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    weight = SymbolWeights.Medium,
                                    tint = sc.tertiaryText,
                                )
                            }
                            AnimatedVisibility(visible = showWarnings) {
                                SelectionContainer {
                                    Text(
                                        text = feed.warnings.joinToString("\n"),
                                        modifier = Modifier.padding(top = 8.dp),
                                        fontSize = 12.sp,
                                        color = sc.secondaryText,
                                    )
                                }
                            }
                        }
                    }
                    ActionPillButton(
                        text = "取消订阅…",
                        onClick = { confirmRemoval = true },
                        modifier = Modifier.fillMaxWidth(),
                        destructive = true,
                        enabled = !busy,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionPillButton(
                    text = "取消",
                    onClick = dismiss,
                    modifier = Modifier.weight(1f),
                    enabled = !busy,
                )
                ActionPillButton(
                    text = if (busy) "正在处理…" else if (feed == null) "订阅" else "保存",
                    onClick = { save(input.text.toString(), uid) },
                    modifier = Modifier.weight(1f),
                    primary = true,
                    enabled = !busy && input.text.isNotBlank(),
                )
            }
        }
    }
}

@Composable
private fun FeedChannelOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val sc = LocalStationColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) sc.accent else sc.primaryText,
        )
    }
}

@Composable
internal fun RulesSheet(
    areas: List<Area>,
    globalRules: CategoryRules,
    channel: Channel?,
    busy: Boolean,
    dismiss: () -> Unit,
    inheritRules: (Long) -> Unit,
    resetRules: (Long?) -> Unit,
    setRule: (Long?, Int?, Int?, Boolean) -> Unit,
) {
    val sc = LocalStationColors.current
    var expandedAreaId by remember { mutableStateOf<Int?>(null) }
    var customMode by remember(channel?.room?.uid, channel?.categoryRules != null) {
        mutableStateOf(channel?.categoryRules != null)
    }
    val activeRules = if (channel != null) {
        channel.categoryRules ?: globalRules
    } else {
        globalRules
    }
    val showEditor = channel == null || customMode

    WindowBottomSheet(
        show = true,
        title = if (channel != null) "提醒分区 · ${channel.room.displayName}" else "全局提醒分区",
        endAction = {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = "关闭",
                onClick = dismiss,
            )
        },
        onDismissRequest = dismiss,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (channel != null) {
                TabRowWithContour(
                    tabs = listOf("跟随全局", "自定义分区"),
                    selectedTabIndex = if (customMode) 1 else 0,
                    onTabSelected = { index ->
                        if (index == 0) {
                            customMode = false
                            if (channel.categoryRules != null) inheritRules(channel.room.uid)
                        } else {
                            customMode = true
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = TabRowDefaults.tabRowColors(
                        backgroundColor = sc.control,
                        contentColor = sc.secondaryText,
                        selectedBackgroundColor = sc.raised,
                        selectedContentColor = sc.primaryText,
                    ),
                )
                Text(
                    text = if (customMode) {
                        "自定义分区只覆盖全局分区选择；仍受全局通知和此 UP 主开播提醒开关控制。"
                    } else {
                        "此 UP 主当前使用全局分区规则。"
                    },
                    fontSize = 12.sp,
                    color = sc.secondaryText,
                )
            }

            if (showEditor) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "展开一级分区可单独设置二级分区；切换一级分区会同时设置其下全部二级分区。",
                        modifier = Modifier.weight(1f),
                        fontSize = 12.sp,
                        color = sc.secondaryText,
                    )
                    ActionPillButton(
                        text = "全部开启",
                        onClick = { resetRules(channel?.room?.uid) },
                        enabled = !busy && activeRules != CategoryRules(),
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
                        SettingToggleRow(
                            title = "其他分区默认提醒",
                            checked = activeRules.defaultAllowed,
                            onCheckedChange = { setRule(channel?.room?.uid, null, null, it) },
                            enabled = !busy,
                        )
                        if (areas.isEmpty()) {
                            GroupedDivider()
                            Text(
                                text = "正在读取分区…",
                                modifier = Modifier.padding(vertical = 12.dp),
                                fontSize = 13.sp,
                                color = sc.secondaryText,
                            )
                        } else {
                            areas.forEach { area ->
                                GroupedDivider()
                                val groupAllowed = activeRules.allows(area.id)
                                val hasOverrides = activeRules.hasSubgroupOverrides(area)
                                val expanded = expandedAreaId == area.id
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .then(
                                            if (area.children.isNotEmpty()) {
                                                Modifier.clickable(role = Role.Button) {
                                                    expandedAreaId = if (expanded) null else area.id
                                                }
                                            } else {
                                                Modifier
                                            }
                                        )
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    if (area.children.isNotEmpty()) {
                                        Symbol(
                                            symbol = if (expanded) MiuixIcons.Symbol.ExpandMore1 else MiuixIcons.Symbol.ChevronForward,
                                            contentDescription = if (expanded) "收起二级分区" else "展开二级分区",
                                            modifier = Modifier.size(15.dp),
                                            weight = SymbolWeights.Medium,
                                            tint = sc.tertiaryText,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.weight(1f),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = area.name,
                                            fontSize = 15.sp,
                                            color = sc.primaryText,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        if (hasOverrides) {
                                            Text(
                                                text = "含单独设置",
                                                fontSize = 11.sp,
                                                color = sc.secondaryText,
                                            )
                                        }
                                    }
                                    Switch(
                                        checked = groupAllowed,
                                        onCheckedChange = { setRule(channel?.room?.uid, area.id, null, it) },
                                        enabled = !busy,
                                    )
                                }
                                AnimatedVisibility(visible = expanded && area.children.isNotEmpty()) {
                                    Column(Modifier.padding(start = 22.dp, bottom = 6.dp)) {
                                        area.children.forEach { child ->
                                            val childAllowed = activeRules.allows(area.id, child.id)
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .heightIn(min = 40.dp)
                                                    .clickable(enabled = !busy, role = Role.Checkbox) {
                                                        setRule(channel?.room?.uid, area.id, child.id, !childAllowed)
                                                    }
                                                    .padding(vertical = 4.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            ) {
                                                Checkbox(
                                                    state = if (childAllowed) ToggleableState.On else ToggleableState.Off,
                                                    onClick = { setRule(channel?.room?.uid, area.id, child.id, !childAllowed) },
                                                    enabled = !busy,
                                                )
                                                Text(
                                                    text = child.name,
                                                    fontSize = 14.sp,
                                                    color = sc.primaryText,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ActionPillButton(
                text = "完成",
                onClick = dismiss,
                modifier = Modifier.fillMaxWidth(),
                primary = true,
            )
        }
    }
}

@Composable
internal fun ConfirmDialog(
    title: String,
    message: String,
    label: String,
    busy: Boolean,
    destructive: Boolean = false,
    dismiss: () -> Unit,
    confirm: () -> Unit,
) {
    WindowDialog(
        show = true,
        cornerRadius = 22.dp,
        insideMargin = DpSize(20.dp, 18.dp),
        title = title,
        summary = message,
        onDismissRequest = { if (!busy) dismiss() },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionPillButton(
                text = "取消",
                onClick = dismiss,
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
            ActionPillButton(
                text = if (busy) "正在处理…" else label,
                onClick = confirm,
                modifier = Modifier.weight(1f),
                primary = !destructive,
                destructive = destructive,
                enabled = !busy,
            )
        }
    }
}

private fun formatNowClock(): String =
    LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))
