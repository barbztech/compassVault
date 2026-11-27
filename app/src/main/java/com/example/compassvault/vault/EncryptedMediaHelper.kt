package com.example.compassvault.vault

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.ThumbnailUtils
import android.os.Build
import android.util.Size
import com.example.compassvault.data.MediaType
import com.example.compassvault.data.VaultMediaItem
import com.example.compassvault.security.CryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

object EncryptedMediaHelper {

    /**
     * Decrypts an image or extracts video frame into memory without saving an unencrypted file to disk.
     */
    suspend fun loadThumbnail(
        item: VaultMediaItem,
        cryptoManager: CryptoManager
    ): Bitmap? = withContext(Dispatchers.IO) {
        runCatching {
            if (item.mediaType == MediaType.IMAGE) {
                cryptoManager.openDecryptedStream(item.file).use { inputStream ->
                    val options = BitmapFactory.Options().apply {
                        inSampleSize = 2 // Subsample for fast grid thumbnail loading
                    }
                    BitmapFactory.decodeStream(inputStream, null, options)
                }
            } else {
                // For video thumbnail, decrypt into a small temp cache file only for thumbnail extraction, then delete immediately
                val tempCache = File.createTempFile("thumb_", ".mp4")
                try {
                    FileOutputStream(tempCache).use { output ->
                        cryptoManager.decryptToFile(item.file, output)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        ThumbnailUtils.createVideoThumbnail(tempCache, Size(256, 256), null)
                    } else {
                        @Suppress("DEPRECATION")
                        ThumbnailUtils.createVideoThumbnail(
                            tempCache.absolutePath,
                            android.provider.MediaStore.Images.Thumbnails.MINI_KIND
                        )
                    }
                } finally {
                    tempCache.delete()
                }
            }
        }.getOrNull()
    }
}
