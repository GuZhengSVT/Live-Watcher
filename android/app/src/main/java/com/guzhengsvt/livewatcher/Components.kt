package com.guzhengsvt.livewatcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.HorizontalDivider
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.textureBlur
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Close1
import top.yukonga.miuix.kmp.icon.symbol.Contacts
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Schedule
import top.yukonga.miuix.kmp.icon.symbol.Search
import top.yukonga.miuix.kmp.icon.symbol.Settings
import top.yukonga.miuix.kmp.icon.symbol.Tv
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol
import top.yukonga.miuix.kmp.symbol.toImageVector

internal val TabularDigits = TextStyle(fontFeatureSettings = "tnum")

@Composable
internal fun GroupedCard(
    modifier: Modifier = Modifier,
    padding: PaddingValues = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val sc = LocalStationColors.current
    val radius = 16.dp
    Card(
        modifier = modifier
            .fillMaxWidth()
            .squircleBorder(0.5.dp, sc.hairline, radius),
        cornerRadius = radius,
        insideMargin = padding,
        colors = CardDefaults.defaultColors(color = sc.raised, contentColor = sc.primaryText),
        content = content,
    )
}

@Composable
internal fun GroupedDivider(startPadding: Dp = 0.dp) {
    val sc = LocalStationColors.current
    HorizontalDivider(
        modifier = Modifier.padding(start = startPadding),
        thickness = 0.5.dp,
        color = sc.divider,
    )
}

@Composable
internal fun SectionHeading(
    title: String,
    count: Int? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val sc = LocalStationColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = title,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
            color = sc.primaryText,
        )
        if (count != null) {
            Text(
                text = count.toString(),
                fontSize = 15.sp,
                color = sc.tertiaryText,
                style = TabularDigits,
            )
        }
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}

@Composable
internal fun ChannelAvatar(
    room: Room,
    size: Dp,
    liveRing: Boolean = false,
) {
    val sc = LocalStationColors.current
    val ringWidth = (size.value * 0.03f).coerceAtLeast(1.75f).dp
    val ringGap = if (liveRing) (size.value * 0.045f).coerceAtLeast(2.25f).dp + ringWidth else 0.dp
    val fallbackBrush = Brush.verticalGradient(listOf(Color(0xFFB8B8BC), Color(0xFF8C8C90)))
    Box(
        modifier = Modifier
            .then(
                if (liveRing) {
                    Modifier
                        .border(ringWidth, sc.live, CircleShape)
                        .padding(ringGap)
                } else {
                    Modifier
                }
            )
            .size(size)
            .clip(CircleShape)
            .background(fallbackBrush),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = room.displayName.take(1),
            color = Color.White,
            fontSize = (size.value * 0.42f).sp,
            fontWeight = FontWeight.SemiBold,
        )
        room.face?.takeIf { it.isNotBlank() }?.let { face ->
            AsyncImage(
                model = face.replaceFirst("http://", "https://"),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        Box(
            Modifier
                .fillMaxSize()
                .border(0.5.dp, sc.hairline, CircleShape)
        )
    }
}

@Composable
internal fun LiveBadge(
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    val sc = LocalStationColors.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(if (compact) 4.dp else 5.dp))
            .background(sc.live)
            .padding(
                horizontal = if (compact) 5.dp else 6.dp,
                vertical = if (compact) 1.5.dp else 2.dp,
            ),
    ) {
        Text(
            text = "直播",
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color.White,
        )
    }
}

@Composable
internal fun OverlayChip(
    text: String,
    symbol: VariableSymbol? = null,
    modifier: Modifier = Modifier,
    compact: Boolean = false,
) {
    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.62f))
            .padding(
                horizontal = if (compact) 6.dp else 8.dp,
                vertical = if (compact) 2.dp else 3.dp,
            ),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp),
    ) {
        if (symbol != null) {
            Symbol(
                symbol = symbol,
                contentDescription = null,
                modifier = Modifier.size(if (compact) 11.dp else 12.dp),
                weight = SymbolWeights.Medium,
                tint = Color.White,
            )
        }
        Text(
            text = text,
            fontSize = if (compact) 10.sp else 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White,
            maxLines = 1,
            style = TabularDigits,
        )
    }
}

@Composable
internal fun LivePreview(
    room: Room,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    compact: Boolean = false,
) {
    val sc = LocalStationColors.current
    val shape = RoundedCornerShape(cornerRadius)
    val overlayPadding = if (compact) 6.dp else 10.dp
    val keyframe = room.keyframe?.takeIf { it.isNotBlank() }
    val cover = room.cover?.takeIf { it.isNotBlank() }
    val artwork = keyframe ?: cover
    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(sc.control)
            .clickable(
                role = Role.Button,
                onClickLabel = "打开${room.displayName}的直播间",
                onClick = onClick,
            ),
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Symbol(
                symbol = MiuixIcons.Symbol.Tv,
                contentDescription = null,
                modifier = Modifier.size(if (compact) 24.dp else 32.dp),
                weight = SymbolWeights.Light,
                tint = sc.tertiaryText,
            )
        }
        if (artwork != null) {
            AsyncImage(
                model = artwork.replaceFirst("http://", "https://"),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        }
        LiveBadge(
            modifier = Modifier.align(Alignment.TopStart).padding(overlayPadding),
            compact = compact,
        )
        if (keyframe == null && cover != null) {
            OverlayChip(
                text = "封面 · 非实时",
                modifier = Modifier.align(Alignment.BottomStart).padding(overlayPadding),
                compact = compact,
            )
        }
        OverlayChip(
            text = room.audienceCount,
            symbol = MiuixIcons.Symbol.Contacts,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(overlayPadding)
                .semantics { contentDescription = room.audience },
            compact = compact,
        )
        Box(Modifier.fillMaxSize().border(0.5.dp, sc.hairline, shape))
    }
}

