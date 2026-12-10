package com.jimeng.notes

import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.*
import kotlin.math.absoluteValue
import kotlinx.coroutines.launch

// 渐变资源已迁至 Theme.kt（随主题动态切换）

/** 系统分享进来的载荷 */
sealed class SharePayload {
    data class Texts(val items: List<String>) : SharePayload()
    data class Files(val uris: List<Uri>) : SharePayload()
}

class MainActivity : ComponentActivity() {
    // 分享事件（带序号保证同一内容可重复触发）
    private val pendingShare = mutableStateOf<Pair<Int, SharePayload>?>(null)
    private var shareSeq = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        SettingsStore.load(this)   // 加载主题与字体设置
        consumeShare(intent)
        setContent {
            JimengTheme {
                JimengApp(
                    startImportUri = intent?.data,
                    startShare = pendingShare.value,
                    onShareConsumed = { pendingShare.value = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        consumeShare(intent)
    }

    private fun consumeShare(intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)?.trim()
                if (!text.isNullOrEmpty()) {
                    pendingShare.value = (++shareSeq) to SharePayload.Texts(listOf(text))
                } else intent.shareStream()?.let { uri ->
                    pendingShare.value = (++shareSeq) to SharePayload.Files(listOf(uri))
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val texts = intent.textList()
                val uris = intent.streamList()
                if (texts.isNotEmpty()) {
                    pendingShare.value = (++shareSeq) to SharePayload.Texts(texts)
                } else if (uris.isNotEmpty()) {
                    pendingShare.value = (++shareSeq) to SharePayload.Files(uris)
                }
            }
        }
    }

    private fun Intent.shareStream(): Uri? =
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        else @Suppress("DEPRECATION") getParcelableExtra(Intent.EXTRA_STREAM)

    @Suppress("DEPRECATION", "UNCHECKED_CAST")
    private fun Intent.streamList(): List<Uri> =
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java) ?: emptyList()
        else (getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: emptyList())

    @Suppress("DEPRECATION")
    private fun Intent.textList(): List<String> =
        when (val raw = getSerializableExtra(Intent.EXTRA_TEXT)) {
            is ArrayList<*> -> raw.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
            is Array<*> -> raw.mapNotNull { it?.toString()?.trim() }.filter { it.isNotEmpty() }
            else -> listOfNotNull(getStringExtra(Intent.EXTRA_TEXT)?.trim()).filter { it.isNotEmpty() }
        }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
fun JimengApp(
    startImportUri: Uri? = null,
    startShare: Pair<Int, SharePayload>? = null,
    onShareConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    var notes by remember { mutableStateOf(NoteRepository.listNotes(context)) }
    var viewing by remember { mutableStateOf<Note?>(null) }
    var editing by remember { mutableStateOf<Note?>(null) }
    var editingIsNew by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableStateOf(0) }
    var searching by remember { mutableStateOf(false) }
    var jumpBlock by remember { mutableStateOf(-1) }
    var jumpQuery by remember { mutableStateOf("") }
    var showLinkDialog by remember { mutableStateOf(false) }
    var importingLink by remember { mutableStateOf(false) }
    var linkProgress by remember { mutableStateOf(0 to 0) }
    var exportingNote by remember { mutableStateOf<Note?>(null) }

    fun doImport(uri: Uri) {
        runCatching {
            val name = uri.lastPathSegment ?: ""
            if (name.endsWith(".docx", true) || name.endsWith(".doc", true))
                DocxImporter.importFromUri(context, uri)
            else
                TextImporter.importFromUri(context, uri)
        }.onSuccess {
            notes = NoteRepository.listNotes(context)
            viewing = it
            Toast.makeText(context, "已导入：${it.title}", Toast.LENGTH_SHORT).show()
        }.onFailure {
            runCatching {
                java.io.File(context.filesDir, "last_error.log").writeText(it.stackTraceToString())
            }
            Toast.makeText(context, "导入失败：${it}", Toast.LENGTH_LONG).show()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) doImport(uri)
    }

