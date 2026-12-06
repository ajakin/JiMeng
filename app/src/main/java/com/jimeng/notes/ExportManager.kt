package com.jimeng.notes

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * 导出器：Word (.docx) / PDF / Markdown，格式与图片均不丢失。
 * 产物保存到 Download/jimeng/，返回可分享的 Uri。
 */
object ExportManager {

    class Result(val uri: Uri, val mime: String, val fileName: String)

    // ───────────────── Markdown（单文件，图片内嵌 base64，可直接分享） ─────────────────
    fun exportMarkdown(context: Context, note: Note): Result {
        val sb = StringBuilder()
        note.blocks.forEachIndexed { i, b ->
            if (i > 0) sb.append("\n\n")
            when (b.type) {
                "heading" -> {
                    sb.append("#".repeat(b.level.coerceIn(1, 6))).append(" ")
                    b.spans.forEach { sb.append(mdSpan(it)) }
                }
                "paragraph" -> b.spans.forEach { sb.append(mdSpan(it)) }
                "image" -> b.imagePath?.let { path ->
                    val bytes = File(path).readBytes()
                    val mime = imageMime(path)
                    sb.append("![image](data:$mime;base64,")
                        .append(android.util.Base64.encodeToString(bytes, android.util.Base64.NO_WRAP))
                        .append(")")
                }
            }
        }
        val name = safeName(note) + ".md"
        val uri = saveToDownloads(context, name, "text/markdown", sb.toString().toByteArray(Charsets.UTF_8))
        return Result(uri, "text/markdown", name)
    }

    private fun mdSpan(s: Span): String {
        val t = s.text.replace("\n", "  \n")
        return when {
            s.bold && s.italic -> "***$t***"
            s.bold -> "**$t**"
            s.italic -> "*$t*"
            else -> t
        }
    }

    // ───────────────── Word (.docx)（标准 OOXML，Word/WPS 可直接打开） ─────────────────
    fun exportDocx(context: Context, note: Note): Result {
        val media = mutableListOf<Pair<String, ByteArray>>()
        val imageRels = StringBuilder()
        val body = StringBuilder()
        var rid = 2          // rId1 = styles.xml
        var docPrId = 1

        for (block in note.blocks) {
            when (block.type) {
                "heading" -> body
                    .append("<w:p><w:pPr><w:pStyle w:val=\"Heading")
                    .append(block.level.coerceIn(1, 6))
                    .append("\"/></w:pPr>")
                    .append(runsXml(block.spans))
                    .append("</w:p>")
                "paragraph" -> body.append("<w:p>").append(runsXml(block.spans)).append("</w:p>")
                "image" -> {
                    val path = block.imagePath ?: continue
                    val raw = File(path).readBytes()
                    val ext = when (imageMime(path)) {
                        "image/jpeg" -> "jpg"
                        else -> "png"
                    }
                    // 非 png/jpg 的（如 webp）转码为 png，保证 Word 兼容
                    val bytes = if (ext == "png" || imageMime(path) == "image/jpeg") raw
                    else {
                        val bmp = BitmapFactory.decodeFile(path) ?: continue
                        val out = ByteArrayOutputStream()
                        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                        out.toByteArray()
                    }
                    val name = "image${media.size + 1}.$ext"
                    media.add(name to bytes)
                    val id = "rId$rid"; rid++
                    imageRels.append(
                        "<Relationship Id=\"$id\" " +
                        "Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/image\" " +
                        "Target=\"media/$name\"/>"
                    )
                    // 图片尺寸（EMU，96dpi 下 1px = 9525 EMU），最宽 6 英寸
                    val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, o)
                    var cx = o.outWidth.toLong() * 9525
                    var cy = o.outHeight.toLong() * 9525
                    val maxW = 6L * 914400
                    if (cx > maxW && cx > 0) { cy = cy * maxW / cx; cx = maxW }
                    docPrId++
                    body.append(
                        "<w:p><w:r><w:drawing><wp:inline distT=\"0\" distB=\"0\" distL=\"0\" distR=\"0\">" +
                        "<wp:extent cx=\"$cx\" cy=\"$cy\"/>" +
                        "<wp:docPr id=\"$docPrId\" name=\"Picture $docPrId\"/>" +
                        "<a:graphic><a:graphicData uri=\"http://schemas.openxmlformats.org/drawingml/2006/picture\">" +
                        "<pic:pic><pic:nvPicPr><pic:cNvPr id=\"$docPrId\" name=\"$name\"/><pic:cNvPicPr/></pic:nvPicPr>" +
                        "<pic:blipFill><a:blip r:embed=\"$id\"/><a:stretch><a:fillRect/></a:stretch></pic:blipFill>" +
                        "<pic:spPr><a:xfrm><a:off x=\"0\" y=\"0\"/><a:ext cx=\"$cx\" cy=\"$cy\"/></a:xfrm>" +
                        "<a:prstGeom prst=\"rect\"><a:avLst/></a:prstGeom></pic:spPr>" +
                        "</pic:pic></a:graphicData></a:graphic></wp:inline></w:drawing></w:r></w:p>"
                    )
                }
            }
        }

