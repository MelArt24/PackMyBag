package com.am24.packmybag.data.auth

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal interface RefreshTokenStore {
    fun read(): String?
    fun write(token: String?)
}

internal class KeystoreRefreshTokenStore(context: Context, baseUrl: String) : RefreshTokenStore {
    private val serverId = MessageDigest.getInstance("SHA-256")
        .digest(baseUrl.trimEnd('/').toByteArray(Charsets.UTF_8))
        .joinToString("") {
            byte -> "%02x".format(byte)
        }
    private val file = AtomicFile(File(context.noBackupFilesDir, "auth-session-$serverId"))
    private val alias = "packmybag.auth.session"
    private val ivSize = 12

    override fun read(): String? {
        val bytes = try {
            file.readFully()
        } catch (_: FileNotFoundException) {
            return null
        }
        if (bytes.isEmpty()) return null
        if (bytes.size <= ivSize) throw IOException("Invalid session record")
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.DECRYPT_MODE,
            key(),
            GCMParameterSpec(
                128,
                bytes,
                0,
                ivSize)
        )
        return cipher.doFinal(
            bytes,
            ivSize,
            bytes.size - ivSize
        ).toString(Charsets.UTF_8)
    }

    override fun write(token: String?) {
        val bytes = if (token == null) ByteArray(0) else {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            check(cipher.iv.size == ivSize)
            cipher.iv + cipher.doFinal(token.toByteArray(Charsets.UTF_8))
        }
        val stream = file.startWrite()
        try {
            stream.write(bytes)
            file.finishWrite(stream)
        } catch (failure: IOException) {
            file.failWrite(stream)
            throw failure
        }
        if (!file.readFully().contentEquals(bytes)) throw IOException("Session write failed")
    }

    private fun key(): SecretKey {
        val store = KeyStore
            .getInstance("AndroidKeyStore").apply {
                load(null)
            }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null) return existing

        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            .apply {
                init(
                    KeyGenParameterSpec.Builder(
                        alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
                    ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .build()
                )
            }.generateKey()
    }
}
