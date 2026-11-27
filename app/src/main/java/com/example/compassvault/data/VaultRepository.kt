package com.example.compassvault.data

import android.app.PendingIntent
import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import com.example.compassvault.security.CryptoManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ImportResult(
    val item: VaultMediaItem,
    val realMediaStoreUri: Uri
)

/**
 * VaultRepository manages media and document encryption, custom folder organization,
 * secret bookmarks/notes, trash recovery, and unhiding back to public storage.
 */
class VaultRepository(
    private val context: Context,
    private val cryptoManager: CryptoManager
) {

    val folderManager = FolderManager(context)
    val secretLinksManager = SecretLinksManager(context)

    private val vaultDir = File(context.filesDir, "vault").apply { mkdirs() }
    private val decoyDir = File(context.filesDir, "decoy").apply { mkdirs() }
    private val trashDir = File(context.filesDir, "trash").apply { mkdirs() }

    private val _vaultItems = MutableStateFlow<List<VaultMediaItem>>(emptyList())
    val vaultItems: StateFlow<List<VaultMediaItem>> = _vaultItems.asStateFlow()

    private val _trashItems = MutableStateFlow<List<VaultMediaItem>>(emptyList())
    val trashItems: StateFlow<List<VaultMediaItem>> = _trashItems.asStateFlow()

    init {
        refreshItems(isDecoy = false)
    }

    /**
     * Refreshes the vault items from internal disk.
     */
    fun refreshItems(isDecoy: Boolean = false) {
        val targetDir = if (isDecoy) decoyDir else vaultDir
        _vaultItems.value = loadItemsFromDir(targetDir, isDecoy = isDecoy, isTrash = false)
        _trashItems.value = loadItemsFromDir(trashDir, isDecoy = isDecoy, isTrash = true)
    }

    private fun loadItemsFromDir(dir: File, isDecoy: Boolean, isTrash: Boolean): List<VaultMediaItem> {
        val files = dir.listFiles() ?: return emptyList()
        return files.mapNotNull { file ->
            if (file.name.endsWith(".enc")) {
                val mediaType = when {
                    file.name.contains("_video_") -> MediaType.VIDEO
                    file.name.contains("_doc_") -> MediaType.DOCUMENT
                    file.name.contains("_audio_") -> MediaType.AUDIO
                    file.name.contains("_file_") -> MediaType.FILE
                    else -> MediaType.IMAGE
                }
                val originalName = file.name
                    .substringAfter("_image_")
                    .substringAfter("_video_")
                    .substringAfter("_doc_")
                    .substringAfter("_audio_")
                    .substringAfter("_file_")
                    .substringBeforeLast(".enc")

                val assignedFolder = folderManager.getFolderForItem(file.name)

                VaultMediaItem(
                    id = file.name,
                    file = file,
                    originalName = if (originalName.isNotBlank()) originalName else file.name.substringBeforeLast(".enc"),
                    mediaType = mediaType,
                    sizeBytes = file.length(),
                    timestamp = file.lastModified(),
                    isDecoy = isDecoy,
                    isTrash = isTrash,
                    folderId = assignedFolder
                )
            } else null
        }.sortedByDescending { it.timestamp }
    }

    /**
     * Imports a photo, video, or general document into the encrypted vault.
     */
    suspend fun importMedia(
        uri: Uri,
        isDecoy: Boolean = false,
        folderId: String? = null
    ): Result<ImportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val mimeType = resolver.getType(uri) ?: ""

            var originalName = "file_${System.currentTimeMillis()}"
            var originalSize = 0L
            resolver.query(uri, null, null, null, null)?.use { cursor ->
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (cursor.moveToFirst()) {
                    if (nameIndex != -1) originalName = cursor.getString(nameIndex) ?: originalName
                    if (sizeIndex != -1) originalSize = cursor.getLong(sizeIndex)
                }
            }

            val mediaType = determineMediaType(originalName, mimeType)
            val fileTypeTag = when (mediaType) {
                MediaType.VIDEO -> "_video_"
                MediaType.DOCUMENT -> "_doc_"
                MediaType.AUDIO -> "_audio_"
                MediaType.FILE -> "_file_"
                MediaType.IMAGE -> "_image_"
            }

            val targetFolder = if (isDecoy) decoyDir else vaultDir
            val encryptedFileName = "${UUID.randomUUID()}${fileTypeTag}${originalName}.enc"
            val encryptedFile = File(targetFolder, encryptedFileName)

            resolver.openInputStream(uri)?.use { inputStream ->
                cryptoManager.encryptStream(inputStream, encryptedFile)
            } ?: throw IllegalStateException("Could not read original file stream")

            if (folderId != null) {
                folderManager.setItemFolder(encryptedFileName, folderId)
            }

            val item = VaultMediaItem(
                id = encryptedFileName,
                file = encryptedFile,
                originalName = originalName,
                mediaType = mediaType,
                sizeBytes = encryptedFile.length(),
                timestamp = encryptedFile.lastModified(),
                isDecoy = isDecoy,
                isTrash = false,
                folderId = folderId
            )

            // Delete original document/audio/file from public storage
            if (mediaType != MediaType.IMAGE && mediaType != MediaType.VIDEO) {
                deleteOriginalDocument(uri, originalName, originalSize)
            }

            // Resolve real master MediaStore database URI for MediaStore deletion
            val realUri = getCanonicalMediaStoreUri(
                uri = uri,
                fileName = originalName,
                fileSize = originalSize,
                isVideo = mediaType == MediaType.VIDEO
            )

            refreshItems(isDecoy)
            ImportResult(item = item, realMediaStoreUri = realUri)
        }
    }

    /**
     * Determines the MediaType from the filename extension and MIME type.
     */
    private fun determineMediaType(fileName: String, mimeType: String): MediaType {
        val lower = fileName.lowercase()
        val mime = mimeType.lowercase()
        return when {
            mime.startsWith("image") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp") || lower.endsWith(".gif") || lower.endsWith(".heic") -> MediaType.IMAGE
            mime.startsWith("video") || lower.endsWith(".mp4") || lower.endsWith(".mkv") || lower.endsWith(".mov") || lower.endsWith(".webm") || lower.endsWith(".3gp") || lower.endsWith(".avi") -> MediaType.VIDEO
            mime.startsWith("audio") || lower.endsWith(".mp3") || lower.endsWith(".wav") || lower.endsWith(".m4a") || lower.endsWith(".ogg") || lower.endsWith(".flac") || lower.endsWith(".aac") -> MediaType.AUDIO
            mime.contains("pdf") || mime.contains("document") || mime.contains("msword") || mime.contains("sheet") || mime.contains("excel") || mime.contains("text") ||
            lower.endsWith(".pdf") || lower.endsWith(".doc") || lower.endsWith(".docx") || lower.endsWith(".xls") || lower.endsWith(".xlsx") || lower.endsWith(".ppt") || lower.endsWith(".pptx") || lower.endsWith(".txt") || lower.endsWith(".csv") || lower.endsWith(".json") || lower.endsWith(".md") -> MediaType.DOCUMENT
            else -> MediaType.FILE
        }
    }

    /**
     * Assigns an item to a folder.
     */
    fun moveItemToFolder(item: VaultMediaItem, folderId: String?) {
        folderManager.setItemFolder(item.file.name, folderId)
        refreshItems(item.isDecoy)
    }

    /**
     * Converts any picker or document URI into its canonical MediaStore database URI.
     */
    fun getCanonicalMediaStoreUri(
        uri: Uri,
        fileName: String? = null,
        fileSize: Long = 0L,
        isVideo: Boolean = false
    ): Uri {
        val uriString = uri.toString()
        if (uriString.startsWith("content://media/external/")) {
            return uri
        }

        val resolver = context.contentResolver
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }

        // 1. SMART DATABASE LOOKUP: Query MediaStore by DISPLAY_NAME & SIZE
        if (!fileName.isNullOrEmpty()) {
            try {
                val projection = arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.SIZE)
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
                val selectionArgs = arrayOf(fileName)
                resolver.query(collection, projection, selection, selectionArgs, null)?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID)
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)

                    while (cursor.moveToNext()) {
                        val id = cursor.getLong(idCol)
                        val size = if (sizeCol != -1) cursor.getLong(sizeCol) else 0L

                        if (fileSize <= 0 || size <= 0 || size == fileSize || cursor.count == 1) {
                            return android.content.ContentUris.withAppendedId(collection, id)
                        }
                    }
                }
            } catch (_: Exception) { }
        }

        // 2. DocumentsContract fallback
        try {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                val docId = DocumentsContract.getDocumentId(uri)
                val id = docId.split(":").lastOrNull()
                val longId = id?.toLongOrNull()
                if (longId != null) {
                    return android.content.ContentUris.withAppendedId(collection, longId)
                }
            }
        } catch (_: Exception) { }

        // 3. Numeric ID fallback
        val lastPath = uri.lastPathSegment
        val longId = lastPath?.toLongOrNull()
        if (longId != null) {
            return android.content.ContentUris.withAppendedId(collection, longId)
        }

        return uri
    }

    /**
     * Builds a PendingIntent to delete the original files from public MediaStore.
     */
    fun createDeleteRequest(uris: List<Uri>): PendingIntent? {
        val resolver = context.contentResolver
        val canonicalUris = uris.map { getCanonicalMediaStoreUri(it) }.distinct()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                MediaStore.createDeleteRequest(resolver, canonicalUris)
            } catch (e: Exception) {
                null
            }
        } else {
            canonicalUris.forEach { uri ->
                try {
                    resolver.delete(uri, null, null)
                } catch (_: Exception) { }
            }
            null
        }
    }

    /**
     * Deletes the original document or file from public storage after encryption.
     * Uses MANAGE_EXTERNAL_STORAGE direct file deletion if granted,
     * along with SAF DocumentsContract and MediaStore fallback.
     */
    fun deleteOriginalDocument(uri: Uri, fileName: String, fileSize: Long) {
        val resolver = context.contentResolver

        // 1. SAF DocumentsContract delete
        try {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                if (DocumentsContract.deleteDocument(resolver, uri)) {
                    return
                }
            }
        } catch (_: Exception) { }

        // 2. Direct physical file deletion using MANAGE_EXTERNAL_STORAGE
        val resolvedPath = resolvePhysicalPath(uri, fileName, fileSize)
        if (resolvedPath != null) {
            try {
                val file = File(resolvedPath)
                if (file.exists() && file.delete()) {
                    // Update MediaScanner so system file manager reflects removal immediately
                    android.media.MediaScannerConnection.scanFile(
                        context,
                        arrayOf(resolvedPath),
                        null,
                        null
                    )
                    return
                }
            } catch (_: Exception) { }
        }

        // 3. Fallback: Query MediaStore.Files by DATA or DISPLAY_NAME & SIZE
        try {
            val filesUri = MediaStore.Files.getContentUri("external")
            if (resolvedPath != null) {
                resolver.delete(filesUri, "${MediaStore.MediaColumns.DATA} = ?", arrayOf(resolvedPath))
            } else {
                resolver.delete(
                    filesUri,
                    "${MediaStore.MediaColumns.DISPLAY_NAME} = ? AND ${MediaStore.MediaColumns.SIZE} = ?",
                    arrayOf(fileName, fileSize.toString())
                )
            }
        } catch (_: Exception) { }
    }

    /**
     * Resolves a public URI to its physical disk path (/storage/emulated/0/...).
     */
    fun resolvePhysicalPath(uri: Uri, fileName: String, fileSize: Long): String? {
        val scheme = uri.scheme
        if (scheme == "file") {
            return uri.path
        }

        // Check if URI is a SAF document
        try {
            if (DocumentsContract.isDocumentUri(context, uri)) {
                val docId = DocumentsContract.getDocumentId(uri)
                val authority = uri.authority

                if (authority == "com.android.externalstorage.documents") {
                    val split = docId.split(":")
                    val type = split[0]
                    val relativePath = if (split.size > 1) split[1] else ""
                    if ("primary".equals(type, ignoreCase = true)) {
                        return "${Environment.getExternalStorageDirectory().path}/$relativePath"
                    } else {
                        return "/storage/$type/$relativePath"
                    }
                } else if (authority == "com.android.providers.downloads.documents") {
                    if (docId.startsWith("raw:")) {
                        return docId.removePrefix("raw:")
                    }
                    if (docId.startsWith("msf:")) {
                        val msfId = docId.removePrefix("msf:").toLongOrNull()
                        if (msfId != null) {
                            val contentUri = android.content.ContentUris.withAppendedId(
                                MediaStore.Files.getContentUri("external"), msfId
                            )
                            queryDataColumn(contentUri)?.let { return it }
                        }
                    }
                    val longId = docId.toLongOrNull()
                    if (longId != null) {
                        val contentUri = android.content.ContentUris.withAppendedId(
                            Uri.parse("content://downloads/public_downloads"), longId
                        )
                        queryDataColumn(contentUri)?.let { return it }
                    }
                } else if (authority == "com.android.providers.media.documents") {
                    val split = docId.split(":")
                    val id = split.lastOrNull()?.toLongOrNull()
                    if (id != null) {
                        val contentUri = android.content.ContentUris.withAppendedId(
                            MediaStore.Files.getContentUri("external"), id
                        )
                        queryDataColumn(contentUri)?.let { return it }
                    }
                }
            }
        } catch (_: Exception) { }

        // Query DATA column directly
        queryDataColumn(uri)?.let { return it }

        // Search common standard folders on device storage
        try {
            val searchDirs = listOf(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
                File(Environment.getExternalStorageDirectory(), "Download"),
                File(Environment.getExternalStorageDirectory(), "Documents"),
                File(Environment.getExternalStorageDirectory(), "Download/Telegram"),
                File(Environment.getExternalStorageDirectory(), "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Documents"),
                Environment.getExternalStorageDirectory()
            )
            for (dir in searchDirs) {
                val candidate = File(dir, fileName)
                if (candidate.exists() && (fileSize <= 0 || candidate.length() == fileSize)) {
                    return candidate.absolutePath
                }
            }
        } catch (_: Exception) { }

        return null
    }

    private fun queryDataColumn(uri: Uri): String? {
        return try {
            val projection = arrayOf(MediaStore.MediaColumns.DATA)
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(MediaStore.MediaColumns.DATA)
                    if (idx != -1) cursor.getString(idx) else null
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Moves an item to the In-App Recycle Bin (Soft Delete).
     */
    suspend fun moveToTrash(item: VaultMediaItem) = withContext(Dispatchers.IO) {
        val destination = File(trashDir, item.file.name)
        if (item.file.renameTo(destination)) {
            refreshItems(item.isDecoy)
        }
    }

    /**
     * Restores an item from the Recycle Bin back to the active vault.
     */
    suspend fun restoreFromTrash(item: VaultMediaItem) = withContext(Dispatchers.IO) {
        val targetFolder = if (item.isDecoy) decoyDir else vaultDir
        val destination = File(targetFolder, item.file.name)
        if (item.file.renameTo(destination)) {
            refreshItems(item.isDecoy)
        }
    }

    /**
     * Permanently deletes an item from the device.
     */
    suspend fun permanentlyDelete(item: VaultMediaItem) = withContext(Dispatchers.IO) {
        folderManager.setItemFolder(item.file.name, null)
        if (item.file.exists()) {
            item.file.delete()
        }
        refreshItems(item.isDecoy)
    }

    /**
     * "Unhide" feature: Decrypts and exports the item back to public storage.
     */
    suspend fun unhideToGallery(item: VaultMediaItem): Result<Uri> = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val contentValues = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, item.originalName)
                when (item.mediaType) {
                    MediaType.VIDEO -> {
                        put(MediaStore.MediaColumns.MIME_TYPE, "video/mp4")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Restored")
                    }
                    MediaType.DOCUMENT, MediaType.FILE -> {
                        put(MediaStore.MediaColumns.MIME_TYPE, "application/octet-stream")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Restored")
                    }
                    MediaType.AUDIO -> {
                        put(MediaStore.MediaColumns.MIME_TYPE, "audio/mpeg")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_MUSIC + "/Restored")
                    }
                    MediaType.IMAGE -> {
                        put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
                        put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Restored")
                    }
                }
            }

            val collection = when (item.mediaType) {
                MediaType.VIDEO -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI
                MediaType.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
                MediaType.DOCUMENT, MediaType.FILE -> {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI
                    } else {
                        MediaStore.Files.getContentUri("external")
                    }
                }
                MediaType.IMAGE -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI
            }

            val insertedUri = resolver.insert(collection, contentValues)
                ?: throw IllegalStateException("Failed to create public gallery/download entry")

            resolver.openOutputStream(insertedUri)?.use { outputStream ->
                cryptoManager.decryptToFile(item.file, outputStream)
            } ?: throw IllegalStateException("Failed to write decrypted media to storage")

            // Remove from vault now that it's unhidden
            folderManager.setItemFolder(item.file.name, null)
            item.file.delete()
            refreshItems(item.isDecoy)

            insertedUri
        }
    }

    /**
     * Batch "Unhide All": Restores all files back to public storage.
     */
    suspend fun unhideAllToGallery(isDecoy: Boolean = false): Int = withContext(Dispatchers.IO) {
        val items = if (isDecoy) decoyDir.listFiles() else vaultDir.listFiles()
        var restoredCount = 0
        items?.forEach { file ->
            if (file.name.endsWith(".enc")) {
                val mediaType = when {
                    file.name.contains("_video_") -> MediaType.VIDEO
                    file.name.contains("_doc_") -> MediaType.DOCUMENT
                    file.name.contains("_audio_") -> MediaType.AUDIO
                    file.name.contains("_file_") -> MediaType.FILE
                    else -> MediaType.IMAGE
                }
                val originalName = file.name
                    .substringAfter("_image_")
                    .substringAfter("_video_")
                    .substringAfter("_doc_")
                    .substringAfter("_audio_")
                    .substringAfter("_file_")
                    .substringBeforeLast(".enc")

                val item = VaultMediaItem(
                    id = file.name,
                    file = file,
                    originalName = if (originalName.isNotBlank()) originalName else file.name.substringBeforeLast(".enc"),
                    mediaType = mediaType,
                    sizeBytes = file.length(),
                    timestamp = file.lastModified(),
                    isDecoy = isDecoy,
                    isTrash = false
                )
                if (unhideToGallery(item).isSuccess) {
                    restoredCount++
                }
            }
        }
        refreshItems(isDecoy)
        restoredCount
    }

    /**
     * Empties the Recycle Bin permanently.
     */
    suspend fun emptyTrash() = withContext(Dispatchers.IO) {
        trashDir.listFiles()?.forEach {
            folderManager.setItemFolder(it.name, null)
            it.delete()
        }
        refreshItems(false)
    }

    /**
     * Computes storage breakdown statistics for Settings.
     */
    fun getStorageStats(): VaultStorageStats {
        val photos = _vaultItems.value.filter { it.mediaType == MediaType.IMAGE }
        val videos = _vaultItems.value.filter { it.mediaType == MediaType.VIDEO }
        val docs = _vaultItems.value.filter { it.mediaType == MediaType.DOCUMENT || it.mediaType == MediaType.FILE || it.mediaType == MediaType.AUDIO }
        val trash = _trashItems.value

        val photosBytes = photos.sumOf { it.sizeBytes }
        val videosBytes = videos.sumOf { it.sizeBytes }
        val docsBytes = docs.sumOf { it.sizeBytes }
        val trashBytes = trash.sumOf { it.sizeBytes }

        val freeSpaceBytes = context.filesDir.freeSpace

        return VaultStorageStats(
            photosBytes = photosBytes,
            photosCount = photos.size,
            videosBytes = videosBytes,
            videosCount = videos.size,
            docsBytes = docsBytes,
            docsCount = docs.size,
            trashBytes = trashBytes,
            trashCount = trash.size,
            freeSpaceBytes = freeSpaceBytes
        )
    }
}

data class VaultStorageStats(
    val photosBytes: Long,
    val photosCount: Int,
    val videosBytes: Long,
    val videosCount: Int,
    val docsBytes: Long,
    val docsCount: Int,
    val trashBytes: Long,
    val trashCount: Int,
    val freeSpaceBytes: Long
)
