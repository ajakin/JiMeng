package com.jimeng.notes

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * 链接导入器：WebView 渲染任意网页（含 JS SPA），注入 JS 抽取
 * 标题/段落/加粗斜体/图片 → 下载图片 → 生成便签。
 * 适用于 ColorOS 便签分享页及一般文章页。
 */
object LinkImporter {

    /** JS 抽取器：优先命中已知正文容器（tiptap/ProseMirror/文章标签），否则退回 body */
    private val EXTRACT_JS = """
    (function() {
        function pickRoot() {
            var sel = [
                '.tiptap', '.ProseMirror', '.noteDetails .content',
                'article', '[role=main]', 'main', '.article-content',
                '.content', '#content', 'body'
            ];
            for (var i = 0; i < sel.length; i++) {
                var el = document.querySelector(sel[i]);
                if (el && el.innerText.trim().length > 0) return el;
            }
            return document.body;
        }
        function collectImages(root) {
            var out = [];
            // 优先 data-origin-src（ColorOS 图片节点），再 img.src
            root.querySelectorAll('[data-origin-src]').forEach(function(n) {
                out.push(n.getAttribute('data-origin-src'));
            });
            if (out.length === 0) {
                root.querySelectorAll('img').forEach(function(img) {
                    var s = img.getAttribute('src') || '';
                    if (s && !s.startsWith('data:') && s.length > 30) out.push(s);
                });
            }
            return out;
        }
        function parseInline(el) {
            // 顺序遍历子节点产出 spans（text + bold + italic）
            var spans = [];
            function walk(node, b, i) {
                if (node.nodeType === 3) { // text
                    var t = node.textContent;
                    if (t && t.length) spans.push({t: t, b: b, i: i});
                    return;
                }
                if (node.nodeType !== 1) return;
                var tag = (node.tagName || '').toLowerCase();
                if (tag === 'b' || tag === 'strong') b = true;
                if (tag === 'i' || tag === 'em' || tag === 'var') i = true;
                if (tag === 'br') { spans.push({t: '\n', b: b, i: i}); return; }
                if (tag === 'img') {
                    var s = node.getAttribute('src') || node.getAttribute('data-origin-src') || '';
                    if (s && !s.startsWith('data:') && s.length > 30) spans.push({t: '', b: b, i: i, img: s});
                    return;
                }
                for (var k = 0; k < node.childNodes.length; k++) walk(node.childNodes[k], b, i);
            }
            for (var k = 0; k < el.childNodes.length; k++) walk(el.childNodes[k], false, false);
            return spans;
        }
        var root = pickRoot();
        var blocks = [];
        // 块级元素遍历（保持文档顺序）
        var all = root.querySelectorAll('h1,h2,h3,h4,h5,h6,p,div,li');
        var seen = new Set();
        all.forEach(function(el) {
            // 跳过嵌套块（只取最外层）
            for (var p = el.parentElement; p && p !== root; p = p.parentElement) {
                if (seen.has(p)) return;
            }
            seen.add(el);
            var tag = el.tagName.toLowerCase();
            var spans = parseInline(el);
            var text = '';
            var hasImg = false;
            spans.forEach(function(s) { if (s.img) hasImg = true; else text += s.t; });
            if (text.trim().length === 0 && !hasImg) return;
            if (tag.match(/^h[1-6]$/)) {
                blocks.push({type: 'heading', level: parseInt(tag.substring(1)), spans: spans});
            } else {
                blocks.push({type: 'paragraph', spans: spans});
            }
        });
        if (blocks.length === 0) {
            blocks.push({type: 'paragraph', spans: parseInline(root)});
        }
        var title = (document.title || '').trim();
        var bodyText = '';
        try { bodyText = (root.innerText || document.body.innerText || '').slice(0, 8000); } catch (e) {}
        return JSON.stringify({title: title, blocks: blocks, text: bodyText});
    })()
    """.trimIndent()

    class ImportResult(val note: Note)

    /** ── 取消机制：中断正在进行的解析（销毁 WebView、终止批量链） ── */
    class ImportCancelledException : java.util.concurrent.CancellationException("导入已取消")

    private val activeFinishes = mutableListOf<(Result<Note>) -> Unit>()

    @Volatile
    private var cancelled = false

    val isCancelled: Boolean get() = cancelled

    fun cancelAll() {
        cancelled = true
        Handler(Looper.getMainLooper()).post {
            val pending = activeFinishes.toList()
            activeFinishes.clear()
            pending.forEach { runCatching { it(Result.failure(ImportCancelledException())) } }
        }
    }

    /** 从任意文本中抽取 http(s) 链接（也识别无协议的裸域名） */
    fun extractUrls(text: String): List<String> {
        val found = Regex("https?://[^\\s\"'<>，,；;]+")
            .findAll(text)
            .map { it.value.trimEnd('.', '。', '，', ',', ')', '）') }
            .toMutableList()
        if (found.isEmpty()) {
            Regex("(?:^|\\s)((?:[\\w-]+\\.)+[a-z]{2,}(?:/[^\\s\"'<>，,；;]*)?)", RegexOption.IGNORE_CASE)
                .findAll(text)
                .mapTo(found) { "https://" + it.groupValues[1].trimEnd('.', '。') }
        }
        return found.filter { it.contains('.') }.distinct()
    }

