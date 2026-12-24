package com.delphi.delphitools.tools.turbonerd

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class SavedRecipe(val id: String, val text: String, val saved: Long)

/** dt-ios RecipeShelf: recipes saved in the app, newest first, in [file]. Reads and writes on the calling thread. */
class RecipeShelf(private val file: File) {
    var recipes: List<SavedRecipe> = load()
        private set

    private fun load(): List<SavedRecipe> {
        if (!file.exists()) return emptyList()
        return runCatching {
            val list = JSONArray(file.readText())
            List(list.length()) { index -> list.getJSONObject(index).run { SavedRecipe(getString("id"), getString("text"), getLong("saved")) } }
        }.getOrElse {
            // keep unreadable file aside
            file.renameTo(File(file.parentFile, "${file.nameWithoutExtension}.unreadable-${System.currentTimeMillis()}.json"))
            emptyList()
        }
    }

    /** Replaces the recipe with [id], or adds one; null when the file could not be written. */
    fun save(text: String, id: String?): String? {
        val entry = SavedRecipe(id ?: UUID.randomUUID().toString(), text, System.currentTimeMillis())
        return entry.id.takeIf { write(listOf(entry) + recipes.filter { it.id != entry.id }) }
    }

    fun delete(id: String) = write(recipes.filter { it.id != id })

    private fun write(next: List<SavedRecipe>): Boolean {
        val list = JSONArray(next.map { JSONObject().put("id", it.id).put("text", it.text).put("saved", it.saved) })
        val draft = File(file.parentFile, file.name + ".tmp")
        val written = try {
            file.parentFile?.mkdirs()
            draft.writeText(list.toString())
            draft.renameTo(file)
        } catch (_: IOException) {
            false
        }
        if (written) recipes = next
        return written
    }
}
