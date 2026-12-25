package com.guzhengsvt.livewatcher

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.guzhengsvt.livewatcher.links.BiliClients
import com.guzhengsvt.livewatcher.sync.DavAccount
import com.guzhengsvt.livewatcher.sync.DavAction
import com.guzhengsvt.livewatcher.sync.DavState
import kotlin.math.roundToInt
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.TabRowDefaults
import top.yukonga.miuix.kmp.basic.TabRowWithContour
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Back
import top.yukonga.miuix.kmp.icon.symbol.Backup
import top.yukonga.miuix.kmp.icon.symbol.ChevronForward
import top.yukonga.miuix.kmp.icon.symbol.CloudFill
import top.yukonga.miuix.kmp.icon.symbol.Error1
import top.yukonga.miuix.kmp.icon.symbol.Info
import top.yukonga.miuix.kmp.icon.symbol.Notifications
import top.yukonga.miuix.kmp.icon.symbol.Ok
import top.yukonga.miuix.kmp.icon.symbol.Play
import top.yukonga.miuix.kmp.icon.symbol.Theme
import top.yukonga.miuix.kmp.icon.symbol.Tune
import top.yukonga.miuix.kmp.icon.symbol.Widget
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.symbol.SymbolWeights
import top.yukonga.miuix.kmp.symbol.VariableSymbol

internal enum class SettingsSection(val title: String) {
    Appearance("外观"),
    Widgets("桌面小部件"),
    BiliClient(BiliClients.TITLE),
    Detection("检测与提醒"),
    Configuration("导入导出"),
    WebDav("WebDAV 同步"),
    About("关于"),
}

internal enum class BackupScope(val key: String, val title: String) {
    Followed("followed", "关注的主播"),
    ChannelReminders("channelReminders", "主播单独提醒"),
    Detection("detection", "全局检测与提醒"),
    Appearance("appearance", "软件外观"),
    Schedules("schedules", "周表订阅与时间线显示");

    companion object {
        fun fromKey(key: String): BackupScope? = entries.firstOrNull { it.key == key }
    }
}

internal data class ImportDraft(
    val filename: String,
    val rawJson: String,
    val availableScopes: List<BackupScope>,
)

@Composable
internal fun SettingsPage(
    section: SettingsSection?,
    select: (SettingsSection?) -> Unit,
    bottomInset: Dp,
    preferences: Preferences,
    style: MaterialStyle,
    setStyle: (MaterialStyle) -> Unit,
    save: (JsonObject) -> Unit,
    onAlerts: (Boolean) -> Unit,
    onRules: () -> Unit,
    onRequestPermission: () -> Unit,
    importDraft: ImportDraft?,
    configStatus: String?,
    configError: String?,
    davState: DavState,
    onWebDav: (DavAction, DavAccount, String) -> Unit,
    busy: Boolean,
    onExport: (List<String>) -> Unit,
    onPickImportFile: () -> Unit,
    onConfirmImport: (String, List<String>) -> Unit,
    onCancelImport: () -> Unit,
    onClearConfigFeedback: () -> Unit,
) {
    val sc = LocalStationColors.current
    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = if (section == null) 18.dp else 8.dp, end = 18.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (section != null) {
                ToolbarIconButton(
                    symbol = MiuixIcons.Symbol.Back,
                    contentDescription = "返回设置",
                    onClick = { select(null) },
                )
            }
            Text(
                text = section?.title ?: "设置",
                fontSize = if (section == null) 25.sp else 20.sp,
                fontWeight = FontWeight.Bold,
                color = sc.primaryText,
            )
        }

        key(section) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(start = 18.dp, end = 18.dp, top = 6.dp, bottom = bottomInset),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (section) {
                    null -> SettingsRoot(
                        preferences = preferences,
                        onSelect = { select(it) },
                        onOpenRules = onRules,
                    )

                    SettingsSection.Appearance -> AppearanceSettings(
                        appearance = preferences.appearance,
                        style = style,
                        setStyle = setStyle,
                    ) { value ->
                        save(command("appearance", "value" to wire.encodeToJsonElement(Appearance.serializer(), value)))
                    }

                    SettingsSection.Widgets -> WidgetSettings()
                    SettingsSection.BiliClient -> BiliClientSettings()

                    SettingsSection.Detection -> DetectionSettings(
                        preferences = preferences,
                        save = save,
                        onAlerts = onAlerts,
                        onRules = onRules,
                        onRequestPermission = onRequestPermission,
                    )

                    SettingsSection.Configuration -> ConfigurationSettings(
                        importDraft = importDraft,
                        configStatus = configStatus,
                        configError = configError,
                        busy = busy,
                        onExport = onExport,
                        onPickImportFile = onPickImportFile,
                        onConfirmImport = onConfirmImport,
                        onCancelImport = onCancelImport,
                        onClearFeedback = onClearConfigFeedback,
                    )

                    SettingsSection.WebDav -> WebDavSettings(davState, onWebDav)
                    SettingsSection.About -> AboutSettings()
                }
            }
        }
    }
}

