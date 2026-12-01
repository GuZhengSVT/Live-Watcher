package com.guzhengsvt.livewatcher

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import top.yukonga.miuix.kmp.basic.Slider
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

internal enum class SettingsSection(val title: String, val summary: String) {
    Appearance("外观", "主题、配色、字号与材质"),
    Detection("检测与提醒", "检测间隔、通知与分区规则"),
    Widgets("桌面小部件", "添加 2×2、4×2 或 4×4 小部件"),
    Configuration("配置文件", "导入与导出"),
    About("关于", "版本、作者与 GitHub 仓库"),
}

@Composable
internal fun SettingsPage(
    section: SettingsSection?, select: (SettingsSection) -> Unit, bottomInset: Dp,
    preferences: Preferences, style: MaterialStyle, setStyle: (MaterialStyle) -> Unit,
    save: (JsonObject) -> Unit, onAlerts: (Boolean) -> Unit, onRules: () -> Unit,
    onExport: () -> Unit, onImport: () -> Unit, onRequestPermission: () -> Unit,
) {
    key(section) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 5.dp, bottom = bottomInset),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (section) {
                null -> SettingsSection.entries.forEach {
                    SettingsLink(it.title, it.summary) { select(it) }
                }
                SettingsSection.Appearance -> AppearanceSettings(preferences.appearance, style, setStyle) { value ->
                    save(command("appearance", "value" to wire.encodeToJsonElement(Appearance.serializer(), value)))
                }
                SettingsSection.Detection -> DetectionSettings(preferences, save, onAlerts, onRules, onRequestPermission)
                SettingsSection.Widgets -> WidgetSettings()
                SettingsSection.Configuration -> {
                    SettingsLink("导入配置", "合并 Live Watcher 配置 JSON", onImport)
                    SettingsLink("导出配置", "保存关注、提醒、外观和周表", onExport)
                }
                SettingsSection.About -> AboutSettings()
            }
        }
    }
}

@Composable
private fun SettingsLink(title: String, summary: String, onClick: () -> Unit) {
    StationCard(Modifier.clickable(role = Role.Button, onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 44.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                Text(summary, color = MiuixTheme.colorScheme.onBackgroundVariant, fontSize = 13.sp)
            }
            Chevron()
        }
    }
}

@Composable
private fun AppearanceSettings(
    appearance: Appearance, style: MaterialStyle, setStyle: (MaterialStyle) -> Unit, save: (Appearance) -> Unit,
) {
    StationCard {
        Text("材质", fontWeight = FontWeight.Bold)
        ChoiceStrip(MaterialStyle.entries.map { it.label }, style.ordinal) { setStyle(MaterialStyle.entries[it]) }
        Text("用于底部导航和桌面小部件", fontSize = 12.sp, color = MiuixTheme.colorScheme.onBackgroundVariant)
    }
    StationCard {
        val modes = listOf("system", "light", "dark")
        Text("主题", fontWeight = FontWeight.Bold)
        ChoiceStrip(listOf("跟随系统", "日间", "黑暗"), modes.indexOf(appearance.mode)) { save(appearance.copy(mode = modes[it])) }
    }
    StationCard {
        val palettes = listOf("mint", "white", "black", "claude", "winter")
        Text("配色", fontWeight = FontWeight.Bold)
        ChoiceStrip(listOf("奶绿", "纯白", "纯黑"), palettes.indexOf(appearance.palette)) {
            save(appearance.copy(palette = palettes[it],
                mode = when (it) { 1 -> "light"; 2 -> "dark"; else -> appearance.mode }))
        }
        ChoiceStrip(listOf("Claude", "冬季"), palettes.indexOf(appearance.palette) - 3) {
            save(appearance.copy(palette = palettes[it + 3]))
        }
    }
    StationCard {
        var font by remember(appearance.fontSize) { mutableStateOf(appearance.fontSize.toFloat().coerceIn(12f, 22f)) }
        Text("字号 · ${font.roundToInt()} pt", fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(9.dp))
        Slider(font, { font = it }, valueRange = 12f..22f, steps = 9,
            onValueChangeFinished = { save(appearance.copy(fontSize = font.roundToInt().toDouble())) })
    }
}