@Composable
internal fun IssueBanner(text: String, onDismiss: () -> Unit) {
    val sc = LocalStationColors.current
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(sc.warning.copy(alpha = 0.12f))
            .border(0.5.dp, sc.warning.copy(alpha = 0.28f), shape)
            .padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Symbol(
            symbol = MiuixIcons.Symbol.Error1,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            weight = SymbolWeights.Medium,
            tint = sc.warning,
        )
        SelectionContainer(Modifier.weight(1f)) {
            Text(
                text = text,
                fontSize = 13.sp,
                color = sc.primaryText,
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button, onClick = onDismiss)
                .semantics { contentDescription = "关闭提示" },
            contentAlignment = Alignment.Center,
        ) {
            Symbol(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                weight = SymbolWeights.Medium,
                tint = sc.secondaryText,
            )
        }
    }
}

@Composable
internal fun EmptyState(
    symbol: VariableSymbol,
    title: String,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val sc = LocalStationColors.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Box(
            modifier = Modifier
                .size(56.dp)
                .clip(CircleShape)
                .background(sc.control),
            contentAlignment = Alignment.Center,
        ) {
            Symbol(
                symbol = symbol,
                contentDescription = null,
                modifier = Modifier.size(26.dp),
                weight = SymbolWeights.Regular,
                tint = sc.secondaryText,
            )
        }
        Text(
            text = title,
            fontSize = 18.sp,
            fontWeight = FontWeight.SemiBold,
            color = sc.primaryText,
            textAlign = TextAlign.Center,
        )
        Text(
            text = description,
            fontSize = 14.sp,
            color = sc.secondaryText,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 280.dp),
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.size(4.dp))
            ActionPillButton(
                text = actionLabel,
                onClick = onAction,
                primary = true,
            )
        }
    }
}

@Composable
internal fun ToolbarIconButton(
    symbol: VariableSymbol,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color? = null,
    badgeDot: Boolean = false,
) {
    val sc = LocalStationColors.current
    val resolvedTint = (tint ?: sc.primaryText).let { if (enabled) it else sc.tertiaryText }
    Box(
        modifier = modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        Symbol(
            symbol = symbol,
            contentDescription = null,
            modifier = Modifier.size(21.dp),
            weight = SymbolWeights.Medium,
            tint = resolvedTint,
        )
        if (badgeDot) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = (-7).dp, y = 7.dp)
                    .size(7.dp)
                    .clip(CircleShape)
                    .background(sc.accent),
            )
        }
    }
}

