package com.guzhengsvt.livewatcher

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.window.WindowDialog

@Composable
internal fun TimelinePage(
    timeline: Timeline, offset: Int, bottomInset: Dp, move: (Int) -> Unit, onAdd: () -> Unit,
    onEdit: (Feed) -> Unit, onRefresh: () -> Unit,
) {
    var includeEnded by rememberSaveable(offset) { mutableStateOf(offset != 0) }
    val entries = timeline.entries.filter { includeEnded || !it.ended }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 20.dp, end = 20.dp, bottom = bottomInset),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("订阅周表", onAdd, Modifier.weight(1f), primary = true)
                ActionButton("刷新订阅", onRefresh, Modifier.weight(1f), enabled = timeline.feeds.isNotEmpty())
            }
        }
        item {
            StationCard() {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    ActionButton("上周", { move(offset - 1) }, enabled = offset > -520)
                    Text(timeline.label, Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    ActionButton("下周", { move(offset + 1) }, enabled = offset < 520)
                }
                if (offset != 0) {
                    Spacer(Modifier.height(8.dp))
                    ActionButton("返回本周", { move(0) }, Modifier.align(Alignment.CenterHorizontally))
                }
            }
        }
        if (timeline.entries.any(Event::ended)) {
            item {
                StationCard(padding = PaddingValues(horizontal = 15.dp, vertical = 4.dp)) {
                    SettingToggle("显示已结束的日程", includeEnded, { includeEnded = it })
                }
            }
        }
        if (entries.isEmpty()) {
            item {
                StationCard() {
                    Text(if (timeline.feeds.isEmpty()) "订阅 HTTPS 或 webcal 日历后，直播周表会显示在这里。" else "这周暂无可显示的日程。")
                }
            }
        }
        entries.groupBy(Event::date).forEach { (date, events) ->
            item { SectionTitle(date) }
            items(events) {
                StationCard() {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(it.title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                        Text(listOf(it.time, it.source, if (it.ongoing) "进行中" else if (it.ended) "已结束" else "")
                            .filter(String::isNotBlank).joinToString(" · "), color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 13.sp)
                    }
                }
            }
        }
        if (timeline.feeds.isNotEmpty()) {
            item { SectionTitle("管理订阅") }
            items(timeline.feeds, key = Feed::id) { feed ->
                StationCard(Modifier.clickable(role = Role.Button) { onEdit(feed) }) {
                    Text(feed.name, fontWeight = FontWeight.Bold)
                    Text(if (feed.visible) feed.url else "已从时间线隐藏", color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
internal fun SettingToggle(title: String, checked: Boolean, change: (Boolean) -> Unit, enabled: Boolean = true) {
    Row(Modifier.fillMaxWidth().heightIn(min = 46.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, Modifier.weight(1f), fontSize = 15.sp)
        Switch(checked, change, enabled = enabled)
    }
}

@Composable
internal fun TextEntryDialog(title: String, label: String, initial: String, busy: Boolean, dismiss: () -> Unit, submit: (String) -> Unit) {
    val input = rememberTextFieldState(initial)
    WindowDialog(show = true, cornerRadius = 22.dp, insideMargin = DpSize(20.dp, 18.dp), title = title, onDismissRequest = { if (!busy) dismiss() }) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            TextField(input, Modifier.fillMaxWidth(), label = label, lineLimits = TextFieldLineLimits.SingleLine, enabled = !busy)
            DialogButtons(dismiss, if (busy) "正在处理…" else "添加", enabled = !busy && input.text.isNotBlank()) {
                submit(input.text.toString())
            }
        }
    }
}

@Composable
internal fun ConfirmDialog(title: String, message: String, label: String, busy: Boolean, dismiss: () -> Unit, confirm: () -> Unit) {
    WindowDialog(show = true, cornerRadius = 22.dp, insideMargin = DpSize(20.dp, 18.dp), title = title, summary = message, onDismissRequest = { if (!busy) dismiss() }) {
        DialogButtons(dismiss, if (busy) "正在处理…" else label, enabled = !busy, confirm = confirm)
    }
}

@Composable
private fun DialogButtons(dismiss: () -> Unit, label: String, enabled: Boolean, confirm: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionButton("取消", dismiss, Modifier.weight(1f))
        ActionButton(label, confirm, Modifier.weight(1f), primary = true, enabled = enabled)
    }
}

@Composable
internal fun ChannelDialog(
    channel: Channel, busy: Boolean, dismiss: () -> Unit, onAlert: (Boolean) -> Unit, onRules: () -> Unit,
    onSchedule: () -> Unit, onProfile: () -> Unit, onRemove: () -> Unit,
) {
    var confirming by remember { mutableStateOf(false) }
    if (confirming) {
        ConfirmDialog("取消关注", "取消关注 ${channel.room.displayName}？", "移除",
            busy, { confirming = false }, onRemove)
        return
    }
    WindowDialog(show = true, cornerRadius = 22.dp, insideMargin = DpSize(20.dp, 18.dp), title = channel.room.displayName, onDismissRequest = dismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingToggle("开播提醒", channel.alerts, onAlert, !busy)
            ActionButton("分区规则", onRules, Modifier.fillMaxWidth())
            ActionButton("周表订阅", onSchedule, Modifier.fillMaxWidth())
            ActionButton("哔哩哔哩空间", onProfile, Modifier.fillMaxWidth())
            ActionButton("取消关注", { confirming = true }, Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun RulesDialog(
    areas: List<Area>, rules: CategoryRules, channel: Channel?, busy: Boolean, dismiss: () -> Unit,
    reset: (Long) -> Unit, set: (Int?, Int?, Boolean) -> Unit,
) {
    var expanded by remember { mutableStateOf<Int?>(null) }
    WindowDialog(show = true, cornerRadius = 22.dp, insideMargin = DpSize(20.dp, 18.dp), title = "开播提醒分区", onDismissRequest = dismiss) {
        Column {
            if (channel != null) {
                Text(if (channel.categoryRules == null) "跟随全局规则" else "使用主播单独规则", fontSize = 13.sp)
                if (channel.categoryRules != null) ActionButton("恢复全局规则", { reset(channel.room.uid) }, enabled = !busy)
            }
            Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                SettingToggle("其他分区默认提醒", rules.defaultAllowed, { set(null, null, it) }, !busy)
                if (areas.isEmpty()) Text("正在读取分区…", fontSize = 12.sp)
                for (area in areas) {
                    SettingToggle(area.name, rules.allows(area.id), { set(area.id, null, it) }, !busy)
                    if (area.children.isNotEmpty()) {
                        ActionButton(if (expanded == area.id) "收起二级分区" else "二级分区", {
                            expanded = if (expanded == area.id) null else area.id
                        })
                    }
                    if (expanded == area.id) {
                        Column(Modifier.padding(start = 14.dp)) {
                            for (child in area.children) {
                                SettingToggle(child.name, rules.allows(area.id, child.id), { set(area.id, child.id, it) }, !busy)
                            }
                        }
                    }
                }
            }
            ActionButton("完成", dismiss, Modifier.fillMaxWidth(), primary = true)
        }
    }
}

@Composable
internal fun FeedDialog(
    feed: Feed?, defaultUid: Long?, channels: List<Channel>, busy: Boolean, dismiss: () -> Unit,
    save: (String, Long?) -> Unit, showOnTimeline: (Feed, Boolean) -> Unit, remove: (Feed) -> Unit,
) {
    val input = rememberTextFieldState(feed?.url.orEmpty())
    var uid by rememberSaveable(feed?.id) { mutableStateOf(if (feed == null) defaultUid else feed.uid) }
    var chooseChannel by rememberSaveable { mutableStateOf(false) }
    var confirmRemoval by remember { mutableStateOf(false) }
    if (confirmRemoval && feed != null) {
        ConfirmDialog("取消订阅", "移除这份周表订阅？", "移除", busy, { confirmRemoval = false }) { remove(feed) }
        return
    }
    WindowDialog(show = true, cornerRadius = 22.dp, insideMargin = DpSize(20.dp, 18.dp), title = if (feed == null) "订阅周表" else "管理周表", onDismissRequest = { if (!busy) dismiss() }) {
        Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            TextField(input, Modifier.fillMaxWidth(), label = "HTTPS 或 webcal 链接", lineLimits = TextFieldLineLimits.SingleLine, enabled = !busy)
            val selected = channels.firstOrNull { it.room.uid == uid }?.room?.displayName
            ActionButton(selected?.let { "关联 · $it" } ?: "关联主播", { chooseChannel = !chooseChannel }, Modifier.fillMaxWidth(), enabled = !busy)
            if (chooseChannel) {
                ActionButton("不关联", { uid = null; chooseChannel = false }, Modifier.fillMaxWidth())
                channels.forEach { channel ->
                    ActionButton(channel.room.displayName, { uid = channel.room.uid; chooseChannel = false }, Modifier.fillMaxWidth())
                }
            }
            if (feed != null) {
                SettingToggle("在时间线显示", feed.visible, { showOnTimeline(feed, it) }, !busy)
                ActionButton("取消订阅", { confirmRemoval = true }, Modifier.fillMaxWidth(), enabled = !busy)
            }
            DialogButtons(dismiss, if (busy) "正在处理…" else "保存", enabled = !busy && input.text.isNotBlank()) {
                save(input.text.toString(), uid)
            }
        }
    }
}
