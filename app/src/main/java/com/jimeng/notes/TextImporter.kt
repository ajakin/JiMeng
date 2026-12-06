package com.jimeng.notes

import android.content.Context
import android.net.Uri

/**
 * 纯文本 / Markdown 导入器（轻量解析：# 标题、**加粗**、*斜体*）。
 */
object TextImporter {

    fun importFromUri(context: Context, uri: Uri): Note {
        val text = if (uri.scheme == "file") {
            java.io.File(uri.path ?: throw IllegalArgumentException("无法读取文件"))
                .readText(Charsets.UTF_8)
        } else {
            context.contentResolver.openInputStream(uri)
                ?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: throw IllegalArgumentException("无法读取文件")
        }
        return importFromText(context, text)
    }

    fun importFromText(context: Context, text: String): Note {
        val noteId = NoteRepository.newId()
        val blocks = mutableListOf<Block>()

        text.lines().forEach { raw ->
            val line = raw.trimEnd()
            if (line.isBlank()) return@forEach
            val heading = Regex("^(#{1,6})\\s+(.*)").find(line)
            if (heading != null) {
                blocks.add(Block("heading", level = heading.groupValues[1].length, spans = parseSpans(heading.groupValues[2])))
            } else {
                blocks.add(Block("paragraph", spans = parseSpans(line)))
            }
        }

        val title = blocks.firstOrNull { it.type == "heading" }?.plainText()
            ?: blocks.firstOrNull { it.plainText().isNotBlank() }?.plainText()
            ?: "未命名便签"

        val now = System.currentTimeMillis()
        val note = Note(noteId, smartTitle(title).ifBlank { "未命名便签" }, blocks, now, now)
        NoteRepository.saveNote(context, note)
        return note
    }

    /** 解析 **加粗** 和 *斜体* */
    private fun parseSpans(s: String): List<Span> {
        val spans = mutableListOf<Span>()
        val re = Regex("(\\*\\*[^*]+\\*\\*|\\*[^*]+\\*)")
        var last = 0
        for (m in re.findAll(s)) {
            if (m.range.first > last) spans.add(Span(s.substring(last, m.range.first)))
            val t = m.value
            when {
                t.startsWith("**") -> spans.add(Span(t.removeSurrounding("**"), bold = true))
                else -> spans.add(Span(t.removeSurrounding("*"), italic = true))
            }
            last = m.range.last + 1
        }
        if (last < s.length) spans.add(Span(s.substring(last)))
        return spans.filter { it.text.isNotEmpty() }.ifEmpty { listOf(Span(s)) }
    }
}
