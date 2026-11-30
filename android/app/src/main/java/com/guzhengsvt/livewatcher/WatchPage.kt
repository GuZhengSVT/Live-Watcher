package com.guzhengsvt.livewatcher

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.glassPanel
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassMaterials
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun StationHeader(page: Page, section: SettingsSection?, onBack: () -> Unit) {
    val heading = when (page) {
        Page.Watch -> stringResource(R.string.app_name)
        Page.Timeline -> "时间线"
        Page.Settings -> section?.title ?: "设置"
    }
    Row(
        Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (section == null) {
            Image(painterResource(R.drawable.ic_app), null, Modifier.size(38.dp))
        } else {
            Box(
                Modifier.size(44.dp).clip(RoundedCornerShape(14.dp))
                    .border(1.dp, surfaceOutline(), RoundedCornerShape(14.dp))
                    .clickable(role = Role.Button, onClick = onBack)
                    .semantics { contentDescription = "返回设置" },
                contentAlignment = Alignment.Center,
            ) {
                Chevron(back = true)
            }
        }
        Text(heading, Modifier.weight(1f), fontSize = 25.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
internal fun Chevron(back: Boolean = false) {
    val ink = MiuixTheme.colorScheme.onBackgroundVariant
    Canvas(Modifier.size(16.dp)) {
        val startX = size.width * if (back) .63f else .37f
        val tipX = size.width - startX
        val tip = Offset(tipX, center.y)
        drawLine(ink, Offset(startX, size.height * .24f), tip, 1.6.dp.toPx(), StrokeCap.Round)
        drawLine(ink, tip, Offset(startX, size.height * .76f), 1.6.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
private fun surfaceOutline() = MiuixTheme.colorScheme.outline

@Composable
internal fun StationCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 15.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = MiuixTheme.colorScheme
    val radius = 18.dp
    Card(
        modifier.fillMaxWidth().squircleBorder(1.dp, surfaceOutline(), radius),
        cornerRadius = radius,
        insideMargin = padding,
        colors = CardDefaults.defaultColors(color = colors.surface, contentColor = colors.onSurface),
        content = content,
    )
}

@Composable
internal fun StationNavigation(page: Page, change: (Page) -> Unit, backdrop: Backdrop, style: MaterialStyle, dark: Boolean) {
    val colors = MiuixTheme.colorScheme
    val shape = RoundedCornerShape(25.dp)
    val material = when (style) {
        MaterialStyle.Solid -> Modifier.background(colors.surface, shape)
        MaterialStyle.Frosted -> Modifier.textureBlur(backdrop, shape, blurRadius = 26f)
            .background(colors.surface.copy(alpha = .76f), shape)
        MaterialStyle.Glass -> Modifier.glassPanel(
            backdrop = backdrop, shape = GlassShape(25.dp), style = GlassDefaults.style(dark),
            material = GlassMaterials.puredThinGlass(dark),
            fallback = Modifier.background(colors.surface, shape),
        ).background(colors.surface.copy(alpha = .64f), shape)
    }
    Row(
        Modifier.padding(horizontal = 16.dp, vertical = 8.dp).widthIn(max = 460.dp).fillMaxWidth()
            .then(material).border(1.dp, surfaceOutline(), shape).padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Page.entries.forEach { tab ->
            val selected = page == tab
            val ink = if (selected) colors.primary else colors.onBackgroundVariant
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(20.dp))
                    .background(if (selected) colors.primary.copy(alpha = .13f) else Color.Transparent)
                    .selectable(selected, role = Role.Tab, onClick = { change(tab) }).padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                TabIcon(tab, ink)
                Text(tab.label, fontSize = 11.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal, color = ink)
            }
        }
    }
}

@Composable
private fun TabIcon(page: Page, ink: Color) {
    Canvas(Modifier.size(19.dp)) {
        val s = size.width / 20
        val stroke = 1.6f * s
        when (page) {
            Page.Watch -> {
                drawCircle(ink, 2.25f * s)
                for (radius in listOf(5f, 8.5f)) {
                    val edge = (10 - radius) * s
                    for (angle in listOf(-49f, 131f)) {
                        drawArc(ink, angle, 98f, false, Offset(edge, edge),
                            androidx.compose.ui.geometry.Size(2 * radius * s, 2 * radius * s), style = Stroke(stroke, cap = StrokeCap.Round))
                    }
                }
            }
            Page.Timeline -> {
                drawCircle(ink, 7.4f * s, style = Stroke(stroke))
                drawLine(ink, center, Offset(10 * s, 5.5f * s), stroke, StrokeCap.Round)
                drawLine(ink, center, Offset(13.6f * s, 11.5f * s), stroke, StrokeCap.Round)
            }
            Page.Settings -> {
                for (y in listOf(4.5f, 10f, 15.5f)) {
                    val knob = if (y == 10f) 6f else 13.4f
                    drawLine(ink, Offset(2.5f * s, y * s), Offset((knob - 2) * s, y * s), stroke, StrokeCap.Round)
                    drawLine(ink, Offset((knob + 2) * s, y * s), Offset(17.5f * s, y * s), stroke, StrokeCap.Round)
                    drawCircle(ink, 1.7f * s, Offset(knob * s, y * s), style = Stroke(stroke))
                }
            }
        }
    }
}

@Composable
internal fun WatchPage(
    station: Station, refreshing: Boolean, issue: String?, bottomInset: Dp, add: () -> Unit, refresh: () -> Unit,
    open: (Long) -> Unit, options: (Long) -> Unit,
) {
    val online = station.live
    val others = station.channels.filter { !it.room.isLive || it.unavailable }
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 5.dp, bottom = bottomInset),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton("添加 UP 主", add, Modifier.weight(1f), primary = true)
                ActionButton(if (refreshing) "检测中…" else "立即检测", refresh, Modifier.weight(1f),
                    enabled = !refreshing && station.channels.isNotEmpty())
            }
        }
        issue?.let {
            item(span = { GridItemSpan(maxLineSpan) }) { Text(it, color = MiuixTheme.colorScheme.error, fontSize = 13.sp) }
        }
        if (online.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { QuietCard(station.channels.isEmpty()) }
        } else {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("正在直播", "${online.size} 位") }
            items(online, key = { it.room.uid }) { LiveCard(it.room, open, options) }
        }
        if (others.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) { SectionTitle("其他关注", "${others.size} 位") }
            items(others, key = { it.room.uid }, span = { GridItemSpan(maxLineSpan) }) { ChannelCard(it, open, options) }
        }
        station.checkedAt?.let { checked ->
            item(span = { GridItemSpan(maxLineSpan) }) {
                val time = DateTimeFormatter.ofPattern("HH:mm").withZone(ZoneId.systemDefault()).format(checked)
                Text("上次检测 $time", color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun QuietCard(empty: Boolean) {
    val accent = MiuixTheme.colorScheme.primary
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().heightIn(min = 148.dp).border(1.dp, surfaceOutline(), shape).clip(shape).background(
        Brush.linearGradient(listOf(MiuixTheme.colorScheme.surface, accent.copy(alpha = .21f))),
    )) {
        Canvas(Modifier.matchParentSize()) {
            val anchor = Offset(size.width * .86f, size.height * .54f)
            val unit = size.minDimension / 10
            for (ring in 2..6) {
                drawCircle(accent.copy(alpha = .14f), ring * unit, anchor, style = Stroke(1.2.dp.toPx()))
            }
            drawCircle(accent.copy(alpha = .35f), 7.dp.toPx(), anchor)
        }
        Column(Modifier.padding(horizontal = 20.dp, vertical = 28.dp).widthIn(max = 215.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (empty) "关注你的主播" else "暂无直播", fontSize = 23.sp, fontWeight = FontWeight.Bold)
            Text(
                if (empty) "用 B 站 UID 或直播间链接添加关注，开播时即可直达直播间。"
                else "关注的主播开播后会出现在这里。",
                color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 14.sp,
            )
        }
    }
}

@Composable
private fun LiveCard(room: Room, open: (Long) -> Unit, options: (Long) -> Unit) {
    val colors = MiuixTheme.colorScheme
    val artwork = room.keyframe ?: room.cover
    StationCard(
        modifier = Modifier.clickable(
            role = Role.Button, onClickLabel = "打开${room.displayName}的直播间", onClick = { open(room.id) },
        ),
        padding = PaddingValues(0.dp),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(colors.primary.copy(alpha = .10f))) {
            if (artwork != null) {
                AsyncImage(artwork.replaceFirst("http://", "https://"), null,
                    Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { RoomAvatar(room, 40.dp) }
            }
            Box(
                Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(9.dp))
                    .background(Color.Black.copy(alpha = .72f)).padding(horizontal = 7.dp, vertical = 4.dp),
            ) {
                Text(room.audience, fontSize = 10.sp, color = Color.White, maxLines = 1)
            }
        }
        Column(
            Modifier.fillMaxWidth().padding(start = 11.dp, end = 11.dp, top = 9.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(room.displayTitle, fontSize = 14.sp, lineHeight = 19.sp, minLines = 2, maxLines = 2,
                overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
            Text(room.subcategory.ifBlank { room.category }.ifBlank { "直播中" }, color = colors.onBackgroundVariant,
                fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 11.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            RoomAvatar(room, 22.dp)
            Text(room.displayName, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            RoomOptions(room, options)
        }
    }
}

@Composable
private fun ChannelCard(channel: Channel, open: (Long) -> Unit, options: (Long) -> Unit) {
    val room = channel.room
    val subtitle = when {
        channel.unavailable -> "状态暂不可用"
        room.status == 2 -> "轮播中"
        else -> room.signature?.takeIf { it.isNotBlank() } ?: "未开播"
    }
    StationCard(padding = PaddingValues(start = 13.dp, end = 5.dp, top = 8.dp, bottom = 8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.weight(1f).clickable(
                    role = Role.Button, onClickLabel = "打开哔哩哔哩直播间", onClick = { open(room.id) },
                ).padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RoomAvatar(room, 36.dp)
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(room.displayName, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                    Text(subtitle, color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            RoomOptions(room, options)
        }
    }
}

@Composable
private fun RoomAvatar(room: Room, size: Dp) {
    val accent = MiuixTheme.colorScheme.primary
    Box(Modifier.size(size).clip(CircleShape).background(accent.copy(alpha = .13f)), contentAlignment = Alignment.Center) {
        Text(room.displayName.take(1), color = accent, fontSize = if (size <= 22.dp) 10.sp else 14.sp, fontWeight = FontWeight.Bold)
        room.face?.let {
            AsyncImage(it.replaceFirst("http://", "https://"), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun RoomOptions(room: Room, open: (Long) -> Unit) {
    val ink = MiuixTheme.colorScheme.onBackgroundVariant
    Box(
        Modifier.size(44.dp).clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Button) { open(room.uid) }
            .semantics { contentDescription = "管理 ${room.displayName}" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(16.dp)) {
            listOf(.23f, .5f, .77f).forEach { x -> drawCircle(ink, 1.2.dp.toPx(), Offset(size.width * x, center.y)) }
        }
    }
}

@Composable
internal fun SectionTitle(title: String, detail: String? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
        detail?.let { Text(it, color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 12.sp) }
    }
}

@Composable
internal fun ActionButton(
    title: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = false, enabled: Boolean = true,
) {
    val scheme = MiuixTheme.colorScheme
    TextButton(title, onClick, modifier, enabled = enabled, minWidth = 0.dp, minHeight = 44.dp, cornerRadius = 13.dp,
        insideMargin = PaddingValues(horizontal = 13.dp, vertical = 8.dp),
        colors = if (primary) ButtonDefaults.textButtonColors(color = scheme.primary, textColor = scheme.onPrimary)
        else ButtonDefaults.textButtonColors(color = scheme.primary.copy(alpha = .10f), textColor = scheme.primary))
}
