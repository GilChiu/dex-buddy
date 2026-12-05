package dev.dexbuddy.client.phone

import com.google.gson.GsonBuilder
import com.google.gson.reflect.TypeToken
import dev.dexbuddy.client.DexBuddyClient
import net.fabricmc.loader.api.FabricLoader
import java.nio.file.Files

/**
 * The phone's Notes app: sticky notes the Trainer writes for themselves. Kept on this computer only
 * (config/dexbuddy-notes.json), the same in every world and server. One note can be pinned to the home screen.
 */
object Notes {
    class Note(
        var id: String = "",
        var title: String = "",
        var body: String = "",
        /** Index into [colors]. */
        var color: Int = 0,
        var pinned: Boolean = false,
        var updated: Long = 0,
    ) {
        val isBlank: Boolean get() = title.isBlank() && body.isBlank()
    }

    /** Sticky colors: yellow, pink, mint, blue, purple. */
    val colors = intArrayOf(0xFFFFE27A.toInt(), 0xFFFF8FB8.toInt(), 0xFF7FD8BE.toInt(), 0xFF8EC9FF.toInt(), 0xFFB9A2FF.toInt())

    const val MAX_TITLE = 40
    const val MAX_BODY = 600

    private val gson = GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create()
    private val path = FabricLoader.getInstance().configDir.resolve("dexbuddy-notes.json")
    private var loaded: MutableList<Note>? = null

    /** All notes: the pinned one first, then the most recently edited. */
    val all: List<Note> get() = list().sortedWith(compareByDescending<Note> { it.pinned }.thenByDescending { it.updated })

    val pinned: Note? get() = list().firstOrNull { it.pinned }

    private fun list(): MutableList<Note> = loaded ?: load().also { loaded = it }

    private fun load(): MutableList<Note> = try {
        if (Files.exists(path)) gson.fromJson<MutableList<Note>>(Files.readString(path), object : TypeToken<MutableList<Note>>() {}.type)
            ?.filterNotNull()?.toMutableList() ?: mutableListOf()
        else mutableListOf()
    } catch (e: Exception) {
        DexBuddyClient.LOG.warn("[dexbuddy] notes could not be read: {}", e.javaClass.simpleName)
        mutableListOf()
    }

    fun create(color: Int = 0): Note = Note(java.util.UUID.randomUUID().toString(), color = color.coerceIn(0, colors.size - 1), updated = System.currentTimeMillis())
        .also { list().add(it) }

    fun touch(n: Note) { n.updated = System.currentTimeMillis() }

    fun delete(n: Note) { list().removeAll { it.id == n.id }; save() }

    /** Pins [n] to the home screen (only one at a time), or unpins it. */
    fun setPinned(n: Note, on: Boolean) {
        if (on) list().forEach { it.pinned = false }
        n.pinned = on
        save(purge = false) // the note may still be empty while it's being written
    }

    /** Writes the file, first dropping notes left empty ([purge]). */
    fun save(purge: Boolean = true) {
        if (purge) list().removeAll { it.isBlank }
        try {
            Files.createDirectories(path.parent)
            Files.writeString(path, gson.toJson(list()))
        } catch (e: Exception) {
            DexBuddyClient.LOG.warn("[dexbuddy] notes could not be saved: {}", e.javaClass.simpleName)
        }
    }
}
