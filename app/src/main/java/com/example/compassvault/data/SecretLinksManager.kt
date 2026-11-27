package com.example.compassvault.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * SecretLinksManager securely persists private web links, bookmarks,
 * and confidential account notes inside the vault's private sandbox.
 */
class SecretLinksManager(context: Context) {

    private val dataDir = File(context.filesDir, "metadata").apply { mkdirs() }
    private val linksFile = File(dataDir, "secret_links.json")

    fun getLinks(): List<VaultSecretLink> {
        if (!linksFile.exists()) return emptyList()
        return try {
            val content = linksFile.readText()
            val jsonArray = JSONArray(content)
            val list = mutableListOf<VaultSecretLink>()
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.getJSONObject(i)
                list.add(
                    VaultSecretLink(
                        id = obj.getString("id"),
                        title = obj.getString("title"),
                        url = obj.getString("url"),
                        notes = obj.optString("notes", ""),
                        timestamp = obj.optLong("timestamp", System.currentTimeMillis())
                    )
                )
            }
            list.sortedByDescending { it.timestamp }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun addLink(title: String, url: String, notes: String): VaultSecretLink {
        var formattedUrl = url.trim()
        if (!formattedUrl.startsWith("http://") && !formattedUrl.startsWith("https://")) {
            formattedUrl = "https://$formattedUrl"
        }

        val link = VaultSecretLink(
            id = UUID.randomUUID().toString(),
            title = if (title.isBlank()) formattedUrl else title.trim(),
            url = formattedUrl,
            notes = notes.trim(),
            timestamp = System.currentTimeMillis()
        )
        val list = getLinks().toMutableList()
        list.add(0, link)
        saveLinks(list)
        return link
    }

    fun updateLink(link: VaultSecretLink) {
        val list = getLinks().map { if (it.id == link.id) link else it }
        saveLinks(list)
    }

    fun deleteLink(linkId: String) {
        val list = getLinks().filter { it.id != linkId }
        saveLinks(list)
    }

    private fun saveLinks(links: List<VaultSecretLink>) {
        val jsonArray = JSONArray()
        links.forEach { link ->
            val obj = JSONObject().apply {
                put("id", link.id)
                put("title", link.title)
                put("url", link.url)
                put("notes", link.notes)
                put("timestamp", link.timestamp)
            }
            jsonArray.put(obj)
        }
        linksFile.writeText(jsonArray.toString())
    }
}
