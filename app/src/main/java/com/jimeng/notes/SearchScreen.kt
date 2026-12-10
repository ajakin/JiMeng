package com.jimeng.notes

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ───────────────────────── 搜索数据 ─────────────────────────

data class SearchHit(
    val note: Note,
    val blockIndex: Int,
    val matchStart: Int,
    val matchEnd: Int
)

/** 跨便签全文检索（忽略大小写），每处命中一条 */
fun searchNotes(notes: List<Note>, query: String): List<SearchHit> {
    if (query.isBlank()) return emptyList()
    val q = query.lowercase()
    val hits = mutableListOf<SearchHit>()
    for (note in notes) {
        for ((idx, block) in note.blocks.withIndex()) {
            if (block.type == "image") continue
            val text = block.plainText()
            val lower = text.lowercase()
            var start = lower.indexOf(q)
            while (start >= 0) {
                hits.add(SearchHit(note, idx, start, start + q.length))
                start = lower.indexOf(q, start + q.length)
            }
        }
    }
    return hits
}

/** 命中片段：前后各留上下文 */
fun snippetFor(text: String, matchStart: Int, matchEnd: Int): Triple<String, Int, Int> {
    val pre = if (matchStart > 12) "…" + text.substring(matchStart - 12, matchStart) else text.substring(0, matchStart)
    val match = text.substring(matchStart, matchEnd)
    val post = if (text.length - matchEnd > 18) text.substring(matchEnd, matchEnd + 18) + "…" else text.substring(matchEnd)
    return Triple(pre + match + post, pre.length, pre.length + match.length)
}

/** 文本追加器：命中处高亮（暖色底+加粗） */
fun androidx.compose.ui.text.AnnotatedString.Builder.appendHighlighted(
    text: String,
    query: String,
    style: SpanStyle
) {
    if (query.isBlank()) {
        withStyle(style) { append(text) }
        return
    }
    val lower = text.lowercase()
    val q = query.lowercase()
    var i = 0
    while (true) {
        val idx = lower.indexOf(q, i)
        if (idx < 0) break
        if (idx > i) withStyle(style) { append(text.substring(i, idx)) }
        withStyle(
            style.copy(
                background = SunsetPeach.copy(alpha = 0.55f),
                fontWeight = FontWeight.Bold
            )
        ) { append(text.substring(idx, idx + q.length)) }
        i = idx + q.length
    }
    if (i < text.length) withStyle(style) { append(text.substring(i)) }
}

/** 正文 URL 识别：http(s) 链接、www. 域名、带路径的裸域名（如 notes.coloros.com/s/xxx） */
private val BODY_URL_RE = Regex(
    "https?://[^\\s\"'<>，,；;]+|www\\.[\\w.-]+\\.[a-z]{2,}[^\\s\"'<>，,；;]*|(?:[\\w-]+\\.)+[a-z]{2,}/[^\\s\"'<>，,；;]*",
    RegexOption.IGNORE_CASE
)

/**
 * 正文富文本追加器：URL 渲染为可点击链接（蓝色下划线，注解 tag=URL）
 * 且保持搜索命中高亮。与 Text 的点击偏移检测配合实现跳转。
 */
fun androidx.compose.ui.text.AnnotatedString.Builder.appendRichText(
    text: String,
    query: String,
    style: SpanStyle
) {
    var last = 0
    for (m in BODY_URL_RE.findAll(text)) {
        if (m.range.first > last) appendHighlighted(text.substring(last, m.range.first), query, style)
        // 去掉尾部标点，避免把句号/逗号吃进链接
        val url = m.value.trimEnd('.', '。', '，', ',', ')', '）', ';', '；')
        if (url.isNotEmpty()) {
            val href = if (url.startsWith("http", true)) url else "https://$url"
            val linkStyle = style.copy(
                color = androidx.compose.ui.graphics.Color(0xFF2E6BE6),
                textDecoration = androidx.compose.ui.text.style.TextDecoration.Underline
            )
            pushStringAnnotation("URL", href)
            appendHighlighted(url, query, linkStyle)
            pop()
        }
        last = m.range.first + url.length
    }
    if (last < text.length) appendHighlighted(text.substring(last), query, style)
}

// ───────────────────────── 搜索界面 ─────────────────────────

@Composable
fun SearchScreen(
    notes: List<Note>,
    onOpen: (note: Note, blockIndex: Int, query: String) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val hits = remember(notes, query) { searchNotes(notes, query) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    Box(Modifier.fillMaxSize().background(SunsetSkyGradient)) {
        Column(Modifier.fillMaxSize().padding(horizontal = 20.dp)) {
            Spacer(Modifier.height(24.dp))

            // 搜索框 + 取消
            Row(verticalAlignment = Alignment.CenterVertically) {
                Card(
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = PaletteSurface),
                    elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("🔍", fontSize = 15.sp)
                        Spacer(Modifier.width(8.dp))
                        Box(Modifier.weight(1f)) {
                            if (query.isEmpty()) {
                                Text("搜索便签内容…", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            BasicTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                textStyle = TextStyle(fontSize = 15.sp, color = SunsetInk),
                                cursorBrush = SolidColor(SunsetPink),
                                modifier = Modifier.fillMaxWidth().focusRequester(focus)
                            )
                        }
                        if (query.isNotEmpty()) {
                            Text(
                                "✕",
                                fontSize = 14.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable { query = "" }
                                    .padding(6.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.width(12.dp))
                TextButton(onClick = onBack) {
                    Text("取消", color = SunsetDeepPurple, fontWeight = FontWeight.Medium, fontSize = 15.sp)
                }
            }

            Spacer(Modifier.height(18.dp))

            when {
                query.isBlank() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("🌤", fontSize = 48.sp)
                            Spacer(Modifier.height(10.dp))
                            Text("输入关键词，快速定位", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(4.dp))
                            Text("支持全文检索，点击结果直达位置", fontSize = 12.sp, color = MaterialTheme.colorScheme.outline)
                        }
                    }
                }
                hits.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("🔍", fontSize = 48.sp)
                            Spacer(Modifier.height(10.dp))
                            Text("没有找到「$query」", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
                else -> {
                    Text(
                        "找到 ${hits.size} 处",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(10.dp))
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 40.dp)
                    ) {
                        items(hits) { hit ->
                            SearchHitCard(hit, query) { onOpen(hit.note, hit.blockIndex, query) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchHitCard(hit: SearchHit, query: String, onClick: () -> Unit) {
    val text = hit.note.blocks[hit.blockIndex].plainText()
    val (snippet, s, e) = snippetFor(text, hit.matchStart, hit.matchEnd)
    Card(
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = PaletteSurface.copy(alpha = 0.88f)),
        elevation = CardDefaults.cardElevation(defaultElevation = 3.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    hit.note.title,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = SunsetDeepPurple,
                    maxLines = 1,
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                buildAnnotatedString {
                    append(snippet.substring(0, s))
                    withStyle(SpanStyle(background = SunsetPeach.copy(alpha = 0.55f), fontWeight = FontWeight.Bold)) {
                        append(snippet.substring(s, e))
                    }
                    append(snippet.substring(e))
                },
                fontSize = 14.sp,
                lineHeight = 22.sp,
                color = SunsetInk
            )
        }
    }
}
