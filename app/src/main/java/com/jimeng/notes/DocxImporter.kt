package com.jimeng.notes

import android.content.Context
import android.net.Uri
import org.w3c.dom.Element
import java.io.File
import java.io.InputStream
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Word (.docx) 导入器 —— 保格式（标题层级/加粗/斜体）保图片。
 * docx 是 zip 包，直接解析 word/document.xml + rels，不依赖重型库。
 */
object DocxImporter {

    private const val W = "http://schemas.openxmlformats.org/wordprocessingml/2006/main"
    private const val A = "http://schemas.openxmlformats.org/drawingml/2006/main"
    private const val R = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

    fun importFromUri(context: Context, uri: Uri): Note {
        // file:// 路径直接读文件；content:// 走 ContentResolver
        if (uri.scheme == "file") {
            val path = uri.path ?: throw IllegalArgumentException("无法读取文件")
            return importFromFile(context, File(path))
        }
        val tmp = File.createTempFile("import", ".docx", context.cacheDir)
        try {
            context.contentResolver.openInputStream(uri)?.use { input: InputStream ->
                tmp.outputStream().use { input.copyTo(it) }
            } ?: throw IllegalArgumentException("无法读取文件")
            return importFromFile(context, tmp)
        } finally {
            tmp.delete()
        }
    }

    fun importFromFile(context: Context, file: File): Note {
        val noteId = NoteRepository.newId()
        val blocks = mutableListOf<Block>()

        ZipFile(file).use { zip ->
            // 1. 解析关系表 rId -> media 路径
            val rels = mutableMapOf<String, String>()
            zip.getEntry("word/_rels/document.xml.rels")?.let { entry ->
                val doc = parseXml(zip.getInputStream(entry))
                val nodes = doc.getElementsByTagName("Relationship")
                for (i in 0 until nodes.length) {
                    val e = nodes.item(i) as Element
                    rels[e.getAttribute("Id")] = e.getAttribute("Target")
                }
            }

            // 2. 解析正文
            val entry = zip.getEntry("word/document.xml")
                ?: throw IllegalArgumentException("不是有效的 Word 文档")
            val doc = parseXml(zip.getInputStream(entry))
            val paras = doc.getElementsByTagNameNS(W, "p")

            for (pi in 0 until paras.length) {
                val p = paras.item(pi) as Element
                val headingLevel = headingLevel(p)

                val spans = mutableListOf<Span>()
                val runs = p.getElementsByTagNameNS(W, "r")
                for (ri in 0 until runs.length) {
                    val run = runs.item(ri) as Element

                    // 图片
                    val blips = run.getElementsByTagNameNS(A, "blip")
                    for (bi in 0 until blips.length) {
                        val rid = (blips.item(bi) as Element).getAttributeNS(R, "embed")
                        val target = rels[rid] ?: continue
                        val imgEntryName = if (target.startsWith("word/")) target else "word/$target"
                        zip.getEntry(imgEntryName)?.let { imgEntry ->
                            val bytes = zip.getInputStream(imgEntry).use { it.readBytes() }
                            val ext = imgEntryName.substringAfterLast('.').lowercase()
                                .ifBlank { "png" }
                            val path = NoteRepository.saveImageBytes(context, noteId, bytes, ext)
                            // 图片单独成块，插在当前位置
                            if (spans.isNotEmpty()) {
                                blocks.add(Block("paragraph", spans = spans.toList()))
                                spans.clear()
                            }
                            blocks.add(Block("image", imagePath = path))
                        }
                    }

                    // 文本
                    val text = runText(run)
                    if (text.isNotEmpty()) {
                        spans.add(Span(text, isOn(run, "b"), isOn(run, "i")))
                    }
                }

                if (spans.isNotEmpty()) {
                    if (headingLevel > 0) {
                        blocks.add(Block("heading", level = headingLevel, spans = spans.toList()))
                    } else {
                        blocks.add(Block("paragraph", spans = spans.toList()))
                    }
                }
            }
        }

        // 标题：第一个标题块，否则第一个非空文本块
        val title = blocks.firstOrNull { it.type == "heading" && it.plainText().isNotBlank() }?.plainText()
            ?: blocks.firstOrNull { it.plainText().isNotBlank() }?.plainText()
            ?: "未命名便签"

        val now = System.currentTimeMillis()
        val note = Note(noteId, title.trim(), blocks, now, now)
        NoteRepository.saveNote(context, note)
        return note
    }

    private fun parseXml(stream: InputStream) =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true }
            .newDocumentBuilder().parse(stream)

    /** 段落标题级别：pStyle 为 HeadingN / 标题N / 数字 / title；返回 0 表示正文 */
    private fun headingLevel(p: Element): Int {
        val styles = p.getElementsByTagNameNS(W, "pStyle")
        if (styles.length == 0) return 0
        val v = (styles.item(0) as Element).getAttributeNS(W, "val")
            .ifBlank { (styles.item(0) as Element).getAttribute("w:val") }
        val n = when {
            v.matches(Regex("(?i)heading\\s*(\\d)")) ->
                Regex("(\\d)").find(v)!!.groupValues[1].toInt()
            v.matches(Regex("标题\\s*(\\d)")) ->
                Regex("(\\d)").find(v)!!.groupValues[1].toInt()
            v.matches(Regex("\\d")) -> v.toInt()
            v.equals("title", true) -> 1
            else -> 0
        }
        return n.coerceIn(0, 6)
    }

    /** run 内文本：<w:t> 文本 + <w:br>/<w:cr> 换行 + <w:tab> 制表符，清理 BOM/零宽字符 */
    private fun runText(run: Element): String {
        val sb = StringBuilder()
        val children = run.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            when (node.localName) {
                "t" -> sb.append(node.textContent)
                "br", "cr" -> sb.append("\n")
                "tab" -> sb.append("\t")
            }
        }
        return sb.toString().replace("﻿", "").replace("​", "")
    }

    /** run 是否开启某格式（<w:b/> 存在且未显式关闭） */
    private fun isOn(run: Element, tag: String): Boolean {
        val nodes = run.getElementsByTagNameNS(W, tag)
        if (nodes.length == 0) return false
        val el = nodes.item(0) as Element
        val v = el.getAttributeNS(W, "val").ifBlank { el.getAttribute("w:val") }
        return v.isBlank() || v == "1" || v.equals("true", true) || v.equals("on", true)
    }
}
