package com.jimeng.notes

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// ───────────────────────── 编辑态模型 ─────────────────────────

/** 可编辑文本块：样式按字符存（BooleanArray），渲染时合成 AnnotatedString */
class TextBlock(type0: String, level0: Int, text0: String, spans0: List<Span>) {
    var type by mutableStateOf(type0)
    var level by mutableStateOf(level0)
    var value by mutableStateOf(TextFieldValue(text0))
    var boldArr: BooleanArray
    var italArr: BooleanArray

    init {
        val n = text0.length
        boldArr = BooleanArray(n)
        italArr = BooleanArray(n)
        // 按顺序把 spans 铺回全文
        var pos = 0
        for (s in spans0) {
            for (i in s.text.indices) {
                val p = pos + i
                if (p < n) {
                    boldArr[p] = s.bold
                    italArr[p] = s.italic
                }
            }
            pos += s.text.length
        }
        value = TextFieldValue(annotate(text0, boldArr, italArr))
    }
}

sealed class EditBlock {
    class Text(val tb: TextBlock) : EditBlock()
    class Image(val path: String) : EditBlock()
}

// ── 前一步/后一步：整篇快照（标题+全部块+样式） ──
private class SnapBlock(
    val type: String,
    val level: Int,
    val value: TextFieldValue,
    val bold: BooleanArray,
    val ital: BooleanArray,
    val path: String?
)

private class EditSnap(val title: TextFieldValue, val blocks: List<SnapBlock>)

private fun annotate(text: String, bold: BooleanArray, ital: BooleanArray) = buildAnnotatedString {
    append(text)
    var i = 0
    while (i < text.length) {
        val b = bold.getOrElse(i) { false }
        val it = ital.getOrElse(i) { false }
        var j = i + 1
        while (j < text.length && bold.getOrElse(j) { false } == b && ital.getOrElse(j) { false } == it) j++
        if (b || it) {
            addStyle(
                SpanStyle(
                    fontWeight = if (b) FontWeight.Bold else FontWeight.Normal,
                    fontStyle = if (it) FontStyle.Italic else FontStyle.Normal
                ), i, j
            )
        }
        i = j
    }
}

private fun spansFrom(text: String, b: BooleanArray, it: BooleanArray): List<Span> {
    val out = mutableListOf<Span>()
    var k = 0
    while (k < text.length) {
        val bb = b.getOrElse(k) { false }
        val ii = it.getOrElse(k) { false }
        var j = k + 1
        while (j < text.length && b.getOrElse(j) { false } == bb && it.getOrElse(j) { false } == ii) j++
        out.add(Span(text.substring(k, j), bb, ii))
        k = j
    }
    return out
}

/** 文本变化：按前后缀 diff 出编辑区，样式数组跟随移动，插入字符继承前一字符样式 */
private fun onTextChange(tb: TextBlock, nv: TextFieldValue) {
    val old = tb.value.text
    val new = nv.text
    if (old == new) {
        tb.value = nv.copy(annotatedString = annotate(new, tb.boldArr, tb.italArr))
        return
    }
    var p = 0
    while (p < old.length && p < new.length && old[p] == new[p]) p++
    var s = 0
    while (s < old.length - p && s < new.length - p && old[old.length - 1 - s] == new[new.length - 1 - s]) s++
    val editStart = p
    val editEnd = old.length - s
    val insertLen = new.length - s - p

    val oldB = tb.boldArr
    val oldI = tb.italArr
    val inheritB = if (editStart > 0) oldB.getOrElse(editStart - 1) { false } else oldB.getOrElse(editStart) { false }
    val inheritI = if (editStart > 0) oldI.getOrElse(editStart - 1) { false } else oldI.getOrElse(editStart) { false }

    val nb = BooleanArray(new.length)
    val ni = BooleanArray(new.length)
    for (i in 0 until p) { nb[i] = oldB.getOrElse(i) { false }; ni[i] = oldI.getOrElse(i) { false } }
    for (i in 0 until insertLen) { nb[p + i] = inheritB; ni[p + i] = inheritI }
    for (i in editEnd until old.length) {
        val dst = p + insertLen + (i - editEnd)
        if (dst < new.length) { nb[dst] = oldB.getOrElse(i) { false }; ni[dst] = oldI.getOrElse(i) { false } }
    }
    tb.boldArr = nb
    tb.italArr = ni
    tb.value = nv.copy(annotatedString = annotate(new, nb, ni))
}