    /** 批量导入：逐条解析（每条一个 WebView），带进度回调，支持中途取消 */
    fun importMany(
        context: Context,
        urls: List<String>,
        onProgress: (done: Int, total: Int) -> Unit,
        onAllDone: (List<Result<Note>>) -> Unit
    ) {
        cancelled = false
        val results = mutableListOf<Result<Note>>()
        fun next() {
            if (cancelled || results.size >= urls.size) {
                onAllDone(results.toList())
                return
            }
            onProgress(results.size, urls.size)
            importFromUrl(context, urls[results.size]) { r ->
                results.add(r)
                next()
            }
        }
        next()
    }

    /** 主入口：加载链接，渲染后抽取并落库 */
    @SuppressLint("SetJavaScriptEnabled")
    fun importFromUrl(
        context: Context,
        url: String,
        onDone: (Result<Note>) -> Unit
    ) {
        val main = Handler(Looper.getMainLooper())
        val webView = WebView(context.applicationContext)
        webView.settings.javaScriptEnabled = true
        webView.settings.domStorageEnabled = true
        webView.settings.userAgentString = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Mobile Safari/537.36"

        var finished = false
        var timeoutRunnable: Runnable? = null
        var finisher: ((Result<Note>) -> Unit)? = null
        fun finish(r: Result<Note>) {
            if (finished) return
            finished = true
            timeoutRunnable?.let { main.removeCallbacks(it) }
            finisher?.let { activeFinishes.remove(it) }
            main.post {
                runCatching { webView.stopLoading() }
                runCatching { webView.destroy() }
                onDone(r)
            }
        }
        // 注册到取消列表（cancelAll 会触发 finisher 中断本次解析）
        finisher = { r -> finish(r) }
        activeFinishes.add(finisher!!)
        // 看门狗：30 秒未出结果强制失败，避免批量导入被单条坏链接卡死
        timeoutRunnable = Runnable {
            finish(Result.failure(java.util.concurrent.TimeoutException("解析网页超时（30 秒）")))
        }
        main.postDelayed(timeoutRunnable!!, 30_000)

        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = false

            override fun onPageFinished(view: WebView?, url: String?) {
                // SPA 内容异步渲染：延迟 + 重试抽取
                var attempt = 0
                fun tryExtract() {
                view?.evaluateJavascript(EXTRACT_JS) { raw ->
                    if (finished) return@evaluateJavascript
                    try {
                        // evaluateJavascript 的返回值是 JSON 编码的：JS 返回字符串时外层还有一层引号，需解开
                        val unwrapped = org.json.JSONTokener(raw ?: "null").nextValue()
                        val obj = when (unwrapped) {
                            is JSONObject -> unwrapped
                            is String -> JSONObject(unwrapped)
                            else -> JSONObject()
                        }
                        val blocks = obj.optJSONArray("blocks") ?: JSONArray()
                        val pageText = (obj.optString("text", "") + " " + obj.optString("title", "")).trim()
                        val extracted = buildString {
                            for (i in 0 until blocks.length()) {
                                val sp = blocks.getJSONObject(i).optJSONArray("spans") ?: JSONArray()
                                for (j in 0 until sp.length()) append(sp.getJSONObject(j).optString("t", ""))
                            }
                        }.trim()
                        val effective = extracted.ifBlank { pageText }
                        // 失效/过期分享页识别：内容很短且含明确失效提示 → 不当正文导入，直接报原因
                        val expiredPage = effective.length < 80 && Regex(
                            "链接已失效|分享已失效|已过期|已失效|分享已取消|已取消分享|已停止分享|该分享不存在|页面不存在|已被删除|无访问权限|无权限|404|not found|expired|invalid|deleted",
                            RegexOption.IGNORE_CASE
                        ).containsMatchIn(effective)
                        if (expiredPage) {
                            runCatching {
                                java.io.File(context.filesDir, "last_error.log")
                                    .writeText("LinkImport expired: ${url ?: ""}\npage: $pageText\n")
                            }
                            finish(Result.failure(IllegalStateException("链接已失效（可能已过期或访问后失效），请重新分享获取新链接")))
                            return@evaluateJavascript
                        }
                            if (blocks.length() == 0) {
                                if (attempt < 8) {
                                    attempt++
                                    main.postDelayed({ tryExtract() }, 600)
                                    return@evaluateJavascript
                                }
                                // 结构抽不出但页面有正文 → 按纯文本降级导入（不白烧一次链接机会）
                                val body = obj.optString("text", "").trim()
                                if (body.length >= 30) {
                                    Thread {
                                        runCatching { buildPlainTextNote(context, obj.optString("title", ""), body) }
                                            .onSuccess { finish(Result.success(it)) }
                                            .onFailure { finish(Result.failure(it)) }
                                    }.start()
                                    return@evaluateJavascript
                                }
                                // 完全没内容
                                runCatching {
                                    java.io.File(context.filesDir, "last_error.log")
                                        .writeText("LinkImport failed: ${url ?: ""}\nreason: empty\npage: $pageText\n")
                                }
                                finish(Result.failure(IllegalStateException("未能从页面提取到内容")))
                                return@evaluateJavascript
                            }
                            Thread {
                                runCatching { buildNote(context, obj, url ?: "") }
                                    .onSuccess { finish(Result.success(it)) }
                                    .onFailure { finish(Result.failure(it)) }
                            }.start()
                        } catch (e: Exception) {
                            if (attempt < 8) {
                                attempt++
                                main.postDelayed({ tryExtract() }, 600)
                            } else finish(Result.failure(e))
                        }
                    }
                }
                main.postDelayed({ tryExtract() }, 1200)
            }
        }
        webView.loadUrl(url)
    }

    /** 兜底：结构解析失败但页面有可见正文时，按纯文本生成便签 */
    private fun buildPlainTextNote(context: Context, title: String, text: String): Note {
        val noteId = NoteRepository.newId()
        val blocks = mutableListOf<Block>()
        text.lines().forEach { line ->
            val t = line.trim()
            if (t.isNotEmpty()) blocks.add(Block("paragraph", spans = listOf(Span(t))))
        }
        if (blocks.isEmpty()) throw IllegalStateException("未能从页面提取到内容")
        val finalTitle = smartTitle(title.ifBlank { blocks.first().plainText() }).ifBlank { "网页便签" }
        val now = System.currentTimeMillis()
        val note = Note(noteId, finalTitle, blocks, now, now)
        NoteRepository.saveNote(context, note)
        return note
    }

    /** 抽取结果 → Note（含图片下载） */
    private fun buildNote(context: Context, obj: JSONObject, pageUrl: String): Note {
        val noteId = NoteRepository.newId()
        val blocks = mutableListOf<Block>()

        fun downloadImage(src: String): String? = runCatching {
            val conn = URL(src).openConnection() as HttpURLConnection
            conn.connectTimeout = 15000
            conn.readTimeout = 15000
            conn.setRequestProperty("User-Agent", "Mozilla/5.0")
            conn.instanceFollowRedirects = true
            if (conn.responseCode != 200) return@runCatching null
            val bytes = conn.inputStream.use { it.readBytes() }
            // 校验是图片（避免存 HTML 错误页）
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            if (o.outWidth <= 0) return@runCatching null
            val ext = if (o.outMimeType?.contains("jpeg") == true) "jpg" else "png"
            NoteRepository.saveImageBytes(context, noteId, bytes, ext)
        }.getOrNull()

        val ja = obj.optJSONArray("blocks") ?: JSONArray()
        for (i in 0 until ja.length()) {
            val b = ja.getJSONObject(i)
            val spansJson = b.optJSONArray("spans") ?: JSONArray()
            val spans = mutableListOf<Span>()
            for (j in 0 until spansJson.length()) {
                val s = spansJson.getJSONObject(j)
                val img = s.optString("img", "")
                if (img.isNotEmpty()) {
                    // 段内图片：先落文字再插图
                    if (spans.isNotEmpty()) {
                        blocks.add(Block("paragraph", spans = spans.toList()))
                        spans.clear()
                    }
                    downloadImage(img)?.let { blocks.add(Block("image", imagePath = it)) }
                } else {
                    val t = s.optString("t", "")
                    if (t.isNotEmpty()) spans.add(Span(t, s.optBoolean("b"), s.optBoolean("i")))
                }
            }
            if (spans.isNotEmpty()) {
                val text = spans.joinToString("") { it.text }
                if (text.isNotBlank()) {
                    if (b.optString("type") == "heading") {
                        blocks.add(Block("heading", level = b.optInt("level", 1).coerceIn(1, 6), spans = spans.toList()))
                    } else {
                        blocks.add(Block("paragraph", spans = spans.toList()))
                    }
                }
            }
        }

        if (blocks.isEmpty()) throw IllegalStateException("未能从页面提取到内容")

        // 标题：正文首个标题，其次页面 title，再次首段
        val title = blocks.firstOrNull { it.type == "heading" && it.plainText().isNotBlank() }?.plainText()
            ?: obj.optString("title", "").trim()
            ?: ""
        val finalTitle = smartTitle(
            title.ifBlank {
                blocks.firstOrNull { it.plainText().isNotBlank() }?.plainText() ?: "网页便签"
            }
        ).ifBlank { "网页便签" }

        val now = System.currentTimeMillis()
        val note = Note(noteId, finalTitle.trim(), blocks, now, now)
        NoteRepository.saveNote(context, note)
        return note
    }
}