    LaunchedEffect(startImportUri) {
        if (startImportUri != null) doImport(startImportUri)
    }

    // 批量链接导入（弹窗/分享共用）
    fun importUrls(urls: List<String>, openFirst: Boolean) {
        if (urls.isEmpty()) return
        importingLink = true
        linkProgress = 0 to urls.size
        LinkImporter.importMany(context, urls,
            onProgress = { d, t -> linkProgress = d to t },
            onAllDone = { results ->
                importingLink = false
                notes = NoteRepository.listNotes(context)
                val ok = results.count { it.isSuccess }
                val fail = results.size - ok
                if (LinkImporter.isCancelled) {
                    Toast.makeText(
                        context,
                        if (ok > 0) "已取消，已导入 $ok 条" else "已取消导入",
                        Toast.LENGTH_SHORT
                    ).show()
                } else {
                    Toast.makeText(
                        context,
                        if (fail == 0) "已导入 $ok 条便签" else "导入完成：成功 $ok 条，失败 $fail 条",
                        Toast.LENGTH_LONG
                    ).show()
                }
                if (openFirst && ok == 1 && !LinkImporter.isCancelled) {
                    results.firstOrNull { it.isSuccess }?.getOrNull()?.let { viewing = it }
                }
            })
    }

    // 系统分享进来的文本/链接（每条一项：纯链接走解析，其余生成文本便签）
    LaunchedEffect(startShare) {
        if (startShare == null) return@LaunchedEffect
        val payload = startShare.second
        onShareConsumed()
        when (payload) {
            is SharePayload.Files -> payload.uris.forEach { doImport(it) }
            is SharePayload.Texts -> {
                val urls = mutableListOf<String>()
                var textCount = 0
                payload.items.forEach { item ->
                    val itemUrls = LinkImporter.extractUrls(item)
                    val rest = itemUrls.fold(item) { acc, u -> acc.replace(u, "") }.trim()
                    if (itemUrls.size == 1 && rest.length <= 60) {
                        urls.add(itemUrls[0])   // 纯链接分享（允许带短标题）→ 网页解析
                    } else {
                        runCatching { TextImporter.importFromText(context, item) }
                            .onSuccess { textCount++ }
                    }
                }
                if (textCount > 0) {
                    notes = NoteRepository.listNotes(context)
                    Toast.makeText(context, "已导入 $textCount 条便签", Toast.LENGTH_SHORT).show()
                }
                if (urls.isNotEmpty()) {
                    importUrls(urls, openFirst = urls.size == 1)
                }
            }
        }
    }

