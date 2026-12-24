package com.guzhengsvt.livewatcher.sync

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

@Serializable
internal data class DavAccount(
    val address: String = "",
    val username: String = "",
    val automatic: Boolean = false,
)

@Serializable
internal data class DavRecord(
    val account: DavAccount = DavAccount(),
    val password: String = "",
    val localHash: String = "",
    val remoteHash: String = "",
    val etag: String? = null,
    val lastSync: Long = 0,
)

// The account, credentials and revision markers stay outside all exported data.
internal class WebDavStorage(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "webdav.bin"))
    private val alias = "livewatcher.webdav"

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(alias, null) as? SecretKey)?.let { return it }
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply { init(spec) }.generateKey()
    }

    fun load(): DavRecord {
        if (!file.baseFile.exists()) return DavRecord()
        val data = file.readFully()
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        return Json.decodeFromString(DavRecord.serializer(), cipher.doFinal(data, 12, data.size - 12).decodeToString())
    }

    fun save(record: DavRecord) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val encrypted = cipher.doFinal(Json.encodeToString(DavRecord.serializer(), record).toByteArray())
        val out = file.startWrite()
        try {
            out.write(cipher.iv)
            out.write(encrypted)
            file.finishWrite(out)
        } catch (error: Exception) {
            file.failWrite(out)
            throw error
        }
    }

    fun clear() {
        file.delete()
        KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(alias)
    }
}
