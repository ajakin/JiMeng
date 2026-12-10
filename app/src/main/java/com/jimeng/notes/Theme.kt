package com.jimeng.notes

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.sp

// ───────────────────────── 双主题色板 ─────────────────────────

class JimengPalette(
    val key: String,
    val displayName: String,
    val deep: Color,               // 主深色
    val accent: Color,             // 辅助色
    val warm: Color,               // 暖点缀
    val ink: Color,                // 正文
    val sky: List<Color>,          // 背景天幕渐变
    val button: List<Color>,       // 按钮渐变
    val title: List<Color>,        // 标题渐变
    val card: List<Color>,         // 卡片渐变
    val toolbar: Color,            // 编辑器工具栏
    val chip: Color,               // 工具按钮底
    val item: Color,               // 弹窗条目底
    val surface: Color,            // 白底按钮/导航栏表面
    val field: Color,              // 输入框底
    val colorScheme: ColorScheme
)

/** 主题一：紫粉日落 */
val SunsetPalette = JimengPalette(
    key = "sunset",
    displayName = "紫粉日落",
    deep = Color(0xFF5E3A8C),
    accent = Color(0xFFE8749A),
    warm = Color(0xFFFF9E80),
    ink = Color(0xFF3A2440),
    sky = listOf(Color(0xFFF9F1FD), Color(0xFFFCEFF4), Color(0xFFFFF3EC), Color(0xFFFFFAF6)),
    button = listOf(Color(0xFFA98BE0), Color(0xFFF7A2C4), Color(0xFFFFCBA8)),
    title = listOf(Color(0xFF9B76DE), Color(0xFFF492BC), Color(0xFFFFBE97)),
    card = listOf(Color(0xFFFFFFFF), Color(0xFFFCF5F9)),
    toolbar = Color(0xFFFBEFF5),
    chip = Color(0xFFF2E4EC),
    item = Color(0xFFF8EEF5),
    surface = Color.White,
    field = Color(0x11000000),
    colorScheme = lightColorScheme(
        primary = Color(0xFF5E3A8C),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFEDDDF8),
        onPrimaryContainer = Color(0xFF3B1E5E),
        secondary = Color(0xFFE8749A),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFFFDCE8),
        onSecondaryContainer = Color(0xFF5E1633),
        tertiary = Color(0xFFFF9E80),
        onTertiary = Color.White,
        tertiaryContainer = Color(0xFFFFE4D8),
        onTertiaryContainer = Color(0xFF6B2E17),
        background = Color(0xFFFFF7F3),
        onBackground = Color(0xFF3A2440),
        surface = Color(0xFFFFFBF9),
        onSurface = Color(0xFF3A2440),
        surfaceVariant = Color(0xFFF7E9F1),
        onSurfaceVariant = Color(0xFF6E5166),
        outline = Color(0xFFBC97B0),
    )
)

/** 主题二：青柠夏日（青柠、夏天、海边、晴朗） */
val LimePalette = JimengPalette(
    key = "lime",
    displayName = "青柠夏日",
    deep = Color(0xFF1B7F79),        // 海青
    accent = Color(0xFF7BC74D),      // 青柠
    warm = Color(0xFFFFC845),        // 晴阳黄
    ink = Color(0xFF21453F),         // 青墨
    sky = listOf(Color(0xFFEAF9FF), Color(0xFFE4F6F1), Color(0xFFF1FAE6), Color(0xFFFFFEF8)),
    // 渐变方向：左上 → 右下；色序 浅蓝 199° → 海青 172° → 青柠 98° → 黄绿 72°（海边走向阳光）
    button = listOf(Color(0xFF8ED2F2), Color(0xFF54C6B6), Color(0xFF62C99A), Color(0xFF85CE5A), Color(0xFFCDE575)),
    title = listOf(Color(0xFF87CEF2), Color(0xFF35B4C0), Color(0xFF43BF9E), Color(0xFF74C256), Color(0xFFC2DE66)),
    card = listOf(Color(0xFFFFFFFF), Color(0xFFF0FAF4)),
    toolbar = Color(0xFFE9F6F0),
    chip = Color(0xFFE0F0E8),
    item = Color(0xFFEAF4EE),
    surface = Color.White,
    field = Color(0x11000000),
    colorScheme = lightColorScheme(
        primary = Color(0xFF1B7F79),
        onPrimary = Color.White,
        primaryContainer = Color(0xFFCDEDE8),
        onPrimaryContainer = Color(0xFF0E4541),
        secondary = Color(0xFF7BC74D),
        onSecondary = Color.White,
        secondaryContainer = Color(0xFFE3F5D2),
        onSecondaryContainer = Color(0xFF2E5417),
        tertiary = Color(0xFFFFC845),
        onTertiary = Color(0xFF5A4300),
        tertiaryContainer = Color(0xFFFFEFC4),
        onTertiaryContainer = Color(0xFF5A4300),
        background = Color(0xFFF4FBF7),
        onBackground = Color(0xFF21453F),
        surface = Color(0xFFFCFEFB),
        onSurface = Color(0xFF21453F),
        surfaceVariant = Color(0xFFE2F1EB),
        onSurfaceVariant = Color(0xFF55756D),
        outline = Color(0xFF7FA79E),
    )
)

