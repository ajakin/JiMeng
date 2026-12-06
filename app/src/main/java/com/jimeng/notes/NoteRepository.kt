package com.jimeng.notes

import android.content.Context
import android.net.Uri
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

object NoteRepository {
    private val json = Json { prettyPrint = true; ignoreUnknownKeys = true }

    private fun notesDir(context: Context) = File(context.filesDir, "notes").apply { mkdirs() }

    fun noteDir(context: Context, id: String) = File(notesDir(context), id).apply { mkdirs() }

    fun imageDir(context: Context, id: String) = File(noteDir(context, id), "images").apply { mkdirs() }

    fun listNotes(context: Context): List<Note> =
        notesDir(context).listFiles { f -> f.isDirectory }
            ?.mapNotNull { loadNote(context, it.name) }
            ?.sortedByDescending { it.updatedAt }
            ?: emptyList()

    fun loadNote(context: Context, id: String): Note? {
        val f = File(noteDir(context, id), "note.json")
        if (!f.exists()) return null
        return runCatching {
            json.decodeFromString(Note.serializer(), f.readText(Charsets.UTF_8))
        }.getOrNull()
    }

    /** 解析 note.json 文本（备份恢复校验用），失败返回 null */
    fun parseNote(text: String): Note? = runCatching {
        json.decodeFromString(Note.serializer(), text)
    }.getOrNull()

    fun saveNote(context: Context, note: Note) {
        File(noteDir(context, note.id), "note.json")
            .writeText(json.encodeToString(Note.serializer(), note), Charsets.UTF_8)
    }

    fun deleteNote(context: Context, id: String) {
        File(notesDir(context), id).deleteRecursively()
    }

    fun newId(): String = UUID.randomUUID().toString()

    fun saveImageBytes(context: Context, noteId: String, bytes: ByteArray, ext: String): String {
        val name = "img_${System.nanoTime()}.$ext"
        val f = File(imageDir(context, noteId), name)
        f.writeBytes(bytes)
        return f.absolutePath
    }
}
