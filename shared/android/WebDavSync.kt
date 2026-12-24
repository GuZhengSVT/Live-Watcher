package com.guzhengsvt.livewatcher.sync

import android.content.Context
import android.util.Base64
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal enum class DavAction(val title: String, val confirmation: String? = null) {
    Save("保存设置"),
    Sync("立即同步"),
    Upload("上传本机", "用本机完整配置覆盖远端文件？"),
    Download("下载远端", "用远端完整配置替换本机？仅本机有的关注和周表会被移除。"),
    Clear("清除连接", "清除本机的连接信息和密码？远端文件会保留。"),
}

internal data class DavState(
    val account: DavAccount = DavAccount(),
    val hasPassword: Boolean = false,
    val lastSync: String = "",
    val busy: Boolean = true,
    val message: String = "",
    val failed: Boolean = false,
)

internal interface DavData {
    suspend fun snapshot(context: Context): String
    // Compare again under the repository lock, so edits during a GET are never lost.
    suspend fun replace(context: Context, json: String, expectedHash: String): String
}

private fun hash(bytes: ByteArray): String =
    Base64.encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes), Base64.NO_WRAP)

// A live refresh can reorder rooms, change profiles and replace cached ICS text.
// Only user-controlled fields participate in local change detection.
internal fun configurationHash(json: String): String {
    val doc = Json.parseToJsonElement(json).jsonObject
    fun JsonElement.field(name: String) = jsonObject.getValue(name).jsonPrimitive.content
    fun sorted(key: String, id: String) = doc.getValue(key).jsonArray.sortedBy { it.field(id) }
    val reminders = sorted("channelReminders", "uid")
    val feeds = sorted("schedules", "url").map {
        JsonObject(it.jsonObject - setOf("updated", "text"))
    }
    val fields = JsonArray(listOf(
        JsonArray(sorted("followed", "uid").map { JsonPrimitive(it.field("uid")) }),
        JsonArray(reminders), doc.getValue("detection"), doc.getValue("appearance"), JsonArray(feeds),
    ))
    return hash(fields.toString().toByteArray())
}

internal fun checkUnchanged(json: String, expected: String) {
    if (configurationHash(json) != expected) throw DavError("同步期间本机配置已更改，请重新同步。")
}

internal class WebDavSync(context: Context, private val data: DavData) {
    private val app = context.applicationContext
    private val storage = WebDavStorage(app)
    private val current = MutableStateFlow(DavState())
    val state = current.asStateFlow()

    companion object {
        private val lock = Mutex()
    }

    private fun DavRecord.status(message: String = "", busy: Boolean = false) = DavState(
        account, password.isNotEmpty(),
        if (lastSync == 0L) "" else DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(lastSync)),
        busy, message,
    )

    suspend fun foreground(onApplied: () -> Unit) {
        while (true) {
            if (execute(null)) onApplied()
            delay(300_000)
        }
    }

    suspend fun execute(action: DavAction?, form: DavAccount? = null, password: String = ""): Boolean =
        withContext(Dispatchers.IO) {
            lock.withLock {
                try {
                    if (action != null) current.value = current.value.copy(busy = true)
                    if (action == DavAction.Clear) {
                        storage.clear()
                        current.value = DavRecord().status("已清除本机连接。")
                        return@withLock false
                    }
                    var record = storage.load()
                    if (action == null && (!record.account.automatic || record.lastSync == 0L)) {
                        if (current.value.busy) current.value = record.status()
                        return@withLock false
                    }
                    if (form != null) {
                        val account = form.copy(address = form.address.trim(), username = form.username.trim())
                        val url = fileUrl(account.address)
                        if (':' in account.username || (account.username.isEmpty() && password.isNotEmpty())) {
                            throw DavError("请填写有效的用户名。")
                        }
                        val same = record.account.address.isNotEmpty() &&
                            record.account.username == account.username && fileUrl(record.account.address).toString() == url.toString()
                        val previous = if (same) record else DavRecord()
                        record = previous.copy(account = account, password = password.ifEmpty { previous.password })
                        storage.save(record)
                    }
                    if (action == DavAction.Save) {
                        current.value = record.status(if (record.account.automatic && record.lastSync == 0L)
                            "已保存。首次请点「立即同步」。" else "已保存连接设置。")
                        return@withLock false
                    }
                    current.value = record.status("正在同步…", busy = true)
                    sync(record, action ?: DavAction.Sync)
                } catch (error: CancellationException) {
                    current.value = current.value.copy(message = "")
                    throw error
                } catch (error: Exception) {
                    val message = (error as? DavError)?.message ?: "无法读写同步设置或配置，请检查本机存储。"
                    current.value = current.value.copy(message = message, failed = true)
                    false
                } finally {
                    current.value = current.value.copy(busy = false)
                }
            }
        }

    private suspend fun sync(record: DavRecord, action: DavAction): Boolean {
        val client = WebDavClient(fileUrl(record.account.address), record.account.username, record.password)
        val local = data.snapshot(app)
        val localHash = configurationHash(local)
        val localChanged = localHash != record.localHash
        val validator = record.etag.takeIf { action == DavAction.Sync && !localChanged }
        val remote = client.download(validator)
        currentCoroutineContext().ensureActive()
        val remoteHash = if (remote?.notModified == true) record.remoteHash else remote?.let { hash(it.bytes) }
        val remoteChanged = remoteHash != record.remoteHash
        if (remote != null && remoteChanged) {
            val valid = runCatching {
                val doc = Json.parseToJsonElement(remote.bytes.decodeToString(throwOnInvalidSequence = true)).jsonObject
                doc["format"] == JsonPrimitive("live-watcher-configuration") && doc["version"] == JsonPrimitive(1) &&
                    doc["followed"] is JsonArray && doc["channelReminders"] is JsonArray &&
                    doc["appearance"] is JsonObject && doc["detection"] is JsonObject && doc["schedules"] is JsonArray
            }.getOrDefault(false)
            if (!valid) throw DavError("远端文件不是包含全部五项的 Live Watcher 配置。")
        }
        val direction = when {
            action == DavAction.Download && remote == null -> throw DavError("远端还没有配置文件。")
            action != DavAction.Sync -> action
            remote == null && record.lastSync != 0L -> throw DavError("远端配置已被移除。如需重新创建，请选择「上传本机」。")
            remote == null -> DavAction.Upload
            !localChanged && !remoteChanged -> null
            remoteHash == hash(local.toByteArray()) -> null
            record.lastSync == 0L -> throw DavError("远端已有配置。首次请选「下载远端」或「上传本机」。")
            localChanged && remoteChanged -> throw DavError("两端都修改了配置。请选择「下载远端」或「上传本机」。")
            localChanged -> DavAction.Upload
            else -> DavAction.Download
        }
        var next = record.copy(localHash = localHash, remoteHash = remoteHash.orEmpty(), etag = remote?.etag)
        val message = when (direction) {
            DavAction.Upload -> {
                val bytes = local.toByteArray()
                val tag = client.upload(bytes, remote, action == DavAction.Upload)
                next = next.copy(remoteHash = hash(bytes), etag = tag)
                "已上传本机配置。"
            }
            DavAction.Download -> {
                val saved = data.replace(app, requireNotNull(remote).bytes.decodeToString(), localHash)
                next = next.copy(localHash = configurationHash(saved))
                "已应用远端配置。"
            }
            else -> "两端配置已同步。"
        }
        next = next.copy(lastSync = System.currentTimeMillis())
        storage.save(next)
        current.value = next.status(message)
        return direction == DavAction.Download
    }
}
