package com.niconn.app

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** 一套主题色板：深色 Matte Graphite 与暖白浅色版。 */
data class GraphitePalette(
    val isDark: Boolean,
    val bg: Color,
    val surface: Color,
    val surfaceHigh: Color,
    val surfaceHigher: Color,
    val track: Color,
    val line: Color,
    val lineStrong: Color,
    val hairlineOnDark: Color,
    val text: Color,
    val textDim: Color,
    val muted: Color,
    /** 亮琥珀：用于填充块（主按钮、选中方块、快门内芯、勾选徽标）。 */
    val accent: Color,
    /** 琥珀文字色：深色主题同 accent，浅色主题压暗以保证文字对比度。 */
    val accentText: Color,
    val accentInk: Color,
    val accentSoft: Color,
    val accentLine: Color,
    val ok: Color,
    val danger: Color,
    val dangerSoft: Color,
    val scrim: Color,
    val scrimStrong: Color,
    val glass: Color,
    val glassLine: Color,
) {
    companion object {
        val Dark = GraphitePalette(
            isDark = true,
            bg = Color(0xFF101113),
            surface = Color(0xFF191B1E),
            surfaceHigh = Color(0xFF22252A),
            surfaceHigher = Color(0xFF2C3036),
            track = Color(0xFF141619),
            line = Color(0x0FFFFFFF),
            lineStrong = Color(0x1FFFFFFF),
            hairlineOnDark = Color(0x1AFFFFFF),
            text = Color(0xFFECECEA),
            textDim = Color(0xFFC7C9CC),
            muted = Color(0xFF858B94),
            accent = Color(0xFFE0A030),
            accentText = Color(0xFFE0A030),
            accentInk = Color(0xFF1A1305),
            accentSoft = Color(0x24E0A030),
            accentLine = Color(0x66E0A030),
            ok = Color(0xFF4CD07D),
            danger = Color(0xFFFF5A4E),
            dangerSoft = Color(0x22FF5A4E),
            scrim = Color(0x99000000),
            scrimStrong = Color(0xCC0B0C0E),
            glass = Color(0x9E101113),
            glassLine = Color(0x26FFFFFF),
        )

        val Light = GraphitePalette(
            isDark = false,
            bg = Color(0xFFF2F1EE),
            surface = Color(0xFFFFFFFF),
            surfaceHigh = Color(0xFFEAE8E2),
            surfaceHigher = Color(0xFFDDDAD2),
            track = Color(0xFFE6E4DE),
            line = Color(0x14000000),
            lineStrong = Color(0x24000000),
            hairlineOnDark = Color(0x1AFFFFFF),
            text = Color(0xFF1A1B1D),
            textDim = Color(0xFF3B3E43),
            muted = Color(0xFF70747B),
            accent = Color(0xFFE0A030),
            accentText = Color(0xFF9A630B),
            accentInk = Color(0xFF1A1305),
            accentSoft = Color(0x33E0A030),
            accentLine = Color(0x80C88614),
            ok = Color(0xFF1F9D55),
            danger = Color(0xFFD23B30),
            dangerSoft = Color(0x1FD23B30),
            scrim = Color(0x66000000),
            scrimStrong = Color(0xCC0B0C0E),
            glass = Color(0xD9FFFFFF),
            glassLine = Color(0x1F000000),
        )
    }
}

val LocalGraphite = staticCompositionLocalOf { GraphitePalette.Dark }

/** 强制使用深色色板（取景页、相册大图浮层等沉浸场景）。 */
@Composable
fun ForceDarkGraphite(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalGraphite provides GraphitePalette.Dark, content = content)
}

/**
 * 主题入口：提供色板 + MaterialTheme + 系统栏明暗图标。
 * dark=true 深色（Matte Graphite），false 浅色（暖白纸张感）。
 */
