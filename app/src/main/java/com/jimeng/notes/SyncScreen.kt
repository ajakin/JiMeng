package com.jimeng.notes

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun SyncScreen() {
    val context = LocalContext.current
    var isMaster by remember { mutableStateOf(true) }
    var portText by remember { mutableStateOf("5683") }
    var serverRunning by remember { mutableStateOf(LanSync.running) }
    var statusText by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(setOf<String>()) }
    var refreshTick by remember { mutableStateOf(0) }
    var slaveIp by remember { mutableStateOf("") }

    val notes = remember(refreshTick) { NoteRepository.listNotes(context) }
    val ip = remember { LanSync.localIp() }

    LaunchedEffect(Unit) {
        LanSync.onEvent = { msg -> statusText = msg }
        serverRunning = LanSync.running
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Text(
            "同步",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.headlineLarge.copy(brush = SunsetTitleGradient)
        )
        Spacer(Modifier.height(6.dp))
        Text("局域网内便签互传，无需联网", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(20.dp))

        // ── 设备信息卡：IP + 端口 ──
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = PaletteSurface.copy(alpha = 0.8f))
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("当前设备 IP", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Text(ip, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = SunsetDeepPurple)
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("同步端口", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(16.dp))
                    BasicTextField(
                        value = portText,
                        onValueChange = { s -> portText = s.filter { it.isDigit() }.take(5) },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = SunsetInk),
                        cursorBrush = SolidColor(SunsetPink),
                        modifier = Modifier
                            .width(110.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(InputFieldBg)
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // ── 角色选择 ──
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            RoleChip("主端（发送）", isMaster, Modifier.weight(1f)) { isMaster = true }
            RoleChip("从端（接收）", !isMaster, Modifier.weight(1f)) { isMaster = false }
        }

        Spacer(Modifier.height(18.dp))

        if (isMaster) {
            // ── 主端：勾选便签 + 开启服务 ──
            Text("选择要同步的便签", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SunsetInk)
            Spacer(Modifier.height(10.dp))
            if (notes.isEmpty()) {
                Text("暂无便签", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            notes.forEach { note ->
                val checked = note.id in selectedIds
                Card(
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = PaletteSurface.copy(alpha = 0.7f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clickable {
                            selectedIds = if (checked) selectedIds - note.id else selectedIds + note.id
                        }
                ) {
                    Row(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        val checkBg = if (checked) Modifier.background(SunsetButtonGradient, RoundedCornerShape(6.dp))
                        else Modifier.background(Color(0x22000000), RoundedCornerShape(6.dp))
                        Box(
                            checkBg
                                .size(20.dp)
                                .clip(RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center
                        ) { if (checked) Text("✓", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                        Spacer(Modifier.width(12.dp))
                        Text(note.title, fontSize = 15.sp, color = SunsetInk, maxLines = 1, modifier = Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            // 开启/停止服务
            SyncActionButton(
                label = when {
                    serverRunning -> "停止同步服务"
                    else -> "开启同步服务（已选 ${selectedIds.size} 条）"
                },
                active = serverRunning
            ) {
                val port = portText.toIntOrNull()
                if (port == null || port !in 1..65535) {
                    Toast.makeText(context, "端口无效", Toast.LENGTH_SHORT).show()
                } else if (!serverRunning && selectedIds.isEmpty()) {
                    Toast.makeText(context, "请先勾选要同步的便签", Toast.LENGTH_SHORT).show()
                } else {
                    LanSync.selectedIds = selectedIds
                    if (serverRunning) {
                        LanSync.stopServer()
                        serverRunning = false
                    } else {
                        LanSync.startServer(context, port)
                        serverRunning = true
                    }
                }
            }
            if (serverRunning) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "服务运行中，在从端输入 $ip:$portText 即可接收",
                    fontSize = 12.sp, color = SunsetDeepPurple
                )
            }
        } else {
            // ── 从端：填主端地址 + 接收 ──
            Text("主端地址", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = SunsetInk)
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = slaveIp,
                onValueChange = { slaveIp = it.filter { c -> c.isDigit() || c == '.' } },
                singleLine = true,
                textStyle = TextStyle(fontSize = 16.sp, color = SunsetInk),
                cursorBrush = SolidColor(SunsetPink),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(InputFieldBg)
                    .padding(14.dp),
                decorationBox = { inner ->
                    if (slaveIp.isEmpty()) {
                        Text("主端 IP，如 192.168.1.5", fontSize = 15.sp, color = MaterialTheme.colorScheme.outline)
                    }
                    inner()
                }
            )
            Spacer(Modifier.height(6.dp))
            Text("端口使用上方设置：${portText}", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

            Spacer(Modifier.height(18.dp))
            SyncActionButton(label = "接收主端选定便签", active = false) {
                val port = portText.toIntOrNull()
                if (slaveIp.isBlank()) {
                    Toast.makeText(context, "请填写主端 IP", Toast.LENGTH_SHORT).show()
                } else if (port == null || port !in 1..65535) {
                    Toast.makeText(context, "端口无效", Toast.LENGTH_SHORT).show()
                } else {
                    statusText = "正在接收…"
                    Thread {
                        val result = LanSync.pullFrom(context, slaveIp, port)
                        result.onSuccess { n ->
                            statusText = "已接收 $n 条便签"
                            refreshTick++
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                Toast.makeText(context, "已接收 $n 条便签", Toast.LENGTH_SHORT).show()
                            }
                        }.onFailure {
                            statusText = "接收失败：${it.message}"
                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                Toast.makeText(context, "接收失败：${it.message}", Toast.LENGTH_LONG).show()
                            }
                        }
                    }.start()
                }
            }
        }

        // ── 状态栏 ──
        if (statusText.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            Card(
                shape = RoundedCornerShape(14.dp),
                colors = CardDefaults.cardColors(containerColor = PaletteSurface.copy(alpha = 0.7f))
            ) {
                Text(
                    statusText,
                    fontSize = 13.sp,
                    color = SunsetDeepPurple,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
                )
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun RoleChip(text: String, active: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val bg = if (active) Modifier.background(SunsetButtonGradient, RoundedCornerShape(16.dp))
    else Modifier.background(PaletteSurface.copy(alpha = 0.7f), RoundedCornerShape(16.dp))
    Box(
        bg
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            color = if (active) Color.White else SunsetDeepPurple
        )
    }
}

@Composable
private fun SyncActionButton(label: String, active: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(22.dp),
        color = Color.Transparent,
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Box(
            Modifier
                .background(
                    if (active) Brush.horizontalGradient(listOf(Color(0xFFB0707A), Color(0xFFD08088)))
                    else SunsetButtonGradient,
                    RoundedCornerShape(22.dp)
                )
                .padding(vertical = 16.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
    }
}