@Composable
private fun SettingsRoot(
    preferences: Preferences,
    onSelect: (SettingsSection) -> Unit,
    onOpenRules: () -> Unit,
) {
    val sc = LocalStationColors.current
    val appearance = preferences.appearance
    val modeLabel = when (appearance.mode) {
        "light" -> "日间"
        "dark" -> "黑暗"
        else -> "跟随系统"
    }
    val paletteLabel = StationPalette.fromKey(appearance.palette).label
    val appearanceSummary = "$modeLabel · $paletteLabel · ${appearance.fontSize.roundToInt()} pt"
    val detectionSummary = "每 ${preferences.interval} 秒 · ${if (preferences.alerts) "已开启提醒" else "提醒已关闭"}"

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "通用",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
            SettingsRow(
                symbol = MiuixIcons.Symbol.Theme,
                badgeColor = sc.accent,
                title = "外观",
                summary = appearanceSummary,
                onClick = { onSelect(SettingsSection.Appearance) },
            )
            GroupedDivider(startPadding = 44.dp)
            SettingsRow(
                symbol = MiuixIcons.Symbol.Widget,
                badgeColor = Color(0xFF007AFF),
                title = "桌面小部件",
                summary = "2×2、4×2 或 4×4",
                onClick = { onSelect(SettingsSection.Widgets) },
            )
            GroupedDivider(startPadding = 44.dp)
            val context = LocalContext.current
            SettingsRow(
                symbol = MiuixIcons.Symbol.Play,
                badgeColor = sc.live,
                title = BiliClients.TITLE,
                summary = remember(context) { BiliClients.label(context, BiliClients.preferred(context)) },
                onClick = { onSelect(SettingsSection.BiliClient) },
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "检测与提醒",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
            SettingsRow(
                symbol = MiuixIcons.Symbol.Notifications,
                badgeColor = sc.live,
                title = "检测与提醒",
                summary = detectionSummary,
                onClick = { onSelect(SettingsSection.Detection) },
            )
            GroupedDivider(startPadding = 44.dp)
            SettingsRow(
                symbol = MiuixIcons.Symbol.Tune,
                badgeColor = sc.warning,
                title = "提醒分区",
                summary = "全局默认分区规则",
                onClick = onOpenRules,
            )
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "数据与关于",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 14.dp, vertical = 4.dp)) {
            SettingsRow(
                symbol = MiuixIcons.Symbol.Backup,
                badgeColor = Color(0xFF34C759),
                title = "导入导出",
                summary = "与 macOS、Linux 版配置互通",
                onClick = { onSelect(SettingsSection.Configuration) },
            )
            GroupedDivider(startPadding = 44.dp)
            SettingsRow(
                symbol = MiuixIcons.Symbol.CloudFill,
                badgeColor = Color(0xFF007AFF),
                title = "WebDAV 同步",
                summary = "跨设备同步关注、提醒、外观和周表",
                onClick = { onSelect(SettingsSection.WebDav) },
            )
            GroupedDivider(startPadding = 44.dp)
            SettingsRow(
                symbol = MiuixIcons.Symbol.Info,
                badgeColor = sc.secondaryText,
                title = "关于",
                summary = "v${BuildConfig.VERSION_NAME}",
                onClick = { onSelect(SettingsSection.About) },
            )
        }
    }
}