@Composable
fun GraphiteTheme(dark: Boolean, content: @Composable () -> Unit) {
    val palette = if (dark) GraphitePalette.Dark else GraphitePalette.Light
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = view.context.findActivity()?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = !dark
                isAppearanceLightNavigationBars = !dark
            }
            @Suppress("DEPRECATION")
            window.statusBarColor = palette.bg.toArgb()
            @Suppress("DEPRECATION")
            window.navigationBarColor = palette.bg.toArgb()
        }
    }
    CompositionLocalProvider(LocalGraphite provides palette) {
        MaterialTheme(
            colorScheme = if (dark) {
                darkColorScheme(
                    primary = palette.accent,
                    onPrimary = palette.accentInk,
                    secondary = palette.accent,
                    onSecondary = palette.accentInk,
                    error = palette.danger,
                    background = palette.bg,
                    onBackground = palette.text,
                    surface = palette.surface,
                    onSurface = palette.text,
                    surfaceVariant = palette.surfaceHigh,
                    onSurfaceVariant = palette.muted,
                    outline = palette.muted,
                    outlineVariant = palette.line,
                )
            } else {
                lightColorScheme(
                    primary = palette.accentText,
                    onPrimary = Color.White,
                    secondary = palette.accentText,
                    onSecondary = Color.White,
                    error = palette.danger,
                    background = palette.bg,
                    onBackground = palette.text,
                    surface = palette.surface,
                    onSurface = palette.text,
                    surfaceVariant = palette.surfaceHigh,
                    onSurfaceVariant = palette.muted,
                    outline = palette.muted,
                    outlineVariant = palette.line,
                )
            },
            content = content,
        )
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Matte Graphite 设计系统 —— 深色专业相机风 + 浅色模式。
 * 颜色读取当前 CompositionLocal 色板，切换主题时全应用即时生效。
 */
object Graphite {
    // 表面
    val bg: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.bg
    val surface: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.surface
    val surfaceHigh: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.surfaceHigh
    val surfaceHigher: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.surfaceHigher
    val track: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.track

    // 线条
    val line: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.line
    val lineStrong: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.lineStrong
    val hairlineOnDark: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.hairlineOnDark

    // 文字
    val text: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.text
    val textDim: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.textDim
    val muted: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.muted

    // 强调与语义色
    val accent: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.accent
    val accentText: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.accentText
    val accentInk: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.accentInk
    val accentSoft: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.accentSoft
    val accentLine: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.accentLine
    val ok: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.ok
    val danger: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.danger
    val dangerSoft: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.dangerSoft

    // 浮层 / 玻璃
    val scrim: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.scrim
    val scrimStrong: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.scrimStrong
    val glass: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.glass
    val glassLine: Color @Composable @ReadOnlyComposable get() = LocalGraphite.current.glassLine

    // 形状
    val cardShape = RoundedCornerShape(24.dp)
    val buttonShape = RoundedCornerShape(18.dp)
    val chipShape = RoundedCornerShape(14.dp)
    val pillShape = RoundedCornerShape(50)
}

/** 动效规范：进入用 ease-out 快，退出用 ease-in 短；交互反馈用轻微弹簧。 */
object Motion {
    val easeOut = CubicBezierEasing(0.2f, 0f, 0f, 1f)
    val easeIn = CubicBezierEasing(0.4f, 0f, 1f, 1f)
    const val FAST = 160
    const val MEDIUM = 240
    const val SLOW = 340
    val pressSpring = spring<Float>(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
    val slideSpring = spring<Float>(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
}

/** 按压缩放反馈：需要传入 clickable 使用的同一个 interactionSource。 */
@Composable
fun rememberPressScale(interaction: MutableInteractionSource, pressedScale: Float = 0.96f): Float {
    val pressed by interaction.collectIsPressedAsState()
    return animateFloatAsState(
        targetValue = if (pressed) pressedScale else 1f,
        animationSpec = Motion.pressSpring,
        label = "pressScale",
    ).value
}

/** 页面大标题（32sp Bold，紧字距）。 */
@Composable
fun GraphiteLargeTitle(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Graphite.text,
        fontSize = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = (-0.5).sp,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 10.dp),
    )
}

/** 分组小节标题。 */
@Composable
fun GraphiteSectionHeader(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        color = Graphite.muted,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        letterSpacing = 0.5.sp,
        modifier = modifier.padding(start = 32.dp, end = 32.dp, top = 14.dp, bottom = 8.dp),
    )
}

/** 炭灰分层卡片：surface + 24dp 圆角 + 细描边。 */
@Composable
fun GraphiteCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    color: Color = Graphite.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = Graphite.cardShape
    val base = modifier.fillMaxWidth().clip(shape).background(color).border(1.dp, Graphite.line, shape)
    if (onClick != null) {
        val interaction = remember { MutableInteractionSource() }
        val scale = rememberPressScale(interaction, 0.985f)
        Column(
            modifier = base
                .graphicsLayer { scaleX = scale; scaleY = scale }
                .clickable(interactionSource = interaction, indication = null, onClick = onClick),
            content = content,
        )
    } else {
        Column(modifier = base, content = content)
    }
}

/** 琥珀填充主按钮：深色文字、按压缩放。 */
@Composable
fun GraphitePrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction)
    Button(
        onClick = onClick,
        enabled = enabled,
        interactionSource = interaction,
        colors = ButtonDefaults.buttonColors(
            containerColor = Graphite.accent,
            contentColor = Graphite.accentInk,
            disabledContainerColor = Graphite.surfaceHigh,
            disabledContentColor = Graphite.muted,
        ),
        shape = Graphite.buttonShape,
        elevation = null,
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.3.sp)
    }
}

/** 深色次级按钮。 */
@Composable
fun GraphiteSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    color: Color = Graphite.text,
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction)
    Button(
        onClick = onClick,
        interactionSource = interaction,
        colors = ButtonDefaults.buttonColors(
            containerColor = Graphite.surfaceHigh,
            contentColor = color,
        ),
        shape = Graphite.buttonShape,
        elevation = null,
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** 圆形深色图标按钮（玻璃感）。 */
@Composable
fun GraphiteIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Int = 36,
    background: Color = Graphite.surfaceHigh,
    tint: Color = Graphite.text,
) {
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.9f)
    Box(
        modifier = modifier
            .size(size.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clip(CircleShape)
            .background(background)
            .border(1.dp, Graphite.line, CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint, modifier = Modifier.size((size * 0.48f).dp))
    }
}

