package com.jimeng.notes

import kotlinx.serialization.Serializable

@Serializable
data class Span(
    val text: String,
    val bold: Boolean = false,
    val italic: Boolean = false
)

@Serializable
data class Block(
    val type: String,                 // "heading" | "paragraph" | "image"
    val level: Int = 0,               // heading 级别 1..6
    val spans: List<Span> = emptyList(),
    val imagePath: String? = null
) {
    fun plainText(): String = spans.joinToString("") { it.text }
}

@Serializable
data class Note(
    val id: String,
    val title: String,
    val blocks: List<Block>,
    val createdAt: Long,
    val updatedAt: Long
)

// ───────────────────────── 标题/摘要工具 ─────────────────────────

/**
 * 智能标题截断：多句文本取第一句（首句过短如"嗯。"除外）；
 * 短文本原样保留（与正文首块精确匹配便于去重）；
 * 超长时尽量在空白处断开（不切碎英文/URL），省略号收尾。
 */
fun smartTitle(raw: String, maxLen: Int = 32): String {
    val t = raw.trim().replace('\n', ' ')
    if (t.isEmpty()) return ""
    val end = t.indexOfFirst { it in "。！？!?；;" }
    if (end >= 3 && end < t.length - 1) return t.substring(0, end + 1).trim()
    if (t.length <= maxLen) return t
    val prefix = t.substring(0, maxLen)
    val cut = prefix.lastIndexOf(' ')
    val base = if (cut > maxLen / 2) prefix.substring(0, cut) else prefix
    return base.trimEnd() + "…"
}

/** 标题核心（去掉省略号），用于正文去重比较 */
val Note.titleCore: String get() = title.trim().removeSuffix("…").trim()

/** 去掉块文本开头的空白与 prefix（按 span 逐个扣减，保留粗斜体） */
fun Block.trimPrefix(prefix: String): Block {
    var remainWs = -1   // -1 表示先跳过前导空白
    var remain = prefix.length
    val out = mutableListOf<Span>()
    for (s in spans) {
        var text = s.text
        if (remainWs == -1) {
            text = text.trimStart(' ', '\t', '\n', '　')
            if (text.isEmpty()) continue
            remainWs = 0
        }
        if (remain > 0) {
            if (text.length <= remain) { remain -= text.length; continue }
            out.add(Span(text.substring(remain), s.bold, s.italic))
            remain = 0
        } else out.add(Span(text, s.bold, s.italic))
    }
    // 去掉残余的前导标点
    while (out.isNotEmpty()) {
        val first = out[0].text.trimStart('：', ':', '，', ',', '、', '。', '.', ' ')
        if (first.isEmpty()) out.removeAt(0)
        else { out[0] = out[0].copy(text = first); break }
    }
    return Block(type, level, out, imagePath)
}

/** 列表卡片摘要：跳过与标题重复的块；首块若以标题开头则去掉重复前缀 */
fun Note.previewText(): String {
    val core = titleCore
    val parts = mutableListOf<String>()
    for ((i, b) in blocks.withIndex()) {
        if (b.type == "image") continue
        val t = b.plainText().trim()
        if (t.isEmpty()) continue
        if (t == title.trim() || t == core) continue
        val shown = if (i == 0 && core.isNotBlank() && t.startsWith(core)) {
            t.removePrefix(core).trimStart('：', ':', '，', ',', '、', '。', '.', ' ', '　')
        } else t
        if (shown.isNotEmpty()) parts.add(shown)
    }
    return parts.joinToString(" ").take(90)
}
