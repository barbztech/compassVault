package com.example.compassvault.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * FolderManager handles custom albums and category folders for Media and Documents.
 * Persists folder structures safely in internal app storage.
 */
class FolderManager(context: Context) {

    private val dataDir = File(context.filesDir, "metadata").apply { mkdirs() }
    private val foldersFile = File(dataDir, "folders.json")
    private val itemFoldersFile = File(dataDir, "item_folders.json")

    /**
     * Retrieves all user folders for a given category ("MEDIA" or "DOCUMENT").
     */
    fun getFolders(category: String): List<VaultFolder> {
        if (!foldersFile.exists()) return emptyList()
        return try {
            val content = foldersFile.readText()
            val jsonArray = JSONArray(content)
            val list = mutableListOf<VaultFolder>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                val cat = obj.optString("category", "MEDIA")
                if (cat == category) {
                    list.add(
                        VaultFolder(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            category = cat,
                            timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                        )
                    )
                }
            }
            list.sortedBy { it.name.lowercase() }
        } catch (e: Exception) {
            emptyList()
        }
    }

    /**
     * Creates a new folder for media or documents.
     */
    fun createFolder(name: String, category: String): VaultFolder {
        val folder = VaultFolder(
            id = UUID.randomUUID().toString(),
            name = name.trim(),
            category = category,
            timestamp = System.currentTimeMillis()
        )
        val allFolders = getAllFolders().toMutableList()
        allFolders.add(folder)
        saveFolders(allFolders)
        return folder
    }

    /**
     * Deletes a folder and unassigns all items inside it.
     */
    fun deleteFolder(folderId: String) {
        val allFolders = getAllFolders().filter { it.id != folderId }
        saveFolders(allFolders)

        // Clear assignments
        val mapping = getItemFolderMapping().toMutableMap()
        val toRemove = mapping.filterValues { it == folderId }.keys
        toRemove.forEach { mapping.remove(it) }
        saveItemFolderMapping(mapping)
    }

    /**
     * Assigns or unassigns an item to a folder.
     */
    fun setItemFolder(itemId: String, folderId: String?) {
        val mapping = getItemFolderMapping().toMutableMap()
        if (folderId == null) {
            mapping.remove(itemId)
        } else {
            mapping[itemId] = folderId
        }
        saveItemFolderMapping(mapping)
    }

    /**
     * Returns the folder ID an item belongs to, or null if unassigned.
     */
    fun getFolderForItem(itemId: String): String? {
        return getItemFolderMapping()[itemId]
    }

    private fun getAllFolders(): List<VaultFolder> {
        if (!foldersFile.exists()) return emptyList()
        return try {
            val content = foldersFile.readText()
            val jsonArray = JSONArray(content)
            val list = mutableListOf<VaultFolder>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    VaultFolder(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        category = obj.optString("category", "MEDIA"),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveFolders(folders: List<VaultFolder>) {
        val jsonArray = JSONArray()
        folders.forEach { folder ->
            val obj = JSONObject().apply {
                put("id", folder.id)
                put("name", folder.name)
                put("category", folder.category)
                put("timestamp", folder.timestamp)
            }
            jsonArray.put(obj)
        }
        foldersFile.writeText(jsonArray.toString())
    }

    private fun getItemFolderMapping(): Map<String, String> {
        if (!itemFoldersFile.exists()) return emptyMap()
        return try {
            val content = itemFoldersFile.readText()
            val obj = JSONObject(content)
            val map = mutableMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = obj.getString(key)
            }
            map
        } catch (e: Exception) {
            emptyMap()
        }
    }

    private fun saveItemFolderMapping(mapping: Map<String, String>) {
        val obj = JSONObject()
        mapping.forEach { (k, v) -> obj.put(k, v) }
        itemFoldersFile.writeText(obj.toString())
    }
}
