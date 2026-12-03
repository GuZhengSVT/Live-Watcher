package com.guzhengsvt.livewatcher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Delete
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Schedule
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.SymbolWeights

@Composable
internal fun ChannelDetailPage(
    channel: Channel,
    globalAlerts: Boolean,
    upcoming: ChannelUpcoming,
    busy: Boolean,
    bottomInset: Dp,
    onBack: () -> Unit,
    onOpenRoom: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenSchedule: () -> Unit,
    onToggleAlerts: (Boolean) -> Unit,
    onOpenRules: () -> Unit,
    onRemove: () -> Unit,
) {
    val sc = LocalStationColors.current
    val room = channel.room
    var confirmingRemove by remember { mutableStateOf(false) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 8.dp, end = 18.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ToolbarIconButton(
                symbol = MiuixIcons.Symbol.Back,
                contentDescription = "返回关注列表",
                onClick = onBack,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(
                    text = room.displayName,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    color = sc.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (channel.isLiveNow) "直播中" else channel.statusText,
                    fontSize = 12.sp,
                    color = sc.secondaryText,
                    maxLines = 1,
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 10.dp, bottom = bottomInset),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                ChannelAvatar(room = room, size = 84.dp, liveRing = channel.isLiveNow)
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (channel.isLiveNow) {
                        LiveBadge()
                    } else {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(sc.control)
                                .padding(horizontal = 9.dp, vertical = 3.dp),
                        ) {
                            Text(
                                text = channel.statusText,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = sc.secondaryText,
                            )
                        }
                    }
                    Text(
                        text = room.displayName,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        color = sc.primaryText,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    channel.cleanSignature?.let { signature ->
                        Text(
                            text = signature,
                            fontSize = 13.sp,
                            color = sc.secondaryText,
                            maxLines = 4,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionPillButton(
                    text = if (channel.isLiveNow) "观看直播" else "打开直播间",
                    onClick = onOpenRoom,
                    modifier = Modifier.weight(1.35f),
                    primary = true,
                    symbol = MiuixIcons.Symbol.Play,
                )
                ActionPillButton(
                    text = "空间",
                    onClick = onOpenProfile,
                    modifier = Modifier.weight(0.95f),
                    symbol = MiuixIcons.Symbol.Contacts,
                )
                ActionPillButton(
                    text = "周表",
                    onClick = onOpenSchedule,
                    modifier = Modifier.weight(0.95f),
                    symbol = MiuixIcons.Symbol.Schedule,
                )
            }

            if (channel.isLiveNow) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallTitle(
                        text = "正在直播",
                        textColor = sc.secondaryText,
                        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    )
                    LivePreview(
                        room = room,
                        onClick = onOpenRoom,
                        cornerRadius = 14.dp,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = room.displayTitle,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = sc.primaryText,
                        )
                        room.liveMeta(includingViewers = true)?.let { meta ->
                            Text(
                                text = meta,
                                fontSize = 13.sp,
                                color = sc.secondaryText,
                            )
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SmallTitle(
                    text = "开播提醒",
                    textColor = sc.secondaryText,
                    insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                )
                GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                    SettingToggleRow(
                        title = "此 UP 主的开播提醒",
                        checked = channel.alerts,
                        onCheckedChange = onToggleAlerts,
                        subtitle = if (globalAlerts) "开播时发送系统通知。" else "全局开播通知已关闭，此处设置会保留。",
                        enabled = !busy,
                    )
                    GroupedDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable(role = Role.Button, onClick = onOpenRules)
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "分区规则",
                                fontSize = 15.sp,
                                color = sc.primaryText,
                            )
                            Text(
                                text = if (channel.categoryRules == null) "跟随全局设置" else "使用自定义分区",
                                fontSize = 12.sp,
                                color = sc.secondaryText,
                            )
                        }
                        Symbol(
                            symbol = MiuixIcons.Symbol.ChevronForward,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            weight = SymbolWeights.Medium,
                            tint = sc.tertiaryText,
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SmallTitle(
                        text = "近期日程",
                        modifier = Modifier.weight(1f),
                        textColor = sc.secondaryText,
                        insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
                    )
                    if (upcoming.hasFeeds) {
                        Text(
                            text = "查看周表",
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable(role = Role.Button, onClick = onOpenSchedule)
                                .padding(horizontal = 8.dp, vertical = 4.dp),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = sc.accent,
                        )
                    }
                }
                GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
                    when {
                        !upcoming.hasFeeds -> {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Symbol(
                                    symbol = MiuixIcons.Symbol.Schedule,
                                    contentDescription = null,
                                    modifier = Modifier.size(24.dp),
                                    weight = SymbolWeights.Regular,
                                    tint = sc.accent,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = "尚未关联周表",
                                        fontSize = 15.sp,
                                        color = sc.primaryText,
                                    )
                                    Text(
                                        text = "导入 ICS 订阅后，近期日程会显示在这里。",
                                        fontSize = 12.sp,
                                        color = sc.secondaryText,
                                    )
                                }
                                ActionPillButton(
                                    text = "导入",
                                    onClick = onOpenSchedule,
                                )
                            }
                        }

                        upcoming.entries.isEmpty() -> {
                            Text(
                                text = "未来两周暂无日程",
                                fontSize = 14.sp,
                                color = sc.secondaryText,
                            )
                        }

                        else -> {
                            upcoming.entries.forEachIndexed { index, entry ->
                                if (index > 0) {
                                    GroupedDivider(startPadding = 0.dp)
                                }
                                UpcomingScheduleRow(
                                    entry = entry,
                                    modifier = Modifier.padding(vertical = 7.dp),
                                )
                            }
                        }
                    }
                }
            }

            GroupedCard(padding = PaddingValues(0.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                        .clickable(enabled = !busy, role = Role.Button) { confirmingRemove = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Symbol(
                        symbol = MiuixIcons.Symbol.Delete,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        weight = SymbolWeights.Medium,
                        tint = sc.destructive,
                    )
                    Text(
                        text = "移除关注",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = sc.destructive,
                    )
                }
            }

            SelectionContainer {
                Text(
                    text = detailFootnote(channel),
                    modifier = Modifier.padding(horizontal = 4.dp),
                    fontSize = 12.sp,
                    color = sc.tertiaryText,
                    style = TabularDigits,
                )
            }
        }
    }

    if (confirmingRemove) {
        ConfirmDialog(
            title = "移除「${room.displayName}」？",
            message = "移除后将停止检测该直播间，也不会再收到开播提醒。",
            label = "移除",
            busy = busy,
            destructive = true,
            dismiss = { confirmingRemove = false },
            confirm = {
                confirmingRemove = false
                onRemove()
            },
        )
    }
}

@Composable
private fun UpcomingScheduleRow(entry: Event, modifier: Modifier = Modifier) {
    val sc = LocalStationColors.current
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = formatUpcomingDate(entry),
            modifier = Modifier.width(88.dp),
            fontSize = 13.sp,
            color = sc.secondaryText,
            style = TabularDigits,
            maxLines = 1,
        )
        Text(
            text = entry.time,
            modifier = Modifier.width(44.dp),
            fontSize = 13.sp,
            color = sc.secondaryText,
            style = TabularDigits,
            maxLines = 1,
        )
        Text(
            text = entry.title,
            modifier = Modifier.weight(1f),
            fontSize = 14.sp,
            color = sc.primaryText,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        if (entry.ongoing) {
            Text(
                text = "进行中",
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                color = sc.accent,
            )
        }
    }
}

private fun formatUpcomingDate(entry: Event): String {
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
