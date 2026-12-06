package com.jimeng.notes

import android.content.Context
import android.util.Base64
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.json.JSONArray
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL

/** 同步传输格式：便签 + 图片（文件名 → base64） */
@Serializable
data class WireNote(
    val id: String,
    val title: String,
    val blocks: List<Block>,
    val createdAt: Long,
    val updatedAt: Long,
    val images: Map<String, String> = emptyMap()
)

/**
 * 局域网同步：
 * - 主端：HTTP 服务暴露 /api/notes 与 /api/note/{id}，只提供勾选的便签
 * - 从端：输入主端 IP:端口，拉取主端选定内容落库
 */
object LanSync {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile var running = false
    @Volatile var selectedIds: Set<String> = emptySet()
    var onEvent: (String) -> Unit = {}

    private var serverSocket: ServerSocket? = null

    /** 当前设备局域网 IPv4 */
    fun localIp(): String {
        val interfaces = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
        for (ni in interfaces) {
            if (!ni.isUp || ni.isLoopback) continue
            for (addr in ni.inetAddresses) {
                if (addr is Inet4Address && !addr.isLoopbackAddress) {
                    return addr.hostAddress ?: continue
                }
            }
        }
        return "未获取到"
    }

    // ───────────────────────── 主端：HTTP 服务 ─────────────────────────

    fun startServer(context: Context, port: Int) {
        if (running) return
        Thread {
            try {
                val ss = ServerSocket()
                ss.reuseAddress = true
                ss.bind(InetSocketAddress(port))
                serverSocket = ss
                running = true
                onEvent("服务已开启：端口 $port，等待从端接收")
                while (running) {
                    val socket = try { ss.accept() } catch (e: Exception) { break }
                    handleClient(context, socket)
                }
            } catch (e: Exception) {
                onEvent("启动失败：${e.message}")
            } finally {
                running = false
            }
        }.start()
    }

    fun stopServer() {
        running = false
        runCatching { serverSocket?.close() }
        serverSocket = null
        onEvent("服务已停止")
    }

    private fun handleClient(context: Context, socket: Socket) {
        Thread {
            try {
                socket.use { s ->
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val requestLine = reader.readLine() ?: return@use
                    var contentLength = 0
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isBlank()) break
                        if (line.lowercase().startsWith("content-length:")) {
                            contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
                        }
                    }
                    // 丢弃请求体（只服务 GET）
                    var remaining = contentLength
                    while (remaining > 0) {
                        val c = reader.read()
                        if (c < 0) break
                        remaining--
                    }
                    val path = requestLine.split(" ").getOrNull(1) ?: "/"
                    val body = when {
                        path == "/api/ping" -> """{"ok":true}"""
                        path == "/api/notes" -> buildNotesList(context)
                        path.startsWith("/api/note/") -> buildNotePayload(context, path.removePrefix("/api/note/"))
                        else -> null
                    }
                    val bytes = (body ?: """{"error":"not found"}""").toByteArray(Charsets.UTF_8)
                    val status = if (body != null) "200 OK" else "404 Not Found"
                    val header = "HTTP/1.1 $status\r\n" +
                        "Content-Type: application/json; charset=utf-8\r\n" +
                        "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                    s.getOutputStream().write(header.toByteArray(Charsets.US_ASCII))
                    s.getOutputStream().write(bytes)
                    s.getOutputStream().flush()
                    onEvent("从端已拉取：$path")
                }
            } catch (e: Exception) {
                onEvent("请求异常：${e.message}")
            }
        }.start()
    }

    private fun buildNotesList(context: Context): String {
        val arr = JSONArray()
        NoteRepository.listNotes(context)
            .filter { it.id in selectedIds }
            .forEach { arr.put(it.id) }
        return arr.toString()
    }

    private fun buildNotePayload(context: Context, id: String): String? {
        val note = NoteRepository.loadNote(context, id) ?: return null
        val images = mutableMapOf<String, String>()
        for (b in note.blocks) {
            if (b.type == "image") {
                val path = b.imagePath ?: continue
                val f = File(path)
                if (f.exists()) {
                    images[f.name] = Base64.encodeToString(f.readBytes(), Base64.NO_WRAP)
                }
            }
        }
        val wire = WireNote(note.id, note.title, note.blocks, note.createdAt, note.updatedAt, images)
        return json.encodeToString(WireNote.serializer(), wire)
    }

    // ───────────────────────── 从端：拉取 ─────────────────────────

    /** 从主端拉取选定便签，返回接收条数 */
    fun pullFrom(context: Context, host: String, port: Int): Result<Int> = runCatching {
        val listRaw = httpGet("http://$host:$port/api/notes")
        val ids = JSONArray(listRaw)
        var count = 0
        for (i in 0 until ids.length()) {
            val id = ids.getString(i)
            val payload = httpGet("http://$host:$port/api/note/$id")
            saveWire(context, payload)
            count++
        }
        count
    }

    private fun saveWire(context: Context, payload: String) {
        val wire = json.decodeFromString(WireNote.serializer(), payload)
        val blocks = wire.blocks.map { b ->
            if (b.type == "image" && b.imagePath != null) {
                val name = File(b.imagePath!!).name
                val data = wire.images[name]
                if (data != null) {
                    val bytes = Base64.decode(data, Base64.DEFAULT)
                    val ext = name.substringAfterLast('.', "png")
                    b.copy(imagePath = NoteRepository.saveImageBytes(context, wire.id, bytes, ext))
                } else b
            } else b
        }
        val note = Note(wire.id, wire.title, blocks, wire.createdAt, wire.updatedAt)
        NoteRepository.saveNote(context, note)
    }

    private fun httpGet(url: String): String {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 10000
        conn.readTimeout = 60000
        try {
            return conn.inputStream.bufferedReader().readText()
        } finally {
            conn.disconnect()
        }
    }
}
