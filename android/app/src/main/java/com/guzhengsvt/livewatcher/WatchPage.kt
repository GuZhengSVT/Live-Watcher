package com.guzhengsvt.livewatcher

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.CircularProgressIndicator
import top.yukonga.miuix.kmp.basic.PullToRefresh
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.icon.symbol.ContactsCircle
import top.yukonga.miuix.kmp.icon.symbol.More
import top.yukonga.miuix.kmp.icon.symbol.NotificationMuted
import top.yukonga.miuix.kmp.icon.symbol.Refresh
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Tv
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.SymbolWeights

@Composable
internal fun WatchPage(
    station: Station,
    refreshing: Boolean,
    issue: String?,
    onDismissIssue: () -> Unit,
    bottomInset: Dp,
    add: () -> Unit,
    refresh: () -> Unit,
    openRoom: (Long) -> Unit,
    openDetail: (Long) -> Unit,
) {
    val sc = LocalStationColors.current
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }

    val totalCount = station.channels.size
    val liveTotal = station.live.size
    val offlineTotal = totalCount - liveTotal
    val subtitle = when {
        refreshing -> "正在检测…"
        totalCount == 0 -> "关注直播与周表"
        liveTotal == 0 -> "$totalCount 位 UP 主"
        else -> "$totalCount 位 UP 主 · $liveTotal 位直播中"
    }

    val trimmedQuery = query.trim()
    val filtered = if (trimmedQuery.isEmpty()) {
        station.channels
    } else {
        station.channels.filter { ch ->
            ch.room.displayName.contains(trimmedQuery, ignoreCase = true) ||
                (ch.isLiveNow && ch.room.title.contains(trimmedQuery, ignoreCase = true)) ||
                ch.room.uid.toString() == trimmedQuery ||
                ch.room.id.toString() == trimmedQuery
        }
    }
    val online = filtered.filter { it.isLiveNow }
    val others = filtered.filter { !it.isLiveNow }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Live Watcher",
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    color = sc.primaryText,
                    maxLines = 1,
                )
                Text(
                    text = subtitle,
                    fontSize = 13.sp,
                    color = sc.secondaryText,
                    maxLines = 1,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (totalCount > 0) {
                    ToolbarIconButton(
                        symbol = MiuixIcons.Symbol.Search,
                        contentDescription = if (searching) "关闭搜索" else "搜索 UP 主",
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
                if (refreshing) {
                    Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(size = 18.dp, strokeWidth = 2.dp)
                    }
                } else {
                    ToolbarIconButton(
                        symbol = MiuixIcons.Symbol.Refresh,
                        contentDescription = "立即检测",
                        enabled = totalCount > 0,
                        onClick = refresh,
                    )
                }
                ToolbarIconButton(
                    symbol = MiuixIcons.Symbol.Add,
                    contentDescription = "添加 UP 主",
                    tint = sc.accent,
                    onClick = add,
                )
            }
        }

        AnimatedVisibility(visible = searching && totalCount > 0) {
            InlineSearchBar(
                query = query,
                placeholder = "搜索 UP 主、标题或 UID",
                onQueryChange = { query = it },
                onClose = {
                    searching = false
                    query = ""
                },
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }

        if (totalCount > 0) {
            TabRowWithContour(
                tabs = listOf("全部", "未开播 ($offlineTotal)"),
                selectedTabIndex = filterIndex.coerceIn(0, 1),
                onTabSelected = { filterIndex = it },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                colors = TabRowDefaults.tabRowColors(
                    backgroundColor = sc.control,
                    contentColor = sc.secondaryText,
                    selectedBackgroundColor = sc.raised,
                    selectedContentColor = sc.primaryText,
                ),
            )
        }

        PullToRefresh(
            isRefreshing = refreshing,
            onRefresh = refresh,
            modifier = Modifier.weight(1f),
            color = sc.accent,
        ) {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val contentWidth = (maxWidth - 32.dp).coerceAtLeast(0.dp)
                val liveColumns = (contentWidth / 180.dp).toInt().coerceAtLeast(2)
                val tileColumns = (contentWidth / 108.dp).toInt().coerceAtLeast(3)

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomInset),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    if (issue != null) {
                        item(key = "issue") {
                            IssueBanner(text = issue, onDismiss = onDismissIssue)
                        }
                    }

                    when {
                        totalCount == 0 -> {
                            item(key = "empty-channels") {
                                EmptyState(
                                    symbol = MiuixIcons.Symbol.ContactsCircle,
                                    title = "还没有关注的 UP 主",
                                    description = "添加 B 站 UID 或直播间链接，开始接收开播提醒。",
                                    actionLabel = "添加 UP 主",
                                    onAction = add,
                                )
                            }
                        }

                        filtered.isEmpty() -> {
                            item(key = "empty-search") {
                                EmptyState(
                                    symbol = MiuixIcons.Symbol.Search,
                                    title = "没有匹配的 UP 主",
                                    description = "试试其他关键词、UID 或直播间号。",
                                )
                            }
                        }

                        filterIndex == 1 && others.isEmpty() -> {
                            item(key = "empty-offline") {
                                EmptyState(
                                    symbol = MiuixIcons.Symbol.Tv,
                                    title = "全部都在直播中",
                                    description = "你关注的 UP 主当前都已开播。",
                                )
                            }
                        }

                        else -> {
                            if (filterIndex == 0 && online.isNotEmpty()) {
                                item(key = "live-heading") {
                                    SectionHeading(title = "正在直播", count = online.size)
                                }
                                items(
                                    items = online.chunked(liveColumns),
                                    key = { row -> "live-" + row.joinToString("-") { it.room.uid.toString() } },
                                ) { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        row.forEach { ch ->
                                            LiveShowcaseCard(
                                                channel = ch,
                                                openRoom = openRoom,
                                                openDetail = openDetail,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(liveColumns - row.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            if (others.isNotEmpty()) {
                                item(key = "others-heading") {
                                    SectionHeading(
                                        title = when {
                                            filterIndex == 1 -> "未开播"
                                            online.isEmpty() -> "全部关注"
                                            else -> "其他关注"
                                        },
                                        count = others.size,
                                    )
                                }
                                items(
                                    items = others.chunked(tileColumns),
                                    key = { row -> "tile-" + row.joinToString("-") { it.room.uid.toString() } },
                                ) { row ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        row.forEach { ch ->
                                            FollowingTile(
                                                channel = ch,
                                                openDetail = openDetail,
                                                modifier = Modifier.weight(1f),
                                            )
                                        }
                                        repeat(tileColumns - row.size) {
                                            Spacer(Modifier.weight(1f))
                                        }
                                    }
                                }
                            }

                            station.checkedAt?.let { checked ->
                                item(key = "checked") {
                                    val time = DateTimeFormatter.ofPattern("HH:mm:ss")
                                        .withZone(ZoneId.systemDefault())
                                        .format(checked)
                                    Text(
                                        text = "上次检测 $time",
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 6.dp),
                                        fontSize = 12.sp,
                                        color = sc.tertiaryText,
                                        textAlign = TextAlign.Center,
                                        style = TabularDigits,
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

@Composable
private fun LiveShowcaseCard(
    channel: Channel,
    openRoom: (Long) -> Unit,
    openDetail: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sc = LocalStationColors.current
    val room = channel.room
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        LivePreview(
            room = room,
            onClick = { openRoom(room.id) },
            cornerRadius = 11.dp,
            compact = true,
        )
        Text(
            text = room.displayTitle,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(6.dp))
                .clickable(
                    role = Role.Button,
                    onClickLabel = "打开${room.displayName}的直播间",
                    onClick = { openRoom(room.id) },
                ),
            fontSize = 13.5.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = sc.primaryText,
            minLines = 2,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { openDetail(room.uid) }
                    .semantics { contentDescription = "查看${room.displayName}详情" },
            ) {
                ChannelAvatar(room = room, size = 24.dp)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(
                        role = Role.Button,
                        onClickLabel = "打开${room.displayName}的直播间",
                        onClick = { openRoom(room.id) },
                    ),
                verticalArrangement = Arrangement.spacedBy(1.dp),
            ) {
                Text(
                    text = room.displayName,
                    fontSize = 12.sp,
                    color = sc.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                room.liveMeta(includingViewers = false)?.let { meta ->
                    Text(
                        text = meta,
                        fontSize = 11.sp,
                        color = sc.tertiaryText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(sc.control)
                    .clickable(role = Role.Button) { openDetail(room.uid) }
                    .semantics { contentDescription = "管理 ${room.displayName}" },
                contentAlignment = Alignment.Center,
            ) {
                Symbol(
                    symbol = MiuixIcons.Symbol.More,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    weight = SymbolWeights.Medium,
                    tint = sc.secondaryText,
                )
            }
        }
    }
}

@Composable
private fun FollowingTile(
    channel: Channel,
    openDetail: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val sc = LocalStationColors.current
    val room = channel.room
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button) { openDetail(room.uid) }
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        ChannelAvatar(room = room, size = 66.dp)
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                Text(
                    text = room.displayName,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = sc.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!channel.alerts) {
                    Symbol(
                        symbol = MiuixIcons.Symbol.NotificationMuted,
                        contentDescription = "已关闭提醒",
                        modifier = Modifier.size(12.dp),
                        weight = SymbolWeights.Regular,
                        tint = sc.tertiaryText,
                    )
                }
            }
            Text(
                text = channel.tileCaption,
                fontSize = 11.5.sp,
                color = sc.secondaryText,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}
