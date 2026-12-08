package com.guzhengsvt.livewatcher.eink.core

import java.io.File
import java.io.FileOutputStream
import java.util.UUID

internal object AtomicStorage {
    fun writeAtomic(target: File, bytes: ByteArray) {
        val parent = target.parentFile ?: throw WatchException("无法确定配置目录。")
        if (!parent.exists() && !parent.mkdirs()) {
            throw WatchException("无法创建配置目录：${parent.absolutePath}")
        }
        val temp = File(parent, ".${target.name}.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(temp).use { out ->
                out.write(bytes)
                out.fd.sync()
            }
            if (!temp.renameTo(target)) {
                if (target.exists() && !target.delete()) {
                    throw WatchException("无法更新配置文件：${target.name}")
                }
                if (!temp.renameTo(target)) {
                    temp.copyTo(target, overwrite = true)
                    temp.delete()
                }
            }
        } catch (error: Exception) {
            temp.delete()
            if (error is WatchException) throw error
            throw WatchException("保存文件失败：${error.message.orEmpty()}")
        }
    }

    fun readTextOrNull(file: File): String? {
        if (!file.exists()) return null
        return file.readText(Charsets.UTF_8)
    }
}