/** 分段选择器：深色轨道 + 滑动指示块。 */
@Composable
fun <T> GraphiteSegmented(
    options: List<T>,
    selected: T,
    modifier: Modifier = Modifier,
    height: Dp = 40.dp,
    fontSize: Int = 13,
    label: (T) -> String = { it.toString() },
    onSelect: (T) -> Unit,
) {
    val index = options.indexOf(selected).coerceAtLeast(0)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(Graphite.track)
            .border(1.dp, Graphite.line, RoundedCornerShape(12.dp))
            .padding(3.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            if (options.isNotEmpty()) {
                val itemWidth = maxWidth / options.size
                val offsetX by animateDpAsState(
                    targetValue = itemWidth * index,
                    animationSpec = spring(dampingRatio = 0.82f, stiffness = Spring.StiffnessMediumLow),
                    label = "segmented",
                )
                Box(
                    Modifier
                        .offset(x = offsetX)
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(9.dp))
                        .background(Graphite.surfaceHigher)
                        .border(1.dp, Graphite.lineStrong, RoundedCornerShape(9.dp)),
                )
            }
            Row(Modifier.fillMaxSize()) {
                options.forEach { option ->
                    val isSelected = option == selected
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(9.dp))
                            .clickable { onSelect(option) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label(option),
                            fontSize = fontSize.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            color = if (isSelected) Graphite.text else Graphite.muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

/** 深色开关：琥珀轨道 + 深色滑块。 */
@Composable
fun GraphiteSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Graphite.accentInk,
            checkedTrackColor = Graphite.accent,
            checkedBorderColor = Graphite.accent,
            uncheckedThumbColor = Graphite.muted,
            uncheckedTrackColor = Graphite.track,
            uncheckedBorderColor = Graphite.lineStrong,
            disabledCheckedTrackColor = Graphite.surfaceHigh,
            disabledUncheckedTrackColor = Graphite.track,
        ),
    )
}

@Composable
fun GraphiteDivider(modifier: Modifier = Modifier, startInset: Int = 0) {
    HorizontalDivider(
        thickness = 1.dp,
        color = Graphite.line,
        modifier = modifier.padding(start = startInset.dp),
    )
}

/**
 * 深色弹窗：炭灰面板 + 24dp 圆角 + 弹性缩放入场。
 * destructive=true 时确认按钮为红色加粗（如「删除」）。
 */
@Composable
fun GraphiteAlert(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String,
    onConfirm: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
    dismissText: String? = null,
    hasBody: Boolean = false,
    dialogWidth: Dp = 300.dp,
    body: @Composable ColumnScope.() -> Unit = {},
) {
    var shown by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { shown = true }
    val scale by animateFloatAsState(
        targetValue = if (shown) 1f else 0.9f,
        animationSpec = spring(dampingRatio = 0.74f, stiffness = Spring.StiffnessMediumLow),
        label = "alertScale",
    )
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = androidx.compose.animation.core.tween(Motion.MEDIUM, easing = Motion.easeOut),
        label = "alertAlpha",
    )
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            shape = Graphite.cardShape,
            color = Graphite.surface,
            modifier = modifier
                .padding(horizontal = 32.dp)
                .width(dialogWidth)
                .graphicsLayer { scaleX = scale; scaleY = scale; this.alpha = alpha }
                .border(1.dp, Graphite.lineStrong, Graphite.cardShape),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = title,
                    color = Graphite.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(
                        start = 24.dp, end = 24.dp,
                        top = 22.dp, bottom = if (hasBody) 12.dp else 18.dp,
                    ),
                )
                if (hasBody) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp)
                            .padding(bottom = 16.dp),
                    ) {
                        body()
                    }
                }
                GraphiteDivider()
                Row(modifier = Modifier.fillMaxWidth().height(50.dp)) {
                    if (dismissText != null) {
                        GraphiteAlertButton(
                            text = dismissText,
                            color = Graphite.muted,
                            bold = false,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                        Box(
                            Modifier
                                .width(1.dp)
                                .fillMaxHeight()
                                .background(Graphite.line),
                        )
                    }
                    GraphiteAlertButton(
                        text = confirmText,
                        color = if (destructive) Graphite.danger else Graphite.accentText,
                        bold = true,
                        onClick = {
                            onConfirm()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun GraphiteAlertButton(
    text: String,
    color: Color,
    bold: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(50.dp)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 16.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Medium,
        )
    }
}

/** 小号等宽风格读数文本（数值、地址）。 */
@Composable
fun GraphiteMonoText(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Graphite.muted,
    fontSize: Int = 11,
    fontWeight: FontWeight = FontWeight.Normal,
) {
    Text(
        text = text,
        color = color,
        fontSize = fontSize.sp,
        fontWeight = fontWeight,
        letterSpacing = 0.3.sp,
        modifier = modifier,
    )
}

/** 占位空状态。 */
@Composable
fun GraphiteEmptyHint(text: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.fillMaxWidth().heightIn(min = 80.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Graphite.muted, fontSize = 13.sp, textAlign = TextAlign.Center)
    }
}