/** 主题三：暗夜极光（深空夜幕 + 极光色——暗色不纯黑，天幕有色相漂移、按钮为极光弧） */
val AuroraPalette = JimengPalette(
    key = "aurora",
    displayName = "暗夜极光",
    deep = Color(0xFFA78BFA),        // 极光紫（暗底主文字/强调）
    accent = Color(0xFF5EEAD4),      // 极光青
    warm = Color(0xFFFBBF77),        // 暖琥珀
    ink = Color(0xFFECEAF7),         // 星雾白（正文）
    // 天幕：深空蓝 → 午夜靛 → 星云紫，底角沉入梅紫（不是死黑）
    sky = listOf(Color(0xFF0B0E26), Color(0xFF141640), Color(0xFF1E1B4E), Color(0xFF2A1D4A)),
    // 极光弧：青 → 靛 → 紫 → 粉
    button = listOf(Color(0xFF67E8F9), Color(0xFF818CF8), Color(0xFFC084FC), Color(0xFFF472B6)),
    title = listOf(Color(0xFFA5F3FC), Color(0xFFA5B4FC), Color(0xFFD8B4FE), Color(0xFFF9A8D4)),
    // 暗玻璃卡片：比天幕轻一档的蓝紫玻璃
    card = listOf(Color(0xFF1A1F40), Color(0xFF22264E), Color(0xFF2A2350)),
    toolbar = Color(0xFF1C2142),
    chip = Color(0xFF272D55),
    item = Color(0xFF242A50),
    surface = Color(0xFF20264A),
    field = Color(0x2EFFFFFF),
    colorScheme = darkColorScheme(
        primary = Color(0xFFA78BFA),
        onPrimary = Color(0xFF1B1240),
        primaryContainer = Color(0xFF3B2F70),
        onPrimaryContainer = Color(0xFFE6DDFF),
        secondary = Color(0xFF5EEAD4),
        onSecondary = Color(0xFF073B36),
        secondaryContainer = Color(0xFF1D4B47),
        onSecondaryContainer = Color(0xFFB2F5EA),
        tertiary = Color(0xFFFBBF77),
        onTertiary = Color(0xFF45310A),
        tertiaryContainer = Color(0xFF5C4312),
        onTertiaryContainer = Color(0xFFFFE1A8),
        background = Color(0xFF0B0E26),
        onBackground = Color(0xFFECEAF7),
        surface = Color(0xFF12162F),
        onSurface = Color(0xFFECEAF7),
        surfaceVariant = Color(0xFF232849),
        onSurfaceVariant = Color(0xFFA9A4CC),
        outline = Color(0xFF6F6A99),
    )
)

// ───────────────────────── 全局主题状态 ─────────────────────────

object JimengThemeState {
    var palette by mutableStateOf(SunsetPalette)
    var fontScale by mutableStateOf(1f)
}

// ── 兼容既有调用点的语义色访问器（随主题动态变化） ──
val SunsetDeepPurple: Color get() = JimengThemeState.palette.deep
val SunsetPurple: Color get() = JimengThemeState.palette.accent
val SunsetPink: Color get() = JimengThemeState.palette.accent
val SunsetPeach: Color get() = JimengThemeState.palette.warm
val SunsetInk: Color get() = JimengThemeState.palette.ink
val EditorToolbarBg: Color get() = JimengThemeState.palette.toolbar
val EditorChipBg: Color get() = JimengThemeState.palette.chip
val ExportItemBg: Color get() = JimengThemeState.palette.item
val PaletteSurface: Color get() = JimengThemeState.palette.surface
val InputFieldBg: Color get() = JimengThemeState.palette.field

// ── 渐变统一方向：左上角 → 右下角（色序：紫粉主题 紫→黄；青柠主题 浅蓝→黄绿） ──
// 按色表缓存 Brush，避免滚动时反复创建 shader
private val diagCache = mutableMapOf<List<Color>, Brush>()
private fun diag(colors: List<Color>): Brush = diagCache.getOrPut(colors) {
    Brush.linearGradient(colors, start = Offset.Zero, end = Offset.Infinite)
}

val SunsetSkyGradient: Brush get() = diag(JimengThemeState.palette.sky)
val SunsetButtonGradient: Brush get() = diag(JimengThemeState.palette.button)
val SunsetTitleGradient: Brush get() = diag(JimengThemeState.palette.title)
val SunsetCardGradient: Brush get() = diag(JimengThemeState.palette.card)

// ───────────────────────── 主题包装 ─────────────────────────

/** Ji·Meng 字标艺术字体（Great Vibes 书法斜体） */
val JimengWordmarkFont = FontFamily(Font(R.font.playfair_italic))

private val JimengTypography = Typography(
    headlineLarge = TextStyle(fontSize = 32.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 26.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 22.sp),
)

@Composable
fun JimengTheme(content: @Composable () -> Unit) {
    val density = LocalDensity.current
    // 字体大小：整体缩放 fontScale
    CompositionLocalProvider(
        LocalDensity provides Density(density.density, density.fontScale * JimengThemeState.fontScale)
    ) {
        MaterialTheme(
            colorScheme = JimengThemeState.palette.colorScheme,
            typography = JimengTypography,
            content = content
        )
    }
}