@Composable
private fun SettingsRow(
    symbol: VariableSymbol,
    badgeColor: Color,
    title: String,
    summary: String,
    onClick: () -> Unit,
) {
    val sc = LocalStationColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(badgeColor.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Symbol(
                symbol = symbol,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
                weight = SymbolWeights.Medium,
                tint = badgeColor,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                fontSize = 15.5.sp,
                fontWeight = FontWeight.Medium,
                color = sc.primaryText,
            )
            Text(
                text = summary,
                fontSize = 12.5.sp,
                color = sc.secondaryText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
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

@Composable
private fun AppearanceSettings(
    appearance: Appearance,
    style: MaterialStyle,
    setStyle: (MaterialStyle) -> Unit,
    save: (Appearance) -> Unit,
) {
    val sc = LocalStationColors.current
    val modes = listOf("system", "light", "dark")
    val pillSelected = if (sc.isDark) lerp(sc.raised, Color.White, 0.14f) else Color.White
    val tabColors = TabRowDefaults.tabRowColors(
        backgroundColor = sc.control,
        contentColor = sc.secondaryText,
        selectedBackgroundColor = pillSelected,
        selectedContentColor = sc.primaryText,
    )

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "显示与配色",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = "显示模式",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = sc.primaryText,
            )
            Spacer(Modifier.size(8.dp))
            TabRowWithContour(
                tabs = listOf("跟随系统", "日间", "黑暗"),
                selectedTabIndex = modes.indexOf(appearance.mode).coerceIn(0, 2),
                onTabSelected = { save(appearance.copy(mode = modes[it])) },
                modifier = Modifier.fillMaxWidth(),
                colors = tabColors,
            )

            Spacer(Modifier.size(14.dp))
            GroupedDivider()
            Spacer(Modifier.size(14.dp))

            Text(
                text = "配色",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = sc.primaryText,
            )
            Spacer(Modifier.size(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                val activePalette = StationPalette.fromKey(appearance.palette)
                StationPalette.entries.forEach { palette ->
                    val selected = activePalette == palette
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable(role = Role.RadioButton) {
                                val nextMode = when (palette) {
                                    StationPalette.White -> "light"
                                    StationPalette.Black -> "dark"
                                    else -> appearance.mode
                                }
                                save(appearance.copy(palette = palette.key, mode = nextMode))
                            }
                            .semantics { this.selected = selected }
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            modifier = Modifier.size(38.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (selected) {
                                Box(
                                    Modifier
                                        .size(38.dp)
                                        .border(2.dp, sc.accent, CircleShape),
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(palette.swatch)
                                    .border(0.75.dp, sc.hairline, CircleShape),
                            )
                        }
                        Text(
                            text = palette.label,
                            fontSize = 11.5.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (selected) sc.primaryText else sc.secondaryText,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.size(14.dp))
            GroupedDivider()
            Spacer(Modifier.size(14.dp))

            var font by remember(appearance.fontSize) {
                mutableStateOf(appearance.fontSize.toFloat().coerceIn(12f, 22f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "字号",
                    modifier = Modifier.weight(1f),
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = sc.primaryText,
                )
                Text(
                    text = "${font.roundToInt()} pt",
                    fontSize = 14.sp,
                    color = sc.secondaryText,
                    style = TabularDigits,
                )
            }
            Spacer(Modifier.size(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "A",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = sc.secondaryText,
                )
                Slider(
                    value = font,
                    onValueChange = { font = it },
                    modifier = Modifier.weight(1f),
                    valueRange = 12f..22f,
                    steps = 9,
                    onValueChangeFinished = {
                        save(appearance.copy(fontSize = font.roundToInt().toDouble()))
                    },
                )
                Text(
                    text = "A",
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Medium,
                    color = sc.secondaryText,
                )
            }
        }
        Text(
            text = "选择纯白或纯黑会同时切到日间或黑暗模式；桌面小组件继续跟随系统外观。",
            modifier = Modifier.padding(horizontal = 4.dp),
            fontSize = 12.sp,
            color = sc.secondaryText,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "导航与小部件材质",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            TabRowWithContour(
                tabs = MaterialStyle.entries.map { it.label },
                selectedTabIndex = style.ordinal.coerceIn(0, MaterialStyle.entries.lastIndex),
                onTabSelected = { setStyle(MaterialStyle.entries[it]) },
                modifier = Modifier.fillMaxWidth(),
                colors = tabColors,
            )
        }
        Text(
            text = "用于应用内底部导航栏和桌面小部件的透明材质效果。",
            modifier = Modifier.padding(horizontal = 4.dp),
            fontSize = 12.sp,
            color = sc.secondaryText,
        )
    }
}

@Composable
private fun BiliClientSettings() {
    val sc = LocalStationColors.current
    val context = LocalContext.current
    val options = remember(context) { BiliClients.options(context) }
    var preferred by remember(context) { mutableStateOf(BiliClients.preferred(context)) }
    GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        options.forEachIndexed { index, (pkg, title) ->
            if (index > 0) GroupedDivider()
            val checked = pkg == preferred
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(role = Role.RadioButton) {
                        BiliClients.select(context, pkg)
                        preferred = pkg
                    }
                    .semantics { selected = checked },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    modifier = Modifier.weight(1f),
                    fontSize = 15.sp,
                    color = if (checked) sc.accent else sc.primaryText,
                )
                if (checked) {
                    Symbol(
                        symbol = MiuixIcons.Symbol.Ok,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        weight = SymbolWeights.Medium,
                        tint = sc.accent,
                    )
                }
            }
        }
    }
    Text(
        text = "选择打开直播间和个人空间的客户端。小部件和开播通知也使用此设置。所选客户端无法打开某类链接时，会自动尝试其他客户端。",
        fontSize = 12.sp,
        color = sc.secondaryText,
    )
}

@Composable
private fun DetectionSettings(
    preferences: Preferences,
    save: (JsonObject) -> Unit,
    onAlerts: (Boolean) -> Unit,
    onRules: () -> Unit,
    onRequestPermission: () -> Unit,
) {
    val sc = LocalStationColors.current
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var notificationsAllowed by remember {
        mutableStateOf(
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        )
    }
    DisposableEffect(lifecycle, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                notificationsAllowed = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    val input = key(preferences.interval) { rememberTextFieldState(preferences.interval.toString()) }
    var validationError by remember(preferences.interval) { mutableStateOf<String?>(null) }
    var requestedPermission by rememberSaveable { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "检测",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            Text(
                text = "前台检测间隔（秒）",
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = sc.primaryText,
            )
            Spacer(Modifier.size(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextField(
                    state = input,
                    modifier = Modifier.weight(1f),
                    label = "15–3600",
                    lineLimits = TextFieldLineLimits.SingleLine,
                    cornerRadius = 12.dp,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    inputTransformation = InputTransformation {
                        if (length > 4 || !asCharSequence().all(Char::isDigit)) revertAllChanges()
                    },
                )
                ActionPillButton(
                    text = "应用",
                    onClick = {
                        val value = input.text.toString().toIntOrNull()
                        if (value == null || value !in 15..3600) {
                            validationError = "请输入 15 到 3600 之间的整数。"
                        } else {
                            validationError = null
                            save(command("interval", "seconds" to JsonPrimitive(value)))
                        }
                    },
                    primary = true,
                    enabled = input.text.toString() != preferences.interval.toString(),
                )
            }
            validationError?.let { error ->
                Spacer(Modifier.size(6.dp))
                Text(text = error, fontSize = 12.sp, color = sc.destructive)
            }
        }
        Text(
            text = "检测间隔可设为 15–3600 秒。退出应用后，Android 后台调度定期检测（最短 15 分钟）并刷新桌面小部件。",
            modifier = Modifier.padding(horizontal = 4.dp),
            fontSize = 12.sp,
            color = sc.secondaryText,
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "开播提醒",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
            SettingToggleRow(
                title = "开播通知",
                checked = preferences.alerts,
                onCheckedChange = onAlerts,
            )
            GroupedDivider()
            SettingToggleRow(
                title = "播放提醒声音",
                checked = preferences.sound,
                onCheckedChange = { save(command("sound", "enabled" to JsonPrimitive(it))) },
                enabled = preferences.alerts,
            )
            GroupedDivider()
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 50.dp)
                    .clickable(enabled = !notificationsAllowed, role = Role.Button) {
                        if (!requestedPermission) {
                            requestedPermission = true
                            onRequestPermission()
                        } else {
                            val settingsIntent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            try {
                                context.startActivity(settingsIntent)
                            } catch (_: ActivityNotFoundException) {
                                onRequestPermission()
                            }
                        }
                    }
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "系统通知权限",
                        fontSize = 15.sp,
                        color = sc.primaryText,
                    )
                    Text(
                        text = if (notificationsAllowed) "允许系统显示开播提醒" else "点按以请求或前往系统设置开启通知",
                        fontSize = 12.sp,
                        color = sc.secondaryText,
                    )
                }
                Text(
                    text = if (notificationsAllowed) "已授权" else "去允许",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (notificationsAllowed) sc.secondaryText else sc.accent,
                )
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "提醒分区",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .clickable(role = Role.Button, onClick = onRules)
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "全局默认分区",
                        fontSize = 15.sp,
                        color = sc.primaryText,
                    )
                    Text(
                        text = "适用于未单独自定义的 UP 主。分区筛选只影响通知，不隐藏直播卡片。",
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
}

@Composable
private fun ConfigurationSettings(
    importDraft: ImportDraft?,
    configStatus: String?,
    configError: String?,
    busy: Boolean,
    onExport: (List<String>) -> Unit,
    onPickImportFile: () -> Unit,
    onConfirmImport: (String, List<String>) -> Unit,
    onCancelImport: () -> Unit,
    onClearFeedback: () -> Unit,
) {
    val sc = LocalStationColors.current
    var exportScopes by rememberSaveable { mutableStateOf(BackupScope.entries.map { it.key }.toSet()) }
    var importScopes by remember(importDraft) {
        mutableStateOf(importDraft?.availableScopes?.map { it.key }?.toSet().orEmpty())
    }

    if (importDraft != null) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallTitle(
                text = "从「${importDraft.filename}」导入",
                textColor = sc.secondaryText,
                insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            )
            GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                importDraft.availableScopes.forEachIndexed { index, scope ->
                    if (index > 0) GroupedDivider()
                    SettingToggleRow(
                        title = scope.title,
                        checked = scope.key in importScopes,
                        onCheckedChange = { enabled ->
                            importScopes = if (enabled) importScopes + scope.key else importScopes - scope.key
                        },
                        enabled = !busy,
                    )
                }
            }
            Text(
                text = "关注和周表会合并到现有列表。匹配主播的提醒、匹配链接的周表设置，以及所选的全局设置和外观会以文件为准。",
                modifier = Modifier.padding(horizontal = 4.dp),
                fontSize = 12.sp,
                color = sc.secondaryText,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionPillButton(
                text = "取消",
                onClick = onCancelImport,
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
            ActionPillButton(
                text = if (busy) "正在导入…" else "导入所选项目",
                onClick = {
                    val ordered = importDraft.availableScopes
                        .map { it.key }
                        .filter { it in importScopes }
                    onConfirmImport(importDraft.rawJson, ordered)
                },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !busy && importScopes.isNotEmpty(),
            )
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            SmallTitle(
                text = "选择要导出的项目",
                textColor = sc.secondaryText,
                insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
            )
            GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)) {
                BackupScope.entries.forEachIndexed { index, scope ->
                    if (index > 0) GroupedDivider()
                    SettingToggleRow(
                        title = scope.title,
                        checked = scope.key in exportScopes,
                        onCheckedChange = { enabled ->
                            onClearFeedback()
                            exportScopes = if (enabled) exportScopes + scope.key else exportScopes - scope.key
                        },
                        enabled = !busy,
                    )
                }
            }
            Text(
                text = "导出的 JSON 配置文件可与 macOS 和 Arch Linux 版 Live Watcher 互通。",
                modifier = Modifier.padding(horizontal = 4.dp),
                fontSize = 12.sp,
                color = sc.secondaryText,
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ActionPillButton(
                text = "选取配置文件…",
                onClick = {
                    onClearFeedback()
                    onPickImportFile()
                },
                modifier = Modifier.weight(1f),
                enabled = !busy,
            )
            ActionPillButton(
                text = "导出所选项目…",
                onClick = {
                    val ordered = BackupScope.entries
                        .map { it.key }
                        .filter { it in exportScopes }
                    onExport(ordered)
                },
                modifier = Modifier.weight(1f),
                primary = true,
                enabled = !busy && exportScopes.isNotEmpty(),
            )
        }
    }

    if (configError != null || configStatus != null) {
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 12.dp)) {
            configError?.let { err ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Symbol(
                        symbol = MiuixIcons.Symbol.Error1,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        weight = SymbolWeights.Medium,
                        tint = sc.destructive,
                    )
                    Text(text = err, fontSize = 13.sp, color = sc.destructive)
                }
            }
            if (configError != null && configStatus != null) {
                Spacer(Modifier.size(8.dp))
                GroupedDivider()
                Spacer(Modifier.size(8.dp))
            }
            configStatus?.let { msg ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Symbol(
                        symbol = MiuixIcons.Symbol.Ok,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        weight = SymbolWeights.Medium,
                        tint = sc.accent,
                    )
                    Text(text = msg, fontSize = 13.sp, color = sc.secondaryText)
                }
            }
        }
    }
}

