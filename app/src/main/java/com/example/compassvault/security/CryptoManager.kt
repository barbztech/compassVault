package com.example.compassvault.security

import android.content.Context
import androidx.security.crypto.EncryptedFile
import androidx.security.crypto.MasterKey
import java.io.File
import java.io.InputStream
import java.io.OutputStream

/**
 * CryptoManager handles military-grade AES-256-GCM encryption
 * using the hardware-backed Android Keystore.
 *
 * Why this is essential:
 * 1. Even if someone roots the device or browses the file system via USB,
 *    the files stored on disk are pure encrypted cipher data.
 * 2. The encryption key never leaves the Android hardware chip (Secure Element/TEE).
 */
class CryptoManager(private val context: Context) {

    // MasterKey securely stored inside the device's hardware Keystore
    private val masterKey: MasterKey by lazy {
        MasterKey.Builder(context)
            .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
            .build()
    }

    /**
     * Encrypts data from [inputStream] and writes it into [targetFile].
     */
    fun encryptStream(inputStream: InputStream, targetFile: File) {
        if (targetFile.exists()) {
            targetFile.delete()
        }

        val encryptedFile = EncryptedFile.Builder(
            context,
            targetFile,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
        ).build()

        encryptedFile.openFileOutput().use { outputStream ->
            inputStream.copyTo(outputStream)
        }
    }

    /**
     * Decrypts [sourceFile] into [outputStream].
     * Used when the user clicks "Unhide / Export" back to public gallery.
     */
    fun decryptToFile(sourceFile: File, outputStream: OutputStream) {
        val encryptedFile = EncryptedFile.Builder(
            context,
            sourceFile,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
        ).build()

        encryptedFile.openFileInput().use { inputStream ->
            inputStream.copyTo(outputStream)
        }
    }

    /**
     * Opens an InputStream for decrypting on-the-fly (e.g. for photo viewing or video streaming)
     * without creating an unencrypted temporary copy on disk!
     */
    fun openDecryptedStream(sourceFile: File): InputStream {
        val encryptedFile = EncryptedFile.Builder(
            context,
            sourceFile,
            masterKey,
            EncryptedFile.FileEncryptionScheme.AES256_GCM_HKDF_4KB
        ).build()

        return encryptedFile.openFileInput()
    }
}
