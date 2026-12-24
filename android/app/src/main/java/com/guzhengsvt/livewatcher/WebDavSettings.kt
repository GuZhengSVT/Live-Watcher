package com.guzhengsvt.livewatcher

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.guzhengsvt.livewatcher.sync.DavAccount
import com.guzhengsvt.livewatcher.sync.DavAction
import com.guzhengsvt.livewatcher.sync.DavState
import com.guzhengsvt.livewatcher.sync.HTTP_WARNING
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField

@Composable
internal fun WebDavSettings(state: DavState, run: (DavAction, DavAccount, String) -> Unit) {
    val sc = LocalStationColors.current
    val address = remember(state.account) { TextFieldState(state.account.address) }
    val username = remember(state.account) { TextFieldState(state.account.username) }
    val password = remember(state.account) { TextFieldState() }
    var automatic by remember(state.account) { mutableStateOf(state.account.automatic) }
    var confirm by remember(state.busy) { mutableStateOf<DavAction?>(null) }
    val form = DavAccount(address.text.toString(), username.text.toString(), automatic)
    val editable = !state.busy && confirm == null
    val ready = editable && form.address.isNotBlank()
    val savedPassword = state.hasPassword && form.address == state.account.address && form.username == state.account.username

    fun submit(action: DavAction) {
        confirm = null
        run(action, form, password.text.toString())
        password.clearText()
    }

    GroupedCard(padding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TextField(
                state = address, label = "WebDAV 目录或 JSON 文件地址", enabled = editable,
                modifier = Modifier.fillMaxWidth(), lineLimits = TextFieldLineLimits.SingleLine,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), cornerRadius = 12.dp,
            )
            if (form.address.trimStart().startsWith("http://", ignoreCase = true)) {
                Text(HTTP_WARNING, color = sc.warning, fontSize = 13.sp)
            }
            TextField(
                state = username, label = "用户名", enabled = editable, modifier = Modifier.fillMaxWidth(),
                lineLimits = TextFieldLineLimits.SingleLine, cornerRadius = 12.dp,
            )
            BasicSecureTextField(
                state = password,
                enabled = editable,
                modifier = Modifier.fillMaxWidth().background(sc.control, RoundedCornerShape(12.dp)).padding(14.dp),
                textStyle = TextStyle(color = sc.primaryText, fontSize = 15.sp),
                cursorBrush = SolidColor(sc.accent),
                decorator = { input ->
                    Box {
                        if (password.text.isEmpty()) {
                            Text(if (savedPassword) "密码已保存，留空沿用" else "密码或应用密码",
                                color = sc.secondaryText, fontSize = 15.sp)
                        }
                        input()
                    }
                },
            )
            SettingToggleRow(
                title = "自动同步", subtitle = "首次手动同步后，进入前台及前台每 5 分钟同步",
                checked = automatic, onCheckedChange = { automatic = it }, enabled = editable,
            )
        }
    }
    Text("支持 HTTPS 和 HTTP。填写已有目录时使用 LiveWatcher-config.json。同步全部五项配置，取消关注和移除周表也会同步。账号和密码不写入配置文件。",
        color = sc.secondaryText, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        ActionPillButton(DavAction.Save.title, { submit(DavAction.Save) }, Modifier.weight(1f), enabled = ready)
        ActionPillButton(if (state.busy) "同步中…" else DavAction.Sync.title, { submit(DavAction.Sync) },
            Modifier.weight(1f), primary = true, enabled = ready)
    }
    if (state.message.isNotBlank() || state.lastSync.isNotBlank()) {
        GroupedCard(padding = PaddingValues(14.dp)) {
            if (state.message.isNotBlank()) Text(state.message, color = if (state.failed) sc.destructive else sc.primaryText, fontSize = 14.sp)
            if (state.lastSync.isNotBlank()) Text("上次同步  ${state.lastSync}", color = sc.secondaryText, fontSize = 12.sp)
        }
    }
    val pending = confirm
    if (pending != null) {
        Text(pending.confirmation.orEmpty(), color = sc.primaryText, fontSize = 14.sp)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ActionPillButton("取消", { confirm = null }, Modifier.weight(1f))
            ActionPillButton("确认${pending.title}", { submit(pending) }, Modifier.weight(1f), destructive = true)
        }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (action in listOf(DavAction.Upload, DavAction.Download)) {
                ActionPillButton(action.title, { confirm = action }, Modifier.weight(1f), enabled = ready)
            }
        }
        ActionPillButton(DavAction.Clear.title, { confirm = DavAction.Clear }, Modifier.fillMaxWidth(),
            destructive = true, enabled = editable)
    }
}
