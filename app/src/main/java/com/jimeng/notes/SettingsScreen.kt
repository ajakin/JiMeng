package com.jimeng.notes

import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ───────────────────────── 设置持久化 ─────────────────────────

object SettingsStore {
    private const val PREFS = "jimeng_settings"
    private const val K_THEME = "theme_key"
    private const val K_FONT = "font_scale"

    fun load(context: Context) {
        val sp = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        JimengThemeState.palette = when (sp.getString(K_THEME, "sunset")) {
            "lime" -> LimePalette
            "aurora" -> AuroraPalette
            else -> SunsetPalette
        }
        JimengThemeState.fontScale = sp.getFloat(K_FONT, 1f)
    }

    fun save(context: Context, themeKey: String, fontScale: Float) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString(K_THEME, themeKey)
            .putFloat(K_FONT, fontScale)
            .apply()
    }
}

// ───────────────────────── 设置界面 ─────────────────────────

private val FontSizes = listOf(
    Triple("小", 0.85f, 13),
    Triple("标准", 1f, 16),
    Triple("大", 1.18f, 19),
    Triple("特大", 1.4f, 23),
)

@Composable
fun SettingsScreen(onDataChanged: () -> Unit = {}) {
    val context = LocalContext.current
    var themeKey by remember { mutableStateOf(JimengThemeState.palette.key) }
    var fontScale by remember { mutableStateOf(JimengThemeState.fontScale) }

    fun apply(theme: JimengPalette, fs: Float) {
        JimengThemeState.palette = theme
        JimengThemeState.fontScale = fs
        themeKey = theme.key
        fontScale = fs
        SettingsStore.save(context, theme.key, fs)
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        // 渐变标题字
        Text(
            "设置",
            fontSize = 30.sp,
            fontWeight = FontWeight.Bold,
            style = MaterialTheme.typography.headlineLarge.copy(brush = SunsetTitleGradient)
        )
        Spacer(Modifier.height(6.dp))
        Text("让 jimeng 更合手", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(24.dp))

        // ── 主题 ──
        SettingSectionTitle("主题")
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ThemeCard(
                palette = SunsetPalette,
                selected = themeKey == "sunset",
                modifier = Modifier.weight(1f)
            ) { apply(SunsetPalette, fontScale) }
            ThemeCard(
                palette = LimePalette,
                selected = themeKey == "lime",
                modifier = Modifier.weight(1f)
            ) { apply(LimePalette, fontScale) }
            ThemeCard(
                palette = AuroraPalette,
                selected = themeKey == "aurora",
                modifier = Modifier.weight(1f)
            ) { apply(AuroraPalette, fontScale) }
        }

        Spacer(Modifier.height(30.dp))

        // ── 字体大小 ──
        SettingSectionTitle("字体大小")
        Spacer(Modifier.height(12.dp))
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = PaletteSurface.copy(alpha = 0.75f))
        ) {
            Column(Modifier.padding(18.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FontSizes.forEach { (label, scale, _) ->
                        val active = fontScale == scale
                        val bgMod = if (active) Modifier.background(SunsetButtonGradient, RoundedCornerShape(14.dp))
                        else Modifier.background(InputFieldBg, RoundedCornerShape(14.dp))
                        Box(
                            bgMod
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(RoundedCornerShape(14.dp))
                                .clickable { apply(JimengThemeState.palette, scale) }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                label,
                                fontSize = 14.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                color = if (active) Color.White else SunsetInk
                            )
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                // 预览
                Text("预览 Preview 123", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = SunsetInk)
                Spacer(Modifier.height(4.dp))
                Text("便签的正文会以这个大小显示", fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        Spacer(Modifier.height(30.dp))

        // ── 数据备份 ──
        SettingSectionTitle("数据备份")
        Spacer(Modifier.height(12.dp))
        DataBackupCard(onDataChanged = onDataChanged)

        Spacer(Modifier.height(30.dp))

        // ── 关于 ──
        SettingSectionTitle("关于")
        Spacer(Modifier.height(12.dp))
        Card(
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(containerColor = PaletteSurface.copy(alpha = 0.75f))
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("jimeng", fontWeight = FontWeight.Bold, color = SunsetDeepPurple)
                Spacer(Modifier.height(4.dp))
                Text("版本 0.2.0 · 把便签，带在身边", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(40.dp))
    }
}

@Composable
private fun SettingSectionTitle(text: String) {
    Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = SunsetInk)
}

/** 数据备份卡：全量备份到 下载/jimeng/ + 从备份恢复（防卸载/更新丢数据） */
@Composable
private fun DataBackupCard(onDataChanged: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var lastBackup by remember { mutableStateOf(BackupManager.lastBackupTime(context)) }
    val fmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault()) }

    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null && !busy) {
            busy = true
            scope.launch {
                val r = withContext(Dispatchers.IO) { BackupManager.restoreFrom(context, uri) }
                busy = false
                r.onSuccess { (added, updated) ->
                    onDataChanged()
                    android.widget.Toast.makeText(
                        context, "恢复完成：新增 $added 条，更新 $updated 条", android.widget.Toast.LENGTH_LONG
                    ).show()
                }.onFailure {
                    android.widget.Toast.makeText(context, "恢复失败：${it.message}", android.widget.Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = PaletteSurface.copy(alpha = 0.75f))
    ) {
        Column(Modifier.padding(18.dp)) {
            Text(
                "把全部便签（含图片）打包到 下载/jimeng/。卸载重装或换手机时，从备份一键恢复，更新不丢数据。",
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                // 备份（主操作，渐变）
                Surface(
                    onClick = {
                        if (!busy) {
                            busy = true
                            scope.launch {
                                val r = withContext(Dispatchers.IO) { BackupManager.backupAll(context) }
                                busy = false
                                r.onSuccess { name ->
                                    lastBackup = BackupManager.lastBackupTime(context)
                                    android.widget.Toast.makeText(context, "已备份到 下载/jimeng/$name", android.widget.Toast.LENGTH_LONG).show()
                                }.onFailure {
                                    android.widget.Toast.makeText(context, "备份失败：${it.message}", android.widget.Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    },
                    shape = RoundedCornerShape(16.dp),
                    color = Color.Transparent,
                    shadowElevation = 5.dp
                ) {
                    Box(
                        Modifier.background(SunsetButtonGradient, RoundedCornerShape(16.dp))
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                    ) {
                        Text(if (busy) "处理中…" else "备份全部便签", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                // 恢复（次操作，表面底）
                Surface(
                    onClick = { if (!busy) restorePicker.launch(arrayOf("application/zip", "*/*")) },
                    shape = RoundedCornerShape(16.dp),
                    color = PaletteSurface,
                    shadowElevation = 3.dp
                ) {
                    Box(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                        Text("从备份恢复", color = SunsetDeepPurple, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(
                if (lastBackup > 0) "上次备份：${fmt.format(Date(lastBackup))} · 每天会自动备份一次" else "还没有备份过 · 每天会自动备份一次",
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 主题选择卡：渐变预览 + 名称 + 选中态 */
@Composable
private fun ThemeCard(palette: JimengPalette, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(modifier.clickable(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(120.dp)
                .shadow(if (selected) 10.dp else 3.dp, RoundedCornerShape(20.dp))
                .clip(RoundedCornerShape(20.dp))
                .background(Brush.linearGradient(palette.sky, start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite))
        ) {
            // 渐变色带预览
            Box(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .height(44.dp)
                    .background(Brush.linearGradient(palette.button, start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite))
            )
            // 选中勾
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(10.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(Brush.linearGradient(palette.button, start = androidx.compose.ui.geometry.Offset.Zero, end = androidx.compose.ui.geometry.Offset.Infinite))
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                ) { Text("✓", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            palette.displayName,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) SunsetDeepPurple else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