        val documentXml = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships" xmlns:wp="http://schemas.openxmlformats.org/drawingml/2006/wordprocessingDrawing" xmlns:a="http://schemas.openxmlformats.org/drawingml/2006/main" xmlns:pic="http://schemas.openxmlformats.org/drawingml/2006/picture">
<w:body>$body<w:sectPr><w:pgSz w:w="11906" w:h="16838"/><w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"/></w:sectPr></w:body>
</w:document>"""

        val contentTypes = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
<Default Extension="xml" ContentType="application/xml"/>
<Default Extension="png" ContentType="image/png"/>
<Default Extension="jpg" ContentType="image/jpeg"/>
<Default Extension="jpeg" ContentType="image/jpeg"/>
<Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
<Override PartName="/word/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml"/>
</Types>""")
        }

        val rootRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
</Relationships>"""

        val docRels = """<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>$imageRels
</Relationships>"""

        // 极简 styles.xml：Normal + Heading1-6（Word 自动套用外观，且导入回 jimeng 可识别标题层级）
        val styles = buildString {
            append("""<?xml version="1.0" encoding="UTF-8" standalone="yes"?>
<w:styles xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">""")
            append("""<w:style w:type="paragraph" w:default="1" w:styleId="Normal"><w:name w:val="Normal"/><w:qFormat/><w:rPr><w:sz w:val="24"/></w:rPr></w:style>""")
            val sizes = intArrayOf(44, 36, 30, 26, 24, 24)
            for (h in 1..6) {
                append(
                    "<w:style w:type=\"paragraph\" w:styleId=\"Heading$h\"><w:name w:val=\"heading $h\"/>" +
                    "<w:basedOn w:val=\"Normal\"/><w:qFormat/>" +
                    "<w:pPr><w:outlineLvl w:val=\"${h - 1}\"/></w:pPr>" +
                    "<w:rPr><w:b/><w:sz w:val=\"${sizes[h - 1]}\"/></w:rPr></w:style>"
                )
            }
            append("</w:styles>")
        }

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { z ->
            fun put(name: String, data: ByteArray) {
                z.putNextEntry(ZipEntry(name)); z.write(data); z.closeEntry()
            }
            put("[Content_Types].xml", contentTypes.toByteArray(Charsets.UTF_8))
            put("_rels/.rels", rootRels.toByteArray(Charsets.UTF_8))
            put("word/document.xml", documentXml.toByteArray(Charsets.UTF_8))
            put("word/styles.xml", styles.toByteArray(Charsets.UTF_8))
            put("word/_rels/document.xml.rels", docRels.toByteArray(Charsets.UTF_8))
            for ((name, bytes) in media) put("word/media/$name", bytes)
        }

        val fileName = safeName(note) + ".docx"
        val uri = saveToDownloads(
            context, fileName,
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            baos.toByteArray()
        )
        return Result(uri, "application/vnd.openxmlformats-officedocument.wordprocessingml.document", fileName)
    }

    /** run 序列化：<w:b>/<w:i> 保留行内格式，\n → <w:br/> */
    private fun runsXml(spans: List<Span>): String = spans.joinToString("") { s ->
        val rpr = buildString {
            if (s.bold) append("<w:b/>")
            if (s.italic) append("<w:i/>")
        }.let { if (it.isEmpty()) "" else "<w:rPr>$it</w:rPr>" }
        s.text.split("\n").mapIndexed { i, part ->
            val br = if (i == 0) "" else "<w:r>$rpr<w:br/></w:r>"
            val t = if (part.isEmpty()) "" else "<w:r>$rpr<w:t xml:space=\"preserve\">${esc(part)}</w:t></w:r>"
            br + t
        }.joinToString("")
    }

    // ───────────────── PDF ─────────────────
    fun exportPdf(context: Context, note: Note): Result {
        val doc = PdfDocument()
        val w = PdfWriter(doc)
        w.newPage()
        for (block in note.blocks) {
            when (block.type) {
                "heading" -> {
                    val size = when (block.level) { 1 -> 26f; 2 -> 21f; 3 -> 17f; else -> 15f }
                    w.y += size * 0.5f
                    w.drawSpans(block.spans, size, forceBold = true)
                    w.y += size * 0.35f
                }
                "paragraph" -> {
                    w.y += 6f
                    w.drawSpans(block.spans, 14f)
                    w.y += 6f
                }
                "image" -> block.imagePath?.let { w.drawImage(it) }
            }
        }
        val baos = ByteArrayOutputStream()
        w.finish()
        doc.writeTo(baos)
        doc.close()
        val name = safeName(note) + ".pdf"
        val uri = saveToDownloads(context, name, "application/pdf", baos.toByteArray())
        return Result(uri, "application/pdf", name)
    }

    /** PDF 排版器：按字符折行（兼容中日韩），支持换页 */
    private class PdfWriter(val doc: PdfDocument) {
        val pageW = 595f; val pageH = 842f; val margin = 44f
        private val limitY get() = pageH - margin
        private var pageNo = 0
        private var page: PdfDocument.Page? = null
        private var canvas: Canvas? = null
        var y = margin

        fun newPage() {
            page?.let { doc.finishPage(it) }
            pageNo++
            val p = doc.startPage(PdfDocument.PageInfo.Builder(pageW.toInt(), pageH.toInt(), pageNo).create())
            page = p; canvas = p.canvas; y = margin
        }

        fun finish() { page?.let { doc.finishPage(it) }; page = null }

        private fun ensure(h: Float) { if (y + h > limitY) newPage() }

        fun drawSpans(spans: List<Span>, size: Float, forceBold: Boolean = false) {
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.rgb(0x3A, 0x24, 0x40)
                textSize = size
            }
            val lineH = size * 1.65f
            var x = margin
            ensure(lineH)
            for (span in spans) {
                paint.typeface = when {
                    span.bold && span.italic -> Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
                    span.bold || forceBold -> Typeface.DEFAULT_BOLD
                    span.italic -> Typeface.create(Typeface.DEFAULT, Typeface.ITALIC)
                    else -> Typeface.DEFAULT
                }
                for (ch in span.text) {
                    if (ch == '\n') {
                        x = margin; y += lineH; ensure(lineH); continue
                    }
                    val s = ch.toString()
                    val cw = paint.measureText(s)
                    if (x + cw > pageW - margin) {
                        x = margin; y += lineH; ensure(lineH)
                    }
                    canvas!!.drawText(s, x, y, paint)
                    x += cw
                }
            }
        }

        fun drawImage(path: String) {
            val bmp = decodeSampled(path, 1600) ?: return
            val contentW = pageW - 2 * margin
            val scale = contentW / bmp.width
            val h = bmp.height * scale
            if (y + 8f + h > limitY) newPage()
            y += 8f
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            canvas!!.drawBitmap(bmp, null, RectF(margin, y, margin + contentW, y + h), paint)
            y += h + 14f
        }

        private fun decodeSampled(path: String, maxDim: Int): Bitmap? {
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, o)
            var sample = 1
            while (maxOf(o.outWidth, o.outHeight) / sample > maxDim) sample *= 2
            return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }
    }

    // ───────────────── 公共 ─────────────────
    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")

    private fun imageMime(path: String) = when {
        path.endsWith(".jpg", true) || path.endsWith(".jpeg", true) -> "image/jpeg"
        else -> "image/png"
    }

    private fun safeName(note: Note): String =
        note.title.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifBlank { "便签" }.take(40)

    /** 保存到 Download/jimeng/ 并返回可分享 Uri（Q+ 走 MediaStore；旧系统走 FileProvider） */
    internal fun saveToDownloads(context: Context, displayName: String, mime: String, bytes: ByteArray): Uri {
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/jimeng")
                put(MediaStore.MediaColumns.TITLE, displayName.substringBeforeLast('.'))
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("无法写入下载目录")
            context.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
            return uri
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "jimeng")
            dir.mkdirs()
            val f = File(dir, displayName)
            f.writeBytes(bytes)
            return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
        }
    }
}