    LaunchedEffect(refreshTick) {
        notes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            NoteRepository.listNotes(context)
        }
    }

    // 每日自动备份一次（下载/jimeng/jimeng_backup_auto.zip），防卸载/更新丢数据
    LaunchedEffect(Unit) {
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { BackupManager.autoBackupIfNeeded(context) }
        }
    }

    val current = viewing
    val edit = editing
    if (searching) {
        // 搜索界面
        BackHandler { searching = false }
        SearchScreen(
            notes = notes,
            onOpen = { note, blockIdx, q ->
                searching = false
                jumpBlock = blockIdx
                jumpQuery = q
                viewing = note
            },
            onBack = { searching = false }
        )
    } else if (edit != null) {
        // 侧滑/返回键：保存并回上一层
        BackHandler {
            editing = null
            notes = NoteRepository.listNotes(context)
        }
        NoteEditor(
            note = edit,
            isNew = editingIsNew,
            onDone = { saved ->
                editing = null
                notes = NoteRepository.listNotes(context)
                viewing = saved
            }
        )
    } else if (current != null) {
        // 侧滑/返回键：回列表，不退出 app
        BackHandler {
            viewing = null
            jumpBlock = -1
            jumpQuery = ""
            refreshTick++
        }
        NoteViewer(
            current,
            onBack = { viewing = null; jumpBlock = -1; jumpQuery = ""; refreshTick++ },
            onEdit = {
                editingIsNew = false
                editing = current
            },
            jumpTo = jumpBlock,
            highlightQuery = jumpQuery
        )
    } else {
        // 主界面：底部导航（主页 / 同步 / 设置），支持左右滑动翻页
        val pagerState = rememberPagerState(pageCount = { 3 })
        val scope = rememberCoroutineScope()
        val tab = pagerState.currentPage
        // 每次回到主页刷新列表（同步接收、设置页恢复等都可能改动数据）
        LaunchedEffect(tab) {
            if (tab == 0) {
                notes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    NoteRepository.listNotes(context)
                }
            }
        }
        // 非主页按返回先回主页，主页再按才退出
        BackHandler(enabled = pagerState.settledPage != 0) {
            scope.launch { pagerState.animateScrollToPage(0) }
        }
        Box(Modifier.fillMaxSize().background(SunsetSkyGradient)) {
            Scaffold(
                containerColor = Color.Transparent,
                bottomBar = {
                    NavigationBar(containerColor = PaletteSurface.copy(alpha = 0.92f)) {
                        NavigationBarItem(
                            selected = tab == 0,
                            onClick = { scope.launch { pagerState.animateScrollToPage(0) } },
                            icon = { Text("🏠", fontSize = 18.sp) },
                            label = { Text("主页") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = SunsetDeepPurple,
                                selectedTextColor = SunsetDeepPurple,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                        NavigationBarItem(
                            selected = tab == 1,
                            onClick = { scope.launch { pagerState.animateScrollToPage(1) } },
                            icon = { Text("🔄", fontSize = 18.sp) },
                            label = { Text("同步") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = SunsetDeepPurple,
                                selectedTextColor = SunsetDeepPurple,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                        NavigationBarItem(
                            selected = tab == 2,
                            onClick = { scope.launch { pagerState.animateScrollToPage(2) } },
                            icon = { Text("⚙", fontSize = 18.sp) },
                            label = { Text("设置") },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = SunsetDeepPurple,
                                selectedTextColor = SunsetDeepPurple,
                                indicatorColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        )
                    }
                },
                floatingActionButton = {
                    if (tab == 0) {
                        Column(horizontalAlignment = Alignment.End) {
                            // 链接导入（白底描边）
                            Surface(
                                onClick = { showLinkDialog = true },
                                shape = RoundedCornerShape(26.dp),
                                color = PaletteSurface,
                                shadowElevation = 6.dp
                            ) {
                                Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                                    Text("🔗  链接", color = SunsetDeepPurple, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                            // 文件导入（次级，白底描边）
                            Surface(
                                onClick = { picker.launch(arrayOf("*/*")) },
                                shape = RoundedCornerShape(26.dp),
                                color = PaletteSurface,
                                shadowElevation = 6.dp
                            ) {
                                Box(Modifier.padding(horizontal = 20.dp, vertical = 12.dp)) {
                                    Text("＋  导入", color = SunsetDeepPurple, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                                }
                            }
                            Spacer(Modifier.height(14.dp))
                            // 新建（重点视觉位，渐变大按钮）
                            Surface(
                                onClick = {
                                    editingIsNew = true
                                    editing = Note(NoteRepository.newId(), "", listOf(Block("paragraph", spans = listOf(Span("")))), System.currentTimeMillis(), System.currentTimeMillis())
                                },
                                shape = RoundedCornerShape(30.dp),
                                color = Color.Transparent,
                                shadowElevation = 12.dp
                            ) {
                                Box(
                                    Modifier.background(SunsetButtonGradient, RoundedCornerShape(30.dp))
                                        .padding(horizontal = 32.dp, vertical = 18.dp)
                                ) {
                                    Text("✎  新建", color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            ) { padding ->
                // 三页左右滑动切换：跟手翻页 + 离页景深淡出
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.padding(padding).fillMaxSize()
                ) { page ->
                    Box(
                        Modifier.fillMaxSize().graphicsLayer {
                            // 当前页满亮满大，邻页随偏移轻微缩小变淡（翻页时有纵深感）
                            val d = ((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction)
                                .absoluteValue.coerceIn(0f, 1f)
                            alpha = 1f - 0.35f * d
                            val s = 1f - 0.05f * d
                            scaleX = s
                            scaleY = s
                        }
                    ) {
                        when (page) {
                            0 -> NoteList(
                                notes = notes,
                                modifier = Modifier.fillMaxSize(),
                                onOpen = { viewing = it; jumpBlock = -1; jumpQuery = "" },
                                onDelete = {
                                    NoteRepository.deleteNote(context, it.id)
                                    refreshTick++
                                },
                                onSearch = { searching = true },
                                onExport = { exportingNote = it }
                            )
                            1 -> SyncScreen()
                            else -> SettingsScreen(onDataChanged = { refreshTick++ })
                        }
                    }
                }
            }

            // 卡片「⋯」菜单的导出弹窗
            exportingNote?.let { note ->
                ExportFormatDialog(
                    onDismiss = { exportingNote = null },
                    onPick = { fmt ->
                        exportingNote = null
                        exportAndShare(context, note, fmt)
                    }
                )
            }

            // 链接导入弹窗（支持多条批量，解析中可随时取消）
            if (showLinkDialog || importingLink) {
                LinkImportDialog(
                    loading = importingLink,
                    progress = linkProgress,
                    onConfirm = { text ->
                        val urls = LinkImporter.extractUrls(text)
                        if (urls.isEmpty()) {
                            Toast.makeText(context, "未识别到有效链接", Toast.LENGTH_SHORT).show()
                        } else {
                            showLinkDialog = false
                            importUrls(urls, openFirst = urls.size == 1)
                        }
                    },
                    onCancel = {
                        LinkImporter.cancelAll()
                        importingLink = false
                        showLinkDialog = false
                    },
                    onDismiss = { showLinkDialog = false }
                )
            }
        }
    }
}

/** 链接导入弹窗（支持一次粘贴多条链接批量导入，解析中可取消） */
@Composable
private fun LinkImportDialog(
    loading: Boolean,
    progress: Pair<Int, Int>,
    onConfirm: (String) -> Unit,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    var text by remember { mutableStateOf("") }
    val urlCount = if (loading) 0 else LinkImporter.extractUrls(text).size
    AlertDialog(
        onDismissRequest = { if (loading) onCancel() else onDismiss() },
        shape = RoundedCornerShape(24.dp),
        title = { Text("链接导入", fontWeight = FontWeight.Bold, color = SunsetInk) },
        text = {
            if (loading) {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = SunsetDeepPurple)
                        Spacer(Modifier.width(14.dp))
                        Text(
                            if (progress.second > 1) "正在导入 ${progress.first + 1}/${progress.second}…"
                            else "正在解析网页…",
                            color = SunsetInk
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "单条网页 30 秒未响应会自动跳过；侧滑返回或点「取消」可随时中止",
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                Column {
                    Text("粘贴便签分享链接或网页地址，可一次贴多条（换行/空格分隔），自动提取内容与图片",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(12.dp))
                    BasicTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = false,
                        textStyle = TextStyle(fontSize = 15.sp, color = SunsetInk),
                        cursorBrush = SolidColor(SunsetPink),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(InputFieldBg)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        decorationBox = { inner ->
                            if (text.isEmpty()) Text("https://…\nhttps://…", fontSize = 15.sp, color = MaterialTheme.colorScheme.outline)
                            inner()
                        }
                    )
                    if (urlCount > 1) {
                        Spacer(Modifier.height(8.dp))
                        Text("识别到 $urlCount 条链接，将逐条导入", fontSize = 12.sp, color = SunsetDeepPurple)
                    }
                }
            }
        },
        confirmButton = {
            if (!loading) {
                TextButton(onClick = { if (text.isNotBlank()) onConfirm(text) }) {
                    Text(
                        if (urlCount > 1) "导入 $urlCount 条" else "导入",
                        color = SunsetDeepPurple, fontWeight = FontWeight.Bold
                    )
                }
            }
        },
        dismissButton = {
            TextButton(onClick = { if (loading) onCancel() else onDismiss() }) {
                Text(
                    if (loading) "取消导入" else "取消",
                    color = if (loading) SunsetPink else MaterialTheme.colorScheme.outline,
                    fontWeight = if (loading) FontWeight.Medium else FontWeight.Normal
                )
            }
        }
    )
}

/** 渐变胶囊「导入」按钮 */
@Composable
fun SunsetImportButton(onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = Color.Transparent,
        shadowElevation = 10.dp
    ) {
        Box(
            Modifier.background(SunsetButtonGradient).padding(horizontal = 26.dp, vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text("＋  导入", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
fun NoteList(notes: List<Note>, modifier: Modifier = Modifier, onOpen: (Note) -> Unit, onDelete: (Note) -> Unit, onSearch: () -> Unit = {}, onExport: (Note) -> Unit = {}) {
    val listState = rememberLazyListState()
    // 新便签插入顶部时 LazyColumn 会按 key 锚定旧视口，需主动滚回顶部
    LaunchedEffect(notes.firstOrNull()?.id) {
        if (notes.isNotEmpty()) listState.scrollToItem(0)
    }
    Column(modifier.fillMaxSize()) {
        // ── Logo 区：应用图标 + Ji·Meng 字标 + 副标语 ──
        Row(
            Modifier.padding(start = 24.dp, end = 24.dp, top = 4.dp, bottom = 0.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // 应用图标（与桌面图标同源）
            Image(
                painter = painterResource(R.mipmap.ic_launcher),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(46.dp)
                    .shadow(5.dp, RoundedCornerShape(14.dp))
                    .clip(RoundedCornerShape(14.dp))
            )
            Spacer(Modifier.width(12.dp))
            Column {
                // 字标：Ji·Meng——首字母放大，大小写交替出节奏
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        buildAnnotatedString {
                            withStyle(SpanStyle(fontSize = 34.sp)) { append("J") }
                            withStyle(SpanStyle(fontSize = 26.sp)) { append("i") }
                            withStyle(SpanStyle(fontSize = 24.sp, color = SunsetPeach)) { append("·") }
                            withStyle(SpanStyle(fontSize = 34.sp)) { append("M") }
                            withStyle(SpanStyle(fontSize = 26.sp)) { append("eng") }
                        },
                        style = MaterialTheme.typography.headlineLarge.copy(
                            brush = SunsetTitleGradient,
                            fontFamily = JimengWordmarkFont
                        )
                    )
                }
                Spacer(Modifier.height(1.dp))
                Text(
                    "把便签，带在身边",
                    fontSize = 12.sp,
                    letterSpacing = 2.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.weight(1f))
            // 搜索按钮
            Surface(
                onClick = onSearch,
                shape = RoundedCornerShape(15.dp),
                color = PaletteSurface,
                shadowElevation = 5.dp
            ) {
                Box(Modifier.padding(horizontal = 13.dp, vertical = 10.dp)) {
                    Text("🔍", fontSize = 17.sp)
                }
            }
        }
        Spacer(Modifier.height(2.dp))

        if (notes.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("🌤", fontSize = 52.sp)
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "还没有便签",
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "点右下角「导入」，把 Word / 文本带进来",
                        fontSize = 13.sp,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return
        }

        val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 0.dp, bottom = 110.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(notes, key = { it.id }) { note ->
                NoteCard(note, fmt, onClick = { onOpen(note) }, onDelete = { onDelete(note) }, onExport = { onExport(note) })
            }
        }
    }
}

/** 玻璃感便签卡片 */
@Composable
fun NoteCard(note: Note, fmt: SimpleDateFormat, onClick: () -> Unit, onDelete: () -> Unit, onExport: () -> Unit = {}) {
    // 摘要/时间只在便签变化时计算（避免滚动重组时反复跑）
    val preview = remember(note.id, note.updatedAt) { note.previewText() }
    val timeText = remember(note.updatedAt) { fmt.format(Date(note.updatedAt)) }
    var menuOpen by remember { mutableStateOf(false) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = Color.Transparent)
    ) {
        Box(Modifier.background(SunsetCardGradient, RoundedCornerShape(22.dp))) {
            Row(Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically) {
                // 左侧渐变竖条
                Box(
                    Modifier
                        .width(4.dp)
                        .height(46.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(SunsetButtonGradient)
                )
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        note.title,
                        style = MaterialTheme.typography.titleMedium.copy(
                            brush = SunsetTitleGradient
                        ),
                        maxLines = 1
                    )
                    // 摘要：跳过与标题重复的内容（标题提取自首块时不重复显示）
                    if (preview.isNotEmpty()) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            preview,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            minLines = 2,
                            maxLines = 2
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        timeText,
                        fontSize = 11.sp,
                        color = SunsetPeach,
                        fontWeight = FontWeight.Medium
                    )
                }
                // 更多操作：二级菜单收纳 删除/导出，防误触
                Box {
                    TextButton(onClick = { menuOpen = true }) {
                        Text("⋯", color = MaterialTheme.colorScheme.outline, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text("导出", color = SunsetInk) },
                            leadingIcon = { Text("📤", fontSize = 15.sp) },
                            onClick = { menuOpen = false; onExport() }
                        )
                        DropdownMenuItem(
                            text = { Text("删除", color = Color(0xFFD3455B)) },
                            leadingIcon = { Text("🗑", fontSize = 15.sp) },
                            onClick = { menuOpen = false; onDelete() }
                        )
                    }
                }
            }
        }
    }
}

/** 正文富文本：URL 可点击跳转（浏览器打开），支持搜索命中高亮 */
@Composable
fun ClickableRichText(
    annotated: androidx.compose.ui.text.AnnotatedString,
    fontSize: androidx.compose.ui.unit.TextUnit,
    color: Color,
    fontWeight: FontWeight? = null,
    lineHeight: androidx.compose.ui.unit.TextUnit = androidx.compose.ui.unit.TextUnit.Unspecified
) {
    val uriHandler = LocalUriHandler.current
    var textLayout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        annotated,
        fontSize = fontSize,
        lineHeight = lineHeight,
        fontWeight = fontWeight,
        color = color,
        onTextLayout = { textLayout = it },
        modifier = Modifier.pointerInput(annotated) {
            detectTapGestures { pos ->
                textLayout?.let { layout ->
                    val offset = layout.getOffsetForPosition(pos)
                    annotated.getStringAnnotations("URL", offset, offset).firstOrNull()?.let { ann ->
                        runCatching { uriHandler.openUri(ann.item) }
                    }
                }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NoteViewer(
    note: Note,
    onBack: () -> Unit,
    onEdit: () -> Unit = {},
    jumpTo: Int = -1,
    highlightQuery: String = ""
) {
    val context = LocalContext.current
    var showExportDialog by remember { mutableStateOf(false) }
    var exporting by remember { mutableStateOf(false) }

    fun doExport(fmt: String) {
        showExportDialog = false
        exporting = true
        exportAndShare(context, note, fmt)
        exporting = false
    }

    Box(Modifier.fillMaxSize().background(SunsetSkyGradient)) {
        Scaffold(
            containerColor = Color.Transparent,
            topBar = {
                TopAppBar(
                    title = { },
                    navigationIcon = {
                        // 返回（与编辑同款胶囊样式）
                        Surface(
                            onClick = onBack,
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Transparent,
                            shadowElevation = 5.dp,
                            modifier = Modifier.padding(start = 16.dp)
                        ) {
                            Box(
                                Modifier.background(SunsetButtonGradient, RoundedCornerShape(20.dp))
                                    .padding(horizontal = 16.dp, vertical = 9.dp)
                            ) {
                                Text("← 返回", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    },
                    actions = {
                        // 编辑按钮（详情页主操作，渐变）
                        Surface(
                            onClick = onEdit,
                            shape = RoundedCornerShape(20.dp),
                            color = Color.Transparent,
                            shadowElevation = 5.dp,
                            modifier = Modifier.padding(end = 10.dp)
                        ) {
                            Box(
                                Modifier.background(SunsetButtonGradient, RoundedCornerShape(20.dp))
                                    .padding(horizontal = 18.dp, vertical = 9.dp)
                            ) {
                                Text("编辑", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        // 导出按钮（次级，小号白底）
                        Surface(
                            onClick = { showExportDialog = true },
                            shape = RoundedCornerShape(18.dp),
                            color = PaletteSurface,
                            shadowElevation = 3.dp,
                            modifier = Modifier.padding(end = 16.dp)
                        ) {
                            Box(
                                Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text("导出", color = SunsetDeepPurple, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent)
                )
            }
        ) { padding ->
            // 正文去重：完全等于标题的首块直接跳过；以标题开头的首块去掉重复前缀
            var bodyBlocks = note.blocks.dropWhile {
                it.plainText().trim() == note.title.trim() && it.plainText().isNotBlank()
            }
            val droppedCount = note.blocks.size - bodyBlocks.size
            val core = note.titleCore
            if (bodyBlocks.isNotEmpty() && core.isNotBlank() &&
                bodyBlocks.first().type != "image" &&
                bodyBlocks.first().plainText().trim().startsWith(core) &&
                bodyBlocks.first().plainText().trim().length > core.length
            ) {
                bodyBlocks = listOf(bodyBlocks.first().trimPrefix(core)) + bodyBlocks.drop(1)
            }
            val listState = rememberLazyListState()
            // 搜索跳转：滚到命中段落（索引 +1 为标题头部预留位）
            LaunchedEffect(jumpTo) {
                if (jumpTo >= 0 && bodyBlocks.isNotEmpty()) {
                    val idx = (jumpTo - droppedCount).coerceIn(0, bodyBlocks.size - 1)
                    listState.animateScrollToItem(idx + 1)
                }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 20.dp)
            ) {
                item {
                    // 渐变标题字（低调版，不抢内容）
                    Text(
                        note.title,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.headlineMedium.copy(
                            brush = SunsetTitleGradient
                        ),
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
                    )
                    Spacer(Modifier.height(10.dp))
                }
                itemsIndexed(bodyBlocks) { _, block ->
                    when (block.type) {
                        "heading" -> {
                            Spacer(Modifier.height(if (block.level <= 2) 18.dp else 10.dp))
                            ClickableRichText(
                                buildAnnotatedString {
                                    appendRichText(block.plainText(), highlightQuery, SpanStyle())
                                },
                                fontSize = when (block.level) { 1 -> 24.sp; 2 -> 20.sp; 3 -> 18.sp; else -> 16.sp },
                                fontWeight = FontWeight.Bold,
                                color = SunsetDeepPurple
                            )
                        }
                        "paragraph" -> {
                            Spacer(Modifier.height(10.dp))
                            ClickableRichText(
                                buildAnnotatedString {
                                    block.spans.forEach { span ->
                                        appendRichText(
                                            span.text, highlightQuery,
                                            SpanStyle(
                                                fontWeight = if (span.bold) FontWeight.Bold else FontWeight.Normal,
                                                fontStyle = if (span.italic) FontStyle.Italic else FontStyle.Normal
                                            )
                                        )
                                    }
                                },
                                fontSize = 16.sp,
                                lineHeight = 27.sp,
                                color = SunsetInk
                            )
                        }
                        "image" -> {
                            Spacer(Modifier.height(12.dp))
                            block.imagePath?.let { path ->
                                val bmp = remember(path) { BitmapFactory.decodeFile(path) }
                                bmp?.let {
                                    Image(
                                        it.asImageBitmap(),
                                        contentDescription = null,
                                        contentScale = ContentScale.FillWidth,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .shadow(4.dp, RoundedCornerShape(18.dp))
                                            .clip(RoundedCornerShape(18.dp))
                                    )
                                }
                            }
                        }
                    }
                }
                item { Spacer(Modifier.height(56.dp)) }
            }
        }

        // 导出格式选择弹窗
        if (showExportDialog) {
            ExportFormatDialog(
                onDismiss = { showExportDialog = false },
                onPick = { doExport(it) }
            )
        }

        if (exporting) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.25f)), contentAlignment = Alignment.Center) {
                Card(shape = RoundedCornerShape(18.dp)) {
                    Row(Modifier.padding(horizontal = 22.dp, vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.5.dp, color = SunsetDeepPurple)
                        Spacer(Modifier.width(14.dp))
                        Text("正在导出…", color = SunsetInk)
                    }
                }
            }
        }
    }
}

@Composable
private fun ExportFormatItem(title: String, desc: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ExportItemBg)
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = SunsetDeepPurple)
            Spacer(Modifier.height(3.dp))
            Text(desc, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** 导出格式选择弹窗（详情页与列表卡片共用） */
@Composable
fun ExportFormatDialog(onDismiss: () -> Unit, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(24.dp),
        title = {
            Text("导出便签", fontWeight = FontWeight.Bold, color = SunsetInk)
        },
        text = {
            Column {
                Text("选择格式（保存到 下载/jimeng/ 并可分享）",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(14.dp))
                ExportFormatItem("📄  Word (.docx)", "保格式保图片，微信可直接发") { onPick("docx") }
                ExportFormatItem("📕  PDF", "排版固定，适合打印与存档") { onPick("pdf") }
                ExportFormatItem("📝  Markdown (.md)", "图片内嵌，纯文本友好") { onPick("md") }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", color = MaterialTheme.colorScheme.outline)
            }
        }
    )
}

/** 导出便签并拉起系统分享（详情页与列表卡片共用） */
fun exportAndShare(context: android.content.Context, note: Note, fmt: String) {
    runCatching {
        when (fmt) {
            "pdf" -> ExportManager.exportPdf(context, note)
            "md" -> ExportManager.exportMarkdown(context, note)
            else -> ExportManager.exportDocx(context, note)
        }
    }.onSuccess { result ->
        Toast.makeText(context, "已导出：${result.fileName}", Toast.LENGTH_SHORT).show()
        // 用 FileProvider 缓存副本分享：分享面板显示文件名而非 MediaStore 数字 ID
        val shareUri: Uri = runCatching {
            val cacheFile = java.io.File(context.cacheDir, result.fileName)
            context.contentResolver.openInputStream(result.uri)?.use { ins ->
                cacheFile.outputStream().use { ins.copyTo(it) }
            }
            androidx.core.content.FileProvider.getUriForFile(
                context, "${context.packageName}.fileprovider", cacheFile
            )
        }.getOrDefault(result.uri)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = result.mime
            putExtra(Intent.EXTRA_STREAM, shareUri)
            putExtra(Intent.EXTRA_SUBJECT, result.fileName)
            putExtra(Intent.EXTRA_TITLE, result.fileName)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            clipData = android.content.ClipData.newRawUri(result.fileName, shareUri)
        }
        context.startActivity(Intent.createChooser(share, "分享便签"))
    }.onFailure {
        runCatching {
            java.io.File(context.filesDir, "last_error.log").writeText(it.stackTraceToString())
        }
        Toast.makeText(context, "导出失败：${it}", Toast.LENGTH_LONG).show()
    }
}