/** 加粗/斜体切换：有选区作用于选区，无选区作用于整块 */
private fun toggleStyle(tb: TextBlock, bold: Boolean?, italic: Boolean?) {
    val sel = tb.value.selection
    val a = minOf(sel.start, sel.end)
    val b = maxOf(sel.start, sel.end)
    val n = tb.value.text.length
    if (n == 0) return
    val nb = tb.boldArr.copyOf()
    val ni = tb.italArr.copyOf()

    fun toggle(arr: BooleanArray, from: Int, to: Int) {
        if (from >= to) return
        val all = (from until to).all { arr.getOrElse(it) { false } }
        for (i in from until to) arr[i] = !all
    }

    if (bold != null) toggle(nb, if (a == b) 0 else a, if (a == b) n else b)
    if (italic != null) toggle(ni, if (a == b) 0 else a, if (a == b) n else b)

    tb.boldArr = nb
    tb.italArr = ni
    tb.value = tb.value.copy(annotatedString = annotate(tb.value.text, nb, ni))
}

// ───────────────────────── 编辑器界面 ─────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteEditor(note: Note, isNew: Boolean, onDone: (Note) -> Unit) {
    val context = LocalContext.current
    var title by remember(note.id) { mutableStateOf(TextFieldValue(note.title)) }
    val blocks = remember(note.id) {
        val list = mutableStateListOf<EditBlock>()
        if (isNew || note.blocks.isEmpty()) {
            list.add(EditBlock.Text(TextBlock("paragraph", 0, "", emptyList())))
        } else {
            for (b in note.blocks) {
                when (b.type) {
                    "image" -> b.imagePath?.let { list.add(EditBlock.Image(it)) }
                    else -> list.add(EditBlock.Text(TextBlock(b.type, b.level, b.plainText(), b.spans)))
                }
            }
        }
        list
    }
    var focusIndex by remember(note.id) { mutableStateOf(0) }

    // ── 前一步/后一步（撤销/重做）：快照栈 + 连续输入合并（一次输入突发算一步） ──
    val undoStack = remember(note.id) { mutableStateListOf<EditSnap>() }
    val redoStack = remember(note.id) { mutableStateListOf<EditSnap>() }
    var lastChangeAt by remember(note.id) { mutableStateOf(0L) }

    fun snapshot(): EditSnap = EditSnap(
        TextFieldValue(title.text, title.selection),
        blocks.map {
            when (it) {
                is EditBlock.Image -> SnapBlock("image", 0, TextFieldValue(""), BooleanArray(0), BooleanArray(0), it.path)
                is EditBlock.Text -> SnapBlock(
                    it.tb.type, it.tb.level,
                    TextFieldValue(it.tb.value.text, it.tb.value.selection),
                    it.tb.boldArr.copyOf(), it.tb.italArr.copyOf(), null
                )
            }
        }
    )

    fun restore(s: EditSnap) {
        title = s.title.copy(annotatedString = androidx.compose.ui.text.AnnotatedString(s.title.text))
        blocks.clear()
        for (b in s.blocks) {
            if (b.type == "image") {
                b.path?.let { blocks.add(EditBlock.Image(it)) }
            } else {
                val tb = TextBlock(b.type, b.level, b.value.text, spansFrom(b.value.text, b.bold, b.ital))
                tb.value = b.value.copy(annotatedString = annotate(b.value.text, tb.boldArr, tb.italArr))
                blocks.add(EditBlock.Text(tb))
            }
        }
        focusIndex = focusIndex.coerceIn(0, (blocks.size - 1).coerceAtLeast(0))
        lastChangeAt = System.currentTimeMillis()
    }

    /** 变更前调用：force=true 用于离散操作（样式/增删块/插图），打字按 900ms 突发合并 */
    fun pushHistory(force: Boolean) {
        val now = System.currentTimeMillis()
        if (!force && now - lastChangeAt < 900) { lastChangeAt = now; return }
        undoStack.add(snapshot())
        if (undoStack.size > 60) undoStack.removeAt(0)
        redoStack.clear()
        lastChangeAt = now
    }

    fun undo() {
        if (undoStack.isEmpty()) return
        redoStack.add(snapshot())
        restore(undoStack.removeAt(undoStack.lastIndex))
    }

    fun redo() {
        if (redoStack.isEmpty()) return
        undoStack.add(snapshot())
        restore(redoStack.removeAt(redoStack.lastIndex))
    }

    // 图片选择器：调起系统相册（可浏览全部相册），免存储权限，返回临时 URI 授权
    val imgPicker = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            val uri = result.data?.data
            if (uri != null) {
                runCatching {
                    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                        ?: return@runCatching
                    val mime = context.contentResolver.getType(uri) ?: ""
                    val ext = when {
                        mime.contains("jpeg") || mime.contains("jpg") -> "jpg"
                        mime.contains("webp") -> "webp"
                        else -> "png"
                    }
                    val path = NoteRepository.saveImageBytes(context, note.id, bytes, ext)
                    pushHistory(true)
                    blocks.add(minOf(focusIndex + 1, blocks.size), EditBlock.Image(path))
                }.onFailure {
                    android.widget.Toast.makeText(context, "插图失败：${it.message}", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun save(): Note {
        val outBlocks = mutableListOf<Block>()
        for (b in blocks) {
            when (b) {
                is EditBlock.Image -> outBlocks.add(Block("image", imagePath = b.path))
                is EditBlock.Text -> {
                    val t = b.tb.value.text
                    if (t.isBlank()) continue
                    outBlocks.add(Block(b.tb.type, b.tb.level, spansFrom(t, b.tb.boldArr, b.tb.italArr)))
                }
            }
        }
        if (outBlocks.isEmpty()) outBlocks.add(Block("paragraph", spans = listOf(Span(""))))
        val t = title.text.trim().ifBlank {
            smartTitle(outBlocks.firstOrNull { it.plainText().isNotBlank() }?.plainText() ?: "").ifBlank { "未命名便签" }
        }
        val saved = note.copy(
            title = t,
            blocks = outBlocks,
            updatedAt = System.currentTimeMillis()
        )
        NoteRepository.saveNote(context, saved)
        return saved
    }

    Box(Modifier.fillMaxSize().background(SunsetSkyGradient)) {
        Scaffold(
            containerColor = Color.Transparent,
            modifier = Modifier.imePadding(),
            topBar = {
                TopAppBar(
                    title = {
                        Text(if (isNew) "新建便签" else "编辑便签", fontSize = 16.sp, color = SunsetInk, fontWeight = FontWeight.Medium)
                    },
                    navigationIcon = {
                        TextButton(onClick = { onDone(save()) }) {
                            Text("← 返回", color = SunsetDeepPurple, fontWeight = FontWeight.Medium)
                        }
                    },
                    actions = {
                        // 前一步 / 后一步（撤销/重做）
                        HistoryChip("↶ 前一步", enabled = undoStack.isNotEmpty()) { undo() }
                        Spacer(Modifier.width(6.dp))
                        HistoryChip("后一步 ↷", enabled = redoStack.isNotEmpty()) { redo() }
                        Spacer(Modifier.width(6.dp))
                        Surface(
                            onClick = { onDone(save()) },
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Transparent,
                            shadowElevation = 6.dp,
                            modifier = Modifier.padding(end = 16.dp)
                        ) {
                            Box(
                                Modifier.background(SunsetButtonGradient, RoundedCornerShape(20.dp))
                                    .padding(horizontal = 18.dp, vertical = 9.dp)
                            ) {
                                Text("完成", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            },
            bottomBar = {
                EditorToolbar(
                    current = blocks.getOrNull(focusIndex) as? EditBlock.Text,
                    onHeading = { lvl ->
                        (blocks.getOrNull(focusIndex) as? EditBlock.Text)?.let {
                            pushHistory(true)
                            it.tb.type = if (lvl == 0) "paragraph" else "heading"
                            it.tb.level = lvl
                        }
                    },
                    onBold = { (blocks.getOrNull(focusIndex) as? EditBlock.Text)?.let { pushHistory(true); toggleStyle(it.tb, true, null) } },
                    onItalic = { (blocks.getOrNull(focusIndex) as? EditBlock.Text)?.let { pushHistory(true); toggleStyle(it.tb, null, true) } },
                    onImage = {
                        // 系统相册 ACTION_PICK：全部相册可浏览
                        val pick = Intent(Intent.ACTION_PICK).apply {
                            type = "image/*"
                        }
                        imgPicker.launch(pick)
                    },
                    onAddBlock = {
                        pushHistory(true)
                        blocks.add(focusIndex + 1, EditBlock.Text(TextBlock("paragraph", 0, "", emptyList())))
                    },
                    onDeleteBlock = {
                        if (blocks.size > 1 && focusIndex in blocks.indices) {
                            pushHistory(true)
                            blocks.removeAt(focusIndex)
                            focusIndex = (focusIndex - 1).coerceAtLeast(0)
                        }
                    }
                )
            }
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
            ) {
                Spacer(Modifier.height(6.dp))
                // 标题
                BasicTextField(
                    value = title,
                    onValueChange = { pushHistory(false); title = it },
                    textStyle = TextStyle(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        brush = SunsetTitleGradient
                    ),
                    cursorBrush = SolidColor(SunsetPink),
                    modifier = Modifier.fillMaxWidth(),
                    decorationBox = { inner ->
                        if (title.text.isEmpty()) {
                            Text("标题", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = SunsetPeach.copy(alpha = 0.5f))
                        }
                        inner()
                    }
                )
                Spacer(Modifier.height(12.dp))

                blocks.forEachIndexed { idx, block ->
                    when (block) {
                        is EditBlock.Image -> {
                            Box(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                                val bmp = remember(block.path) { BitmapFactory.decodeFile(block.path) }
                                bmp?.let {
                                    Image(
                                        it.asImageBitmap(), contentDescription = null,
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier.fillMaxWidth().shadow(4.dp, RoundedCornerShape(16.dp)).clip(RoundedCornerShape(16.dp))
                                    )
                                }
                                // 图片删除角标
                                Box(
                                    Modifier.align(Alignment.TopEnd).padding(8.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(Color.Black.copy(alpha = 0.45f))
                                        .clickable { pushHistory(true); blocks.removeAt(idx) }
                                        .padding(horizontal = 11.dp, vertical = 5.dp)
                                ) { Text("✕", color = Color.White, fontSize = 13.sp) }
                            }
                        }
                        is EditBlock.Text -> {
                            val tb = block.tb
                            val style = when {
                                tb.type == "heading" -> when (tb.level) {
                                    1 -> TextStyle(fontSize = 23.sp, fontWeight = FontWeight.Bold, color = SunsetDeepPurple)
                                    2 -> TextStyle(fontSize = 19.sp, fontWeight = FontWeight.Bold, color = SunsetDeepPurple)
                                    3 -> TextStyle(fontSize = 17.sp, fontWeight = FontWeight.Bold, color = SunsetDeepPurple)
                                    else -> TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold, color = SunsetDeepPurple)
                                }
                                else -> TextStyle(fontSize = 16.sp, color = SunsetInk)
                            }
                            BasicTextField(
                                value = tb.value,
                                onValueChange = { pushHistory(false); onTextChange(tb, it) },
                                textStyle = style,
                                cursorBrush = SolidColor(SunsetPink),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp)
                                    .onFocusChanged { if (it.isFocused) focusIndex = idx },
                                decorationBox = { inner ->
                                    if (tb.value.text.isEmpty()) {
                                        Text(
                                            when (tb.type) {
                                                "heading" -> "标题"
                                                else -> "正文…"
                                            },
                                            fontSize = style.fontSize,
                                            fontWeight = style.fontWeight,
                                            color = SunsetPeach.copy(alpha = 0.5f)
                                        )
                                    }
                                    inner()
                                }
                            )
                        }
                    }
                }
                Spacer(Modifier.height(32.dp))
            }
        }
    }
}

// ───────────────────────── 底部格式工具栏 ─────────────────────────

@Composable
private fun EditorToolbar(
    current: EditBlock.Text?,
    onHeading: (Int) -> Unit,
    onBold: () -> Unit,
    onItalic: () -> Unit,
    onImage: () -> Unit,
    onAddBlock: () -> Unit,
    onDeleteBlock: () -> Unit
) {
    Surface(color = Color(0xFFFBEFF5), shadowElevation = 12.dp) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Row(
                Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val isH = current?.tb?.type == "heading"
                ToolChip("H1", active = isH && current!!.tb.level == 1) { onHeading(1) }
                ToolChip("H2", active = isH && current!!.tb.level == 2) { onHeading(2) }
                ToolChip("H3", active = isH && current!!.tb.level == 3) { onHeading(3) }
                ToolChip("正文", active = current?.tb?.type != "heading") { onHeading(0) }
                Spacer(Modifier.width(10.dp))
                ToolChip("B", active = current?.let { selBold(it) } ?: false) { onBold() }
                ToolChip("I", active = current?.let { selItal(it) } ?: false) { onItalic() }
                Spacer(Modifier.width(10.dp))
                ToolChip("🖼 插图") { onImage() }
                ToolChip("＋段落") { onAddBlock() }
                ToolChip("✕ 删块") { onDeleteBlock() }
            }
        }
    }
}

private fun selBold(tb: EditBlock.Text): Boolean {
    val s = tb.tb.value.selection
    val a = minOf(s.start, s.end); val b = maxOf(s.start, s.end)
    return if (a == b) tb.tb.boldArr.getOrElse(a.coerceAtMost(tb.tb.value.text.length - 1)) { false }
    else (a until b).all { tb.tb.boldArr.getOrElse(it) { false } }
}

private fun selItal(tb: EditBlock.Text): Boolean {
    val s = tb.tb.value.selection
    val a = minOf(s.start, s.end); val b = maxOf(s.start, s.end)
    return if (a == b) tb.tb.italArr.getOrElse(a.coerceAtMost(tb.tb.value.text.length - 1)) { false }
    else (a until b).all { tb.tb.italArr.getOrElse(it) { false } }
}

/** 顶栏历史按钮：白底胶囊，不可用时变灰 */
@Composable
private fun HistoryChip(text: String, enabled: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = { if (enabled) onClick() },
        shape = RoundedCornerShape(16.dp),
        color = Color.White,
        shadowElevation = if (enabled) 3.dp else 0.dp,
        modifier = Modifier.alpha(if (enabled) 1f else 0.35f)
    ) {
        Box(Modifier.padding(horizontal = 10.dp, vertical = 7.dp)) {
            Text(text, color = SunsetDeepPurple, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun ToolChip(text: String, active: Boolean = false, onClick: () -> Unit) {
    val bg = if (active) Modifier.background(SunsetButtonGradient, RoundedCornerShape(12.dp))
    else Modifier.background(Color(0xFFF2E4EC), RoundedCornerShape(12.dp))
    Box(
        bg
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 8.dp)
    ) {
        Text(
            text,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) Color.White else SunsetDeepPurple
        )
    }
}
