package com.example.compassvault.data

import java.io.File

enum class MediaType {
    IMAGE,
    VIDEO,
    DOCUMENT,
    AUDIO,
    FILE
}

/**
 * Data model representing a secure encrypted item inside the vault.
 * Supports photos, videos, PDFs, office documents, and audio recordings.
 */
data class VaultMediaItem(
    val id: String,
    val file: File,
    val originalName: String,
    val mediaType: MediaType,
    val sizeBytes: Long,
    val timestamp: Long,
    val isDecoy: Boolean = false,
    val isTrash: Boolean = false,
    val folderId: String? = null
)

/**
 * Data model for custom user-created folders / albums.
 */
data class VaultFolder(
    val id: String,
    val name: String,
    val category: String, // "MEDIA" or "DOCUMENT"
    val timestamp: Long = System.currentTimeMillis()
)

/**
 * Data model for secret bookmarks, links, and private notes.
 */
data class VaultSecretLink(
    val id: String,
    val title: String,
    val url: String,
    val notes: String = "",
    val timestamp: Long = System.currentTimeMillis()
)
