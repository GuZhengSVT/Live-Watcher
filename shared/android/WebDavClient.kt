package com.guzhengsvt.livewatcher.sync

import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import javax.net.ssl.SSLException

internal const val MAX_CONFIG_BYTES = 16 * 1024 * 1024
internal const val HTTP_WARNING = "HTTP 会明文传输账号、密码和配置，建议改用 HTTPS。"

internal class DavError(message: String) : Exception(message)

internal data class RemoteFile(val bytes: ByteArray, val etag: String?, val modified: String?, val notModified: Boolean = false)

internal fun fileUrl(address: String): URL {
    val uri = runCatching { URI(address.trim().replace(" ", "%20")) }.getOrNull()
    if (uri == null || uri.scheme?.lowercase() !in setOf("https", "http") || uri.host.isNullOrBlank() ||
        uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null ||
        uri.port == 0 || uri.port > 65535
    ) throw DavError("请输入以 https:// 或 http:// 开头的目录或 JSON 文件地址，账号和密码请单独填写。")
    val path = uri.toASCIIString()
    return URL(if (path.endsWith(".json", true)) path else "${path.trimEnd('/')}/LiveWatcher-config.json")
}

internal class WebDavClient(private val url: URL, private val username: String, private val password: String) {
    fun download(validator: String?): RemoteFile? = request { connection ->
        if (validator != null) connection.setRequestProperty("If-None-Match", validator)
        when (val code = connection.responseCode) {
            304 -> if (validator != null) RemoteFile(ByteArray(0), validator, null, notModified = true) else httpError(code)
            404 -> null
            200 -> {
                if (connection.contentLengthLong > MAX_CONFIG_BYTES) tooLarge()
                val output = ByteArrayOutputStream()
                connection.inputStream.use { stream ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val count = stream.read(buffer)
                        if (count < 0) break
                        if (output.size() + count > MAX_CONFIG_BYTES) tooLarge()
                        output.write(buffer, 0, count)
                    }
                }
                RemoteFile(output.toByteArray(), connection.strongTag(), connection.getHeaderField("Last-Modified"))
            }
            else -> httpError(code)
        }
    }

    fun upload(data: ByteArray, remote: RemoteFile?, explicit: Boolean) = request { connection ->
        if (data.size > MAX_CONFIG_BYTES) tooLarge()
        connection.requestMethod = "PUT"
        connection.doOutput = true
        connection.setFixedLengthStreamingMode(data.size)
        connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
        when {
            remote == null -> connection.setRequestProperty("If-None-Match", "*")
            remote.etag != null -> connection.setRequestProperty("If-Match", remote.etag)
            !remote.modified.isNullOrBlank() -> connection.setRequestProperty("If-Unmodified-Since", remote.modified)
            !explicit -> throw DavError("服务器未提供版本信息，请确认后使用「上传本机」。")
        }
        connection.outputStream.use { it.write(data) }
        val code = connection.responseCode
        if (code !in listOf(200, 201, 204)) httpError(code)
        connection.strongTag()
    }

    private fun HttpURLConnection.strongTag() = getHeaderField("ETag")?.takeIf {
        it.startsWith('"') && it.endsWith('"') && it.length <= 1024
    }

    private fun <T> request(block: (HttpURLConnection) -> T): T {
        val connection = url.openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Cache-Control", "no-cache")
            if (username.isNotEmpty()) {
                val basic = Base64.encodeToString("$username:$password".toByteArray(), Base64.NO_WRAP)
                connection.setRequestProperty("Authorization", "Basic $basic")
            }
            return block(connection)
        } catch (_: SSLException) {
            throw DavError("无法建立安全连接，请检查 WebDAV 证书。")
        } catch (_: IOException) {
            throw DavError("连接 WebDAV 失败，请检查网络和服务器地址。")
        } finally {
            connection.disconnect()
        }
    }

    private fun tooLarge(): Nothing = throw DavError("同步文件不能超过 16 MiB。")

    private fun httpError(code: Int): Nothing = throw DavError(when (code) {
        401, 403 -> "请检查账号、应用密码和目录读写权限。"
        404, 405, 409 -> "请确认 WebDAV 目录已存在并允许写入。"
        412 -> "同步期间远端配置已更改，请重新同步。"
        423 -> "远端文件已锁定，请稍后重试。"
        in 300..399 -> "请直接填写重定向后的 WebDAV 地址。"
        else -> "WebDAV 请求失败（HTTP $code）。"
    })
}