@Composable
private fun WidgetSettings() {
    val sc = LocalStationColors.current
    val context = LocalContext.current
    val catalog = remember(context) { LiveWidget.catalog(context) }
    var requestDeclined by remember { mutableStateOf(false) }
    val steps = remember {
        listOf(
            "在桌面双指捏合，打开「小部件 → 安卓小部件」。",
            "查找「Live Watcher」，选取 2×2、4×2 或 4×4 尺寸。",
            "部分版本将「安卓小部件」放在「全部」或搜索页底部。",
        )
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "添加到桌面",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            Text(
                text = when {
                    catalog.sizes.isEmpty() -> "系统尚未识别 Live Watcher 的小部件。"
                    !catalog.canPin -> "系统已识别小部件，当前桌面需要手动添加。"
                    requestDeclined -> "桌面未接受添加请求，可从桌面手动添加。"
                    else -> "选择尺寸后，在桌面弹出的窗口中确认。"
                },
                fontSize = 13.5.sp,
                color = sc.secondaryText,
            )
            Spacer(Modifier.size(12.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WidgetSize.entries.forEach { size ->
                    ActionPillButton(
                        text = size.label,
                        onClick = { requestDeclined = !LiveWidget.pin(context, size) },
                        modifier = Modifier.weight(1f),
                        primary = catalog.canPin && size in catalog.sizes,
                        enabled = catalog.canPin && size in catalog.sizes,
                    )
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        SmallTitle(
            text = "从 HyperOS 桌面手动添加",
            textColor = sc.secondaryText,
            insideMargin = PaddingValues(horizontal = 4.dp, vertical = 2.dp),
        )
        GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 14.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                steps.forEachIndexed { index, step ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(22.dp)
                                .clip(CircleShape)
                                .background(sc.control),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = (index + 1).toString(),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = sc.primaryText,
                                style = TabularDigits,
                            )
                        }
                        Text(
                            text = step,
                            fontSize = 13.5.sp,
                            color = sc.primaryText,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                Text(
                    text = "小组件只显示正在直播的 UP 主，直播较多时可用左右箭头翻页。",
                    fontSize = 12.sp,
                    color = sc.secondaryText,
                )
            }
        }
    }
}

@Composable
private fun AboutSettings() {
    val sc = LocalStationColors.current
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_app),
            contentDescription = null,
            modifier = Modifier
                .size(68.dp)
                .clip(RoundedCornerShape(16.dp)),
        )
        Text(
            text = "Live Watcher",
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = sc.primaryText,
        )
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(sc.control)
                .padding(horizontal = 10.dp, vertical = 3.dp),
        ) {
            Text(
                text = "版本 ${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）",
                fontSize = 12.sp,
                color = sc.secondaryText,
                style = TabularDigits,
            )
        }
    }

    GroupedCard(padding = PaddingValues(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "作者",
                modifier = Modifier.weight(1f),
                fontSize = 15.sp,
                color = sc.primaryText,
            )
            Text(
                text = "GuZhengSVT",
                fontSize = 14.sp,
                color = sc.secondaryText,
            )
        }
        GroupedDivider()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .clickable(role = Role.Button) {
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/GuZhengSVT/Live-Watcher")))
                    } catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "无法打开 GitHub 仓库链接", Toast.LENGTH_SHORT).show()
                    }
                }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "GitHub 仓库",
                    fontSize = 15.sp,
                    color = sc.primaryText,
                )
                Text(
                    text = "github.com/GuZhengSVT/Live-Watcher",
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