@Composable
private fun ChoiceStrip(labels: List<String>, selected: Int, choose: (Int) -> Unit) {
    val colors = MiuixTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        labels.forEachIndexed { index, label ->
            val active = selected == index
            val shape = RoundedCornerShape(11.dp)
            Box(
                Modifier.weight(1f).clip(shape)
                    .background(colors.primary.copy(alpha = if (active) .16f else .05f))
                    .border(1.dp, colors.primary.copy(alpha = if (active) .24f else .07f), shape)
                    .selectable(active, role = Role.RadioButton, onClick = { choose(index) })
                    .heightIn(min = 44.dp).padding(horizontal = 5.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, fontSize = 13.sp, color = if (active) colors.primary else colors.onSurface)
            }
        }
    }
}

@Composable
private fun DetectionSettings(
    preferences: Preferences, save: (JsonObject) -> Unit, onAlerts: (Boolean) -> Unit,
    onRules: () -> Unit, onRequestPermission: () -> Unit,
) {
    StationCard {
        val input = key(preferences.interval) { rememberTextFieldState(preferences.interval.toString()) }
        val interval = input.text.toString().toIntOrNull()
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("前台检测间隔（秒）", fontWeight = FontWeight.Bold)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextField(input, Modifier.weight(1f), label = "15–3600", lineLimits = TextFieldLineLimits.SingleLine,
                    cornerRadius = 12.dp, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    inputTransformation = InputTransformation {
                        if (length > 4 || !asCharSequence().all(Char::isDigit)) revertAllChanges()
                    })
                ActionButton("保存", { interval?.let { save(command("interval", "seconds" to JsonPrimitive(it))) } },
                    enabled = interval != null && interval in 15..3600 && interval != preferences.interval)
            }
            Text("退出应用界面后，Android 会继续安排检测、更新小部件并发送已启用的开播提醒。定期检测最短间隔为 15 分钟。",
                fontSize = 12.sp, color = MiuixTheme.colorScheme.onBackgroundVariant)
        }
    }
    StationCard(padding = PaddingValues(horizontal = 15.dp, vertical = 5.dp)) {
        SettingToggle("开播提醒", preferences.alerts, onAlerts)
        SettingToggle("通知声音", preferences.sound, { save(command("sound", "enabled" to JsonPrimitive(it))) })
    }
    SettingsLink("分区规则", "选择哪些直播分区发送通知", onRules)
    SettingsLink("通知权限", "允许系统显示开播提醒", onRequestPermission)
}

@Composable
private fun WidgetSettings() {
    val context = LocalContext.current
    val catalog = remember(context) { LiveWidget.catalog(context) }
    var requestDeclined by remember { mutableStateOf(false) }
    StationCard {
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text("添加到桌面", fontWeight = FontWeight.Bold)
            Text(
                when {
                    catalog.sizes.isEmpty() -> "系统尚未识别 Live Watcher 的小部件。"
                    !catalog.canPin -> "系统已识别小部件，当前桌面需要手动添加。"
                    requestDeclined -> "桌面未接受添加请求，可从桌面手动添加。"
                    else -> "选择尺寸后，在桌面弹出的窗口中确认。"
                },
                fontSize = 13.sp,
                color = MiuixTheme.colorScheme.onBackgroundVariant,
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                WidgetSize.entries.forEach { size ->
                    ActionButton(size.label, { requestDeclined = !LiveWidget.pin(context, size) },
                        Modifier.weight(1f), enabled = catalog.canPin && size in catalog.sizes)
                }
            }
        }
    }
    StationCard {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("从 HyperOS 桌面添加", fontWeight = FontWeight.Bold)
            Text("在桌面双指捏合，打开「小部件 → 安卓小部件」，找到 Live Watcher。部分版本将「安卓小部件」放在「全部」或搜索页底部。",
                fontSize = 13.sp, color = MiuixTheme.colorScheme.onBackgroundVariant)
        }
    }
}

@Composable
private fun AboutSettings() {
    val context = LocalContext.current
    StationCard {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Live Watcher", fontSize = 20.sp, fontWeight = FontWeight.Bold)
            AboutValue("版本", "${BuildConfig.VERSION_NAME}（${BuildConfig.VERSION_CODE}）")
            AboutValue("作者", "GuZhengSVT")
        }
    }
    SettingsLink("GitHub 仓库", "github.com/GuZhengSVT/Live-Watcher") {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/GuZhengSVT/Live-Watcher")))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(context, "无法打开 GitHub 仓库链接", Toast.LENGTH_SHORT).show()
        }
    }
}

@Composable
private fun AboutValue(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label, Modifier.weight(1f), fontSize = 14.sp)
        Text(value, fontSize = 14.sp, color = MiuixTheme.colorScheme.onBackgroundVariant)
    }
}