@Composable
internal fun ActionPillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    destructive: Boolean = false,
    symbol: VariableSymbol? = null,
    enabled: Boolean = true,
) {
    val sc = LocalStationColors.current
    val container = when {
        primary -> sc.accent
        destructive -> sc.destructive.copy(alpha = 0.12f)
        else -> sc.control
    }
    val content = when {
        primary -> sc.onAccent
        destructive -> sc.destructive
        else -> sc.primaryText
    }
    val disabledContainer = sc.control.copy(alpha = 0.6f)
    val disabledContent = sc.tertiaryText
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        cornerRadius = 12.dp,
        minWidth = 0.dp,
        minHeight = 42.dp,
        colors = ButtonDefaults.buttonColors(
            color = container,
            disabledColor = disabledContainer,
            contentColor = content,
            disabledContentColor = disabledContent,
        ),
        insideMargin = PaddingValues(horizontal = 14.dp, vertical = 9.dp),
    ) {
        val labelColor = if (enabled) content else disabledContent
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (symbol != null) {
                Symbol(
                    symbol = symbol,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    weight = SymbolWeights.Medium,
                    tint = labelColor,
                )
            }
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = labelColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun InlineSearchBar(
    query: String,
    placeholder: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val sc = LocalStationColors.current
    val keyboard = LocalSoftwareKeyboardController.current
    val state = rememberTextFieldState(query)
    LaunchedEffect(query) {
        if (state.text.toString() != query) {
            state.setTextAndPlaceCursorAtEnd(query)
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.text.toString() }.collect {
            if (it != query) onQueryChange(it)
        }
    }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 40.dp)
            .clip(shape)
            .background(sc.control)
            .border(0.5.dp, sc.hairline, shape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Symbol(
            symbol = MiuixIcons.Symbol.Search,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            weight = SymbolWeights.Regular,
            tint = sc.secondaryText,
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (state.text.isEmpty()) {
                Text(
                    text = placeholder,
                    fontSize = 14.sp,
                    color = sc.tertiaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            BasicTextField(
                state = state,
                modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine,
                textStyle = TextStyle(color = sc.primaryText, fontSize = 14.sp),
                cursorBrush = SolidColor(sc.accent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                onKeyboardAction = { keyboard?.hide() },
            )
        }
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .clickable(role = Role.Button) {
                    if (state.text.isNotEmpty()) {
                        state.setTextAndPlaceCursorAtEnd("")
                        onQueryChange("")
                    } else {
                        onClose()
                    }
                }
                .semantics { contentDescription = if (state.text.isNotEmpty()) "清空搜索" else "关闭搜索" },
            contentAlignment = Alignment.Center,
        ) {
            Symbol(
                symbol = MiuixIcons.Symbol.Close1,
                contentDescription = null,
                modifier = Modifier.size(14.dp),
                weight = SymbolWeights.Medium,
                tint = sc.secondaryText,
            )
        }
    }
}

@Composable
internal fun StationNavigation(
    page: Page,
    liveCount: Int,
    change: (Page) -> Unit,
    backdrop: Backdrop,
    style: MaterialStyle,
    dark: Boolean,
) {
    val sc = LocalStationColors.current
    if (style == MaterialStyle.Glass) {
        val tvIcon = remember { MiuixIcons.Symbol.Tv.toImageVector(weight = SymbolWeights.Medium, defaultSize = 24.dp) }
        val scheduleIcon = remember { MiuixIcons.Symbol.Schedule.toImageVector(weight = SymbolWeights.Medium, defaultSize = 24.dp) }
        val settingsIcon = remember { MiuixIcons.Symbol.Settings.toImageVector(weight = SymbolWeights.Medium, defaultSize = 24.dp) }
        val items = listOf(
            GlassNavigationItem(
                icon = tvIcon,
                label = Page.Watch.label,
                badge = if (liveCount > 0) {
                    { Box(Modifier.size(7.dp).clip(CircleShape).background(sc.live)) }
                } else {
                    null
                },
            ),
            GlassNavigationItem(icon = scheduleIcon, label = Page.Timeline.label),
            GlassNavigationItem(icon = settingsIcon, label = Page.Settings.label),
        )
        GlassNavigationBar(
            items = items,
            selectedIndex = Page.entries.indexOf(page).coerceIn(0, Page.entries.lastIndex),
            onSelect = { change(Page.entries[it]) },
            backdrop = backdrop,
            modifier = Modifier
                .padding(horizontal = 18.dp, vertical = 8.dp)
                .widthIn(max = 440.dp),
            defaultWindowInsetsPadding = false,
            style = GlassDefaults.style(dark),
            selectedColor = sc.accent,
            unselectedColor = sc.secondaryText,
        )
        return
    }

    val shape = CircleShape
    val material = when (style) {
        MaterialStyle.Solid -> Modifier.background(sc.raised, shape)
        MaterialStyle.Frosted -> Modifier
            .textureBlur(backdrop, shape, blurRadius = 26f)
            .background(sc.raised.copy(alpha = 0.78f), shape)
        MaterialStyle.Glass -> Modifier
    }
    Row(
        modifier = Modifier
            .padding(horizontal = 18.dp, vertical = 8.dp)
            .widthIn(max = 440.dp)
            .fillMaxWidth()
            .then(material)
            .border(0.5.dp, sc.hairline, shape)
            .padding(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Page.entries.forEach { tab ->
            val selected = page == tab
            val ink = if (selected) sc.accent else sc.secondaryText
            val symbol = when (tab) {
                Page.Watch -> MiuixIcons.Symbol.Tv
                Page.Timeline -> MiuixIcons.Symbol.Schedule
                Page.Settings -> MiuixIcons.Symbol.Settings
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(if (selected) sc.accent.copy(alpha = 0.13f) else Color.Transparent)
                    .selectable(selected = selected, role = Role.Tab, onClick = { change(tab) })
                    .padding(vertical = 7.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Box {
                    Symbol(
                        symbol = symbol,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp),
                        weight = if (selected) SymbolWeights.Demibold else SymbolWeights.Regular,
                        tint = ink,
                    )
                    if (tab == Page.Watch && liveCount > 0) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .offset(x = 3.dp, y = (-1).dp)
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(sc.live),
                        )
                    }
                }
                Text(
                    text = tab.label,
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = ink,
                )
            }
        }
    }
}

@Composable
internal fun SettingToggleRow(
    title: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    subtitle: String? = null,
    enabled: Boolean = true,
) {
    val sc = LocalStationColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .alpha(if (enabled) 1f else 0.55f),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                fontSize = 15.sp,
                color = sc.primaryText,
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    fontSize = 12.sp,
                    color = sc.secondaryText,
                )
            }
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            enabled = enabled,
        )
    }
}
