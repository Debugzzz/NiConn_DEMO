package com.niconn.app

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.niconn.service.AppSettingsStore
import com.niconn.service.ConnectionState
import com.niconn.service.PropSpecs
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

@Composable
fun LiveViewScreen(
    viewModel: ConnectionViewModel,
    settings: AppSettingsStore,
    onFullscreenChanged: (Boolean) -> Unit = {},
) {
    val lvViewModel: LiveViewViewModel = viewModel { LiveViewViewModel({ viewModel.liveSession }, settings) }
    val state by viewModel.state.collectAsState()
    val frame by lvViewModel.frame.collectAsState()
    val isLive by lvViewModel.isLive.collectAsState()
    val error by lvViewModel.error.collectAsState()
    val focusPoint by lvViewModel.focusPoint.collectAsState()
    val afFrame by lvViewModel.afFrame.collectAsState()
    val isoOptions by lvViewModel.isoOptions.collectAsState()
    val shutterOptions by lvViewModel.shutterOptions.collectAsState()
    val apertureOptions by lvViewModel.apertureOptions.collectAsState()
    val evOptions by lvViewModel.evOptions.collectAsState()
    val wbOptions by lvViewModel.wbOptions.collectAsState()
    val isoEnabled by lvViewModel.isoEnabled.collectAsState()
    val shutterEnabled by lvViewModel.shutterEnabled.collectAsState()
    val apertureEnabled by lvViewModel.apertureEnabled.collectAsState()
    val evEnabled by lvViewModel.evEnabled.collectAsState()
    val wbEnabled by lvViewModel.wbEnabled.collectAsState()
    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var landscape by rememberSaveable { mutableStateOf(settings.defaultLandscape.value) }
    var activePicker by remember { mutableStateOf<PropKey?>(null) }
    var flashOn by remember { mutableStateOf(false) }
    val displayFrame = remember(landscape, frame) {
        if (landscape) frame?.let { rotateBitmap(it, 90) } else frame
    }
    val currentFrame by rememberUpdatedState(displayFrame)

    LaunchedEffect(state) {
        if (state is ConnectionState.Session) lvViewModel.start()
    }
    // 相机切模式导致当前打开的调整项变为只读（AUTO）时自动收起滚轮
    LaunchedEffect(activePicker, isoEnabled, shutterEnabled, apertureEnabled, evEnabled, wbEnabled) {
        val active = activePicker ?: return@LaunchedEffect
        val enabled = when (active) {
            PropKey.EV -> evEnabled
            PropKey.WB -> wbEnabled
            PropKey.ISO -> isoEnabled
            PropKey.SHUTTER -> shutterEnabled
            PropKey.APERTURE -> apertureEnabled
        }
        if (!enabled) activePicker = null
    }
    DisposableEffect(Unit) {
        onDispose {
            lvViewModel.stop()
            onFullscreenChanged(false)
        }
    }
    // 横屏时隐藏底部导航栏，竖屏恢复
    LaunchedEffect(landscape) { onFullscreenChanged(landscape) }
    // 取景页按设置保持屏幕常亮
    val view = LocalView.current
    val keepScreenOn by settings.keepScreenOn.collectAsState()
    DisposableEffect(keepScreenOn) {
        view.keepScreenOn = keepScreenOn
        onDispose { view.keepScreenOn = false }
    }
    // 快门闪白：90ms 后回落
    LaunchedEffect(flashOn) {
        if (flashOn) {
            delay(90)
            flashOn = false
        }
    }
    val flashAlpha by animateFloatAsState(
        targetValue = if (flashOn) 0.32f else 0f,
        animationSpec = tween(if (flashOn) 40 else 240, easing = Motion.easeOut),
        label = "shutterFlash",
    )
    // 取景页进入时的淡入
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val enterAlpha by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(Motion.SLOW, easing = Motion.easeOut),
        label = "liveEnter",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Graphite.bg),
    ) {
        // 上图像下控件（横竖屏同构）：控件区黑底、不显画面；横屏时控件保持原位仅自身旋转
        Column(Modifier.fillMaxSize().graphicsLayer { alpha = enterAlpha }) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .onSizeChanged { containerSize = it },
            ) {
                LiveViewCanvasLayers(
                    displayFrame = displayFrame,
                    focusPoint = focusPoint,
                    afFrame = afFrame,
                    landscape = landscape,
                    isLive = isLive,
                    onTap = { offset -> handleTap(offset, currentFrame, containerSize, landscape, lvViewModel) },
                )
                ViewfinderFrame(landscape = landscape)
            }
            ControlsBlock(
                lvViewModel,
                isoOptions,
                shutterOptions,
                apertureOptions,
                evOptions,
                wbOptions,
                landscape,
                activePicker = activePicker,
                onTogglePicker = { key ->
                    activePicker = if (activePicker == key) null else key
                },
                onShutter = {
                    flashOn = true
                    lvViewModel.takePhoto()
                },
            )
        }

        // 顶部玻璃状态条：连接状态 + 旋转按钮
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 14.dp, top = 14.dp)
                .graphicsLayer { alpha = enterAlpha },
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Graphite.glass)
                    .border(1.dp, Graphite.glassLine, RoundedCornerShape(50))
                    .padding(horizontal = 11.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PulsingDot(color = if (isLive) Graphite.ok else Graphite.muted, size = 6)
                Spacer(Modifier.width(6.dp))
                GraphiteMonoText(
                    text = if (isLive) stringResource(R.string.conn_connected) else stringResource(R.string.lv_standby),
                    color = Graphite.text,
                    fontSize = 10,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        val rotateAngle by animateFloatAsState(
            targetValue = if (landscape) 90f else 0f,
            animationSpec = spring(dampingRatio = 0.75f, stiffness = 420f),
            label = "rotateIcon",
        )
        val rotateInteraction = remember { MutableInteractionSource() }
        val rotateScale = rememberPressScale(rotateInteraction, 0.9f)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(12.dp)
                .size(36.dp)
                .graphicsLayer { scaleX = rotateScale; scaleY = rotateScale; alpha = enterAlpha }
                .clip(CircleShape)
                .background(Graphite.glass)
                .border(1.dp, Graphite.glassLine, CircleShape)
                .clickable(interactionSource = rotateInteraction, indication = null) {
                    landscape = !landscape
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.ScreenRotation,
                contentDescription = stringResource(if (landscape) R.string.lv_rotate_portrait else R.string.lv_rotate_landscape),
                tint = Graphite.text,
                modifier = Modifier.size(19.dp).graphicsLayer { rotationZ = rotateAngle },
            )
        }

        // 错误提示条：从顶部滑入淡出
        var lastError by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(error) { if (error != null) lastError = error }
        AnimatedVisibility(
            visible = error != null,
            enter = fadeIn(tween(Motion.FAST, easing = Motion.easeOut)) + slideInVertically(tween(Motion.MEDIUM, easing = Motion.easeOut)) { -it },
            exit = fadeOut(tween(Motion.FAST, easing = Motion.easeIn)) + slideOutVertically(tween(Motion.FAST, easing = Motion.easeIn)) { -it },
            modifier = Modifier.align(Alignment.TopCenter).padding(top = 16.dp, start = 48.dp, end = 48.dp),
        ) {
            Text(
                text = lastError ?: "",
                color = Graphite.text,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Graphite.surface)
                    .border(1.dp, Graphite.lineStrong, RoundedCornerShape(50))
                    .padding(horizontal = 16.dp, vertical = 9.dp),
            )
        }

        // 未开始取景：居中开始按钮
        AnimatedVisibility(
            visible = !isLive,
            enter = fadeIn(tween(Motion.MEDIUM, easing = Motion.easeOut)),
            exit = fadeOut(tween(Motion.FAST, easing = Motion.easeIn)),
            modifier = Modifier.align(Alignment.Center),
        ) {
            val startInteraction = remember { MutableInteractionSource() }
            val startScale = rememberPressScale(startInteraction, 0.94f)
            Box(
                modifier = Modifier
                    .graphicsLayer { scaleX = startScale; scaleY = startScale }
                    .clip(RoundedCornerShape(50))
                    .background(Graphite.accent)
                    .clickable(interactionSource = startInteraction, indication = null) { lvViewModel.start() }
                    .padding(horizontal = 28.dp, vertical = 14.dp),
            ) {
                Text(
                    stringResource(R.string.lv_start),
                    color = Graphite.accentInk,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        // 快门闪白遮罩
        if (flashAlpha > 0f) {
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = flashAlpha }
                    .background(Color.White),
            )
        }
    }
}

/** 点按对焦：屏幕坐标按旋转 + Crop/Fit 换算回原生位图坐标。 */
private fun handleTap(
    offset: Offset,
    currentFrame: Bitmap?,
    containerSize: IntSize,
    landscape: Boolean,
    lvViewModel: LiveViewViewModel,
) {
    val bitmap = currentFrame ?: return
    val w = containerSize.width.toFloat()
    val h = containerSize.height.toFloat()
    if (w <= 0 || h <= 0) return
    val scale = if (landscape) {
        max(w / bitmap.width, h / bitmap.height)
    } else {
        min(w / bitmap.width, h / bitmap.height)
    }
    val dw = bitmap.width * scale
    val dh = bitmap.height * scale
    val x0 = (w - dw) / 2f
    val y0 = (h - dh) / 2f
    val dx = (offset.x - x0) / scale
    val dy = (offset.y - y0) / scale
    if (dx < 0 || dy < 0 || dx >= bitmap.width || dy >= bitmap.height) {
        return
    }
    val ox = if (landscape) dy.toInt() else dx.toInt()
    val oy = if (landscape) (bitmap.width - 1 - dx).toInt() else dy.toInt()
    lvViewModel.tapFocus(ox, oy)
}

/** 图像层：点按对焦 + 取景画面 + 动画对焦框（同一坐标系）。 */
@Composable
private fun LiveViewCanvasLayers(
    displayFrame: Bitmap?,
    focusPoint: Pair<Int, Int>?,
    afFrame: com.niconn.protocol.PtpDataCodec.AfFrame?,
    landscape: Boolean,
    isLive: Boolean,
    onTap: (Offset) -> Unit,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .onSizeChanged { canvasSize = it }
            .pointerInput(Unit) {
                detectTapGestures { offset -> onTap(offset) }
            },
    ) {
        displayFrame?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = stringResource(R.string.lv_frame_desc),
                modifier = Modifier.fillMaxSize(),
                contentScale = if (landscape) ContentScale.Crop else ContentScale.Fit,
            )
        }
        // 对焦框：位置/尺寸弹簧过渡 + 每次点按脉冲放大
        val target = computeFocusRect(displayFrame, focusPoint, afFrame, landscape, canvasSize)
        val left by animateFloatAsState(target?.left ?: 0f, spring(dampingRatio = 0.78f, stiffness = 520f), label = "focusL")
        val top by animateFloatAsState(target?.top ?: 0f, spring(dampingRatio = 0.78f, stiffness = 520f), label = "focusT")
        val right by animateFloatAsState(target?.right ?: 0f, spring(dampingRatio = 0.78f, stiffness = 520f), label = "focusR")
        val bottom by animateFloatAsState(target?.bottom ?: 0f, spring(dampingRatio = 0.78f, stiffness = 520f), label = "focusB")
        val boxAlpha by animateFloatAsState(
            targetValue = if (target != null) 1f else 0f,
            animationSpec = tween(Motion.FAST, easing = Motion.easeOut),
            label = "focusAlpha",
        )
        val pulse = remember { Animatable(1f) }
        LaunchedEffect(focusPoint) {
            if (focusPoint != null) {
                pulse.snapTo(1.35f)
                pulse.animateTo(1f, spring(dampingRatio = 0.62f, stiffness = 380f))
            }
        }
        val accentColor = Graphite.accent
        Canvas(Modifier.fillMaxSize()) {
            if (target == null || boxAlpha <= 0f) return@Canvas
            val cx = (left + right) / 2f
            val cy = (top + bottom) / 2f
            val halfW = (right - left) / 2f * pulse.value
            val halfH = (bottom - top) / 2f * pulse.value
            val width = right - left
            val height = bottom - top
            val corner = min(width, height).coerceAtMost(22.dp.toPx()) * 0.34f
            val stroke = 1.6.dp.toPx()
            // 外框（半透明细线）
            drawRect(
                color = accentColor.copy(alpha = 0.45f * boxAlpha),
                topLeft = Offset(cx - halfW, cy - halfH),
                size = Size(halfW * 2f, halfH * 2f),
                style = Stroke(width = 1.dp.toPx()),
            )
            // 四角加粗
            val c = accentColor.copy(alpha = boxAlpha)
            val l = cx - halfW
            val t = cy - halfH
            val r = cx + halfW
            val b = cy + halfH
            drawLine(c, Offset(l, t), Offset(l + corner, t), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(l, t), Offset(l, t + corner), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(r, t), Offset(r - corner, t), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(r, t), Offset(r, t + corner), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(l, b), Offset(l + corner, b), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(l, b), Offset(l, b - corner), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(r, b), Offset(r - corner, b), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(r, b), Offset(r, b - corner), strokeWidth = stroke, cap = StrokeCap.Round)
        }
    }
}

/** 由位图坐标 + 旋转/缩放换算对焦框在屏幕上的像素矩形。 */
private fun computeFocusRect(
    bitmap: Bitmap?,
    focusPoint: Pair<Int, Int>?,
    afFrame: com.niconn.protocol.PtpDataCodec.AfFrame?,
    landscape: Boolean,
    size: IntSize,
): Rect? {
    if (bitmap == null || bitmap.width <= 0 || bitmap.height <= 0 || size.width <= 0 || size.height <= 0) return null
    val af = afFrame
    val dispX: Float
    val dispY: Float
    val dispW: Float
    val dispH: Float
    if (af != null && af.valid && af.wholeWidth > 0 && af.wholeHeight > 0) {
        // AF 框坐标是原始方向位图的 Whole 坐标。横屏 displayFrame 是顺时针旋转 90° 后的位图（宽高互换），
        // 所以先按原始宽高换算位图像素，再映射到旋转后的显示帧（x_r = rotW-1-y_o, y_r = x_o）。
        val rotW = bitmap.width.toFloat()
        val rotH = bitmap.height.toFloat()
        val origW = if (landscape) rotH else rotW
        val origH = if (landscape) rotW else rotH
        val sx = af.wholeWidth / origW
        val sy = af.wholeHeight / origH
        val xo = af.hCenter / sx
        val yo = af.vCenter / sy
        val wo = af.hSize / sx
        val ho = af.vSize / sy
        if (landscape) {
            dispX = rotW - 1f - yo
            dispY = xo
            dispW = ho
            dispH = wo
        } else {
            dispX = xo
            dispY = yo
            dispW = wo
            dispH = ho
        }
    } else {
        val p = focusPoint ?: return null
        val xo = p.first.toFloat()
        val yo = p.second.toFloat()
        val wN = 64f
        val hN = 64f
        if (landscape) {
            dispX = bitmap.width - 1f - yo
            dispY = xo
            dispW = hN
            dispH = wN
        } else {
            dispX = xo
            dispY = yo
            dispW = wN
            dispH = hN
        }
    }
    // 注意：IntSize / Bitmap 尺寸都是 Int，必须先转 Float，否则整数除法会把缩放系数算成 1/4 等整数
    val w = size.width.toFloat()
    val h = size.height.toFloat()
    val bw = bitmap.width.toFloat()
    val bh = bitmap.height.toFloat()
    val scale = if (landscape) {
        max(w / bw, h / bh)
    } else {
        min(w / bw, h / bh)
    }
    val dw = bw * scale
    val dh = bh * scale
    val x0 = (w - dw) / 2f
    val y0 = (h - dh) / 2f
    val left = x0 + dispX * scale - dispW * scale / 2f
    val top = y0 + dispY * scale - dispH * scale / 2f
    return Rect(left, top, left + dispW * scale, top + dispH * scale)
}

/** 光学取景框覆盖：三分线 + 四角框 + 底部读数。 */
@Composable
private fun ViewfinderFrame(landscape: Boolean) {
    val gridColor = Graphite.muted.copy(alpha = 0.22f)
    val bracketColor = Graphite.muted.copy(alpha = 0.72f)
    val readoutColor = Graphite.muted
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // 三分线
            drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = 1f)
            drawLine(gridColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = 1f)
            drawLine(gridColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), strokeWidth = 1f)
            // 四角取景框
            val inset = 12.dp.toPx()
            val len = 20.dp.toPx()
            val stroke = 1.4.dp.toPx()
            val c = bracketColor
            drawLine(c, Offset(inset, inset), Offset(inset + len, inset), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(inset, inset), Offset(inset, inset + len), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(w - inset, inset), Offset(w - inset - len, inset), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(w - inset, inset), Offset(w - inset, inset + len), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(inset, h - inset), Offset(inset + len, h - inset), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(inset, h - inset), Offset(inset, h - inset - len), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(w - inset, h - inset), Offset(w - inset - len, h - inset), strokeWidth = stroke, cap = StrokeCap.Round)
            drawLine(c, Offset(w - inset, h - inset), Offset(w - inset, h - inset - len), strokeWidth = stroke, cap = StrokeCap.Round)
        }
        GraphiteMonoText(
            text = "LIVE · MJPEG 640×424",
            color = readoutColor,
            fontSize = 9,
            modifier = Modifier
                .align(if (landscape) Alignment.BottomStart else Alignment.BottomStart)
                .padding(start = 18.dp, bottom = 14.dp),
        )
    }
}

/** 控件区：参数滚轮（内联、不遮画面） + 五枚参数方块 + 快门行。横屏时控件保持原位、仅自身旋转。 */
@Composable
private fun ControlsBlock(
    lvViewModel: LiveViewViewModel,
    isoOptions: List<Long>,
    shutterOptions: List<Long>,
    apertureOptions: List<Long>,
    evOptions: List<Long>,
    wbOptions: List<Long>,
    landscape: Boolean,
    activePicker: PropKey?,
    onTogglePicker: (PropKey) -> Unit,
    onShutter: () -> Unit,
) {
    val ev by lvViewModel.ev.collectAsState()
    val wbCode by lvViewModel.wbCode.collectAsState()
    val iso by lvViewModel.iso.collectAsState()
    val shutter by lvViewModel.shutter.collectAsState()
    val aperture by lvViewModel.aperture.collectAsState()
    val evEnabled by lvViewModel.evEnabled.collectAsState()
    val wbEnabled by lvViewModel.wbEnabled.collectAsState()
    val isoEnabled by lvViewModel.isoEnabled.collectAsState()
    val shutterEnabled by lvViewModel.shutterEnabled.collectAsState()
    val apertureEnabled by lvViewModel.apertureEnabled.collectAsState()
    val wbLabel = wbDisplayLabel(wbCode)

    var lastPicker by remember { mutableStateOf<PropKey?>(null) }
    LaunchedEffect(activePicker) { if (activePicker != null) lastPicker = activePicker }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Graphite.bg),
    ) {
      Box(Modifier.fillMaxWidth().height(1.dp).background(Graphite.line))
      Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(top = 10.dp, bottom = 4.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        // 参数滚轮：展开在五个方块上方（横向模式旋转 90°），只压缩控件区高度、不遮挡取景画面
        AnimatedVisibility(
            visible = activePicker != null,
            enter = fadeIn(tween(Motion.MEDIUM, easing = Motion.easeOut)) +
                expandVertically(tween(Motion.MEDIUM, easing = Motion.easeOut), expandFrom = Alignment.Bottom),
            exit = fadeOut(tween(Motion.FAST, easing = Motion.easeIn)) +
                shrinkVertically(tween(Motion.FAST, easing = Motion.easeIn), shrinkTowards = Alignment.Bottom),
        ) {
            lastPicker?.let { key ->
                val values = pickerValues(key, isoOptions, shutterOptions, apertureOptions, evOptions, wbOptions)
                val currentValue = pickerCurrentValue(key, lvViewModel)
                key(key) {
                    WheelPanel(
                        title = stringResource(key.titleRes),
                        values = values,
                        currentValue = currentValue,
                        label = pickerLabel(
                            key,
                            wbLabelTable(values),
                            supportsUltraFastShutter = shutterOptions.contains(1L),
                        ),
                        landscape = landscape,
                        onSelect = { value -> pickerSelect(key, lvViewModel, value) },
                        onClose = { onTogglePicker(key) },
                    )
                }
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PropPicker(
                PropKey.EV,
                ev,
                rotated = landscape,
                active = activePicker == PropKey.EV,
                enabled = evEnabled,
                onToggle = { onTogglePicker(PropKey.EV) },
                modifier = Modifier.weight(1f),
            )
            PropPicker(
                PropKey.WB,
                wbLabel,
                rotated = landscape,
                active = activePicker == PropKey.WB,
                enabled = wbEnabled,
                onToggle = { onTogglePicker(PropKey.WB) },
                modifier = Modifier.weight(1f),
            )
            PropPicker(
                PropKey.ISO,
                iso,
                rotated = landscape,
                active = activePicker == PropKey.ISO,
                enabled = isoEnabled,
                onToggle = { onTogglePicker(PropKey.ISO) },
                modifier = Modifier.weight(1f),
            )
            PropPicker(
                PropKey.SHUTTER,
                shutter,
                rotated = landscape,
                active = activePicker == PropKey.SHUTTER,
                enabled = shutterEnabled,
                onToggle = { onTogglePicker(PropKey.SHUTTER) },
                modifier = Modifier.weight(1f),
            )
            PropPicker(
                PropKey.APERTURE,
                aperture,
                rotated = landscape,
                active = activePicker == PropKey.APERTURE,
                enabled = apertureEnabled,
                onToggle = { onTogglePicker(PropKey.APERTURE) },
                modifier = Modifier.weight(1f),
            )
        }
        Box(
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
            contentAlignment = Alignment.Center,
        ) {
            ShutterButton(onClick = onShutter, rotated = landscape)
        }
      }
    }
}

/** 参数方块：点击展开滚轮；当前模式不可调（AUTO/只读）时变灰且不可点。 */
@Composable
private fun PropPicker(
    key: PropKey,
    current: String,
    rotated: Boolean = false,
    active: Boolean = false,
    enabled: Boolean = true,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val title = stringResource(key.titleRes)
    val bg by animateColorAsState(
        targetValue = when {
            active && enabled -> Graphite.accent
            enabled -> Graphite.surfaceHigh
            else -> Graphite.surfaceHigh.copy(alpha = 0.5f)
        },
        animationSpec = tween(Motion.FAST, easing = Motion.easeOut),
        label = "paramBg",
    )
    val labelColor by animateColorAsState(
        targetValue = when {
            active && enabled -> Graphite.accentInk.copy(alpha = 0.62f)
            enabled -> Graphite.muted
            else -> Graphite.muted.copy(alpha = 0.5f)
        },
        animationSpec = tween(Motion.FAST, easing = Motion.easeOut),
        label = "paramLabel",
    )
    val valueColor by animateColorAsState(
        targetValue = when {
            active && enabled -> Graphite.accentInk
            enabled -> Graphite.text
            else -> Graphite.muted.copy(alpha = 0.55f)
        },
        animationSpec = tween(Motion.FAST, easing = Motion.easeOut),
        label = "paramValue",
    )
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.94f)
    Column(
        modifier = modifier
            .graphicsLayer {
                if (rotated) rotationZ = 90f
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .clickable(
                interactionSource = interaction,
                indication = null,
                enabled = enabled,
                onClick = onToggle,
            )
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            title,
            color = labelColor,
            fontSize = 8.sp,
            fontWeight = FontWeight.Medium,
            letterSpacing = 0.6.sp,
            maxLines = 1,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            current,
            color = valueColor,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 内联滚轮面板：标题 + 滚轮 + 关闭。横向时整体内容旋转 90°，与参数方块一致。 */
@Composable
private fun WheelPanel(
    title: String,
    values: List<Long>,
    currentValue: Long?,
    label: (Long) -> String,
    landscape: Boolean,
    onSelect: (Long) -> Unit,
    onClose: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Graphite.surface)
            .border(1.dp, Graphite.line, RoundedCornerShape(18.dp)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier.width(46.dp).fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = title,
                color = Graphite.muted,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                modifier = Modifier.graphicsLayer { if (landscape) rotationZ = 90f },
            )
        }
        Box(
            modifier = Modifier.weight(1f).fillMaxHeight(),
            contentAlignment = Alignment.Center,
        ) {
            WheelPicker(
                values = values,
                currentValue = currentValue,
                label = label,
                rotated = landscape,
                onSelect = onSelect,
            )
        }
        Box(
            modifier = Modifier
                .width(40.dp)
                .fillMaxHeight()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.Close,
                contentDescription = stringResource(R.string.gallery_close),
                tint = Graphite.muted,
                modifier = Modifier
                    .size(18.dp)
                    .graphicsLayer { if (landscape) rotationZ = 90f },
            )
        }
    }
}

/** 滚轮选择器：横向 LazyRow + 居中吸附；滚动停稳后把中间项写回相机。 */
@Composable
private fun WheelPicker(
    values: List<Long>,
    currentValue: Long?,
    label: (Long) -> String,
    rotated: Boolean,
    onSelect: (Long) -> Unit,
) {
    if (values.isEmpty()) {
        Text("--", color = Graphite.muted, fontSize = 14.sp)
        return
    }
    val currentIndex = remember(values, currentValue) {
        values.indexOf(currentValue).takeIf { it >= 0 } ?: 0
    }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = currentIndex)
    val scope = rememberCoroutineScope()
    val centerIndex by remember(listState) {
        derivedStateOf {
            val info = listState.layoutInfo
            val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
            info.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2f - center) }?.index ?: 0
        }
    }
    val latestValues by rememberUpdatedState(values)
    val latestCurrent by rememberUpdatedState(currentValue)
    val latestOnSelect by rememberUpdatedState(onSelect)

    // 首次 / 外部变化（相机端旋钮、模式切换导致枚举变化）：滚轮跟随到当前值
    var firstPass by remember { mutableStateOf(true) }
    LaunchedEffect(currentIndex, values) {
        if (values.isEmpty()) return@LaunchedEffect
        if (firstPass) {
            firstPass = false
            listState.scrollToItem(currentIndex)
            return@LaunchedEffect
        }
        if (!listState.isScrollInProgress && centerIndex != currentIndex) {
            listState.animateScrollToItem(currentIndex)
        }
    }
    // 用户滚动停稳后提交中间项（只提交一次，不打扰松手瞬间）
    var lastSubmitted by remember { mutableStateOf<Long?>(null) }
    LaunchedEffect(listState) {
        var userScrolled = false
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (scrolling) {
                userScrolled = true
            } else if (userScrolled) {
                userScrolled = false
                val idx = centerIndex
                val value = latestValues.getOrNull(idx)
                if (value != null && value != latestCurrent && value != lastSubmitted) {
                    lastSubmitted = value
                    latestOnSelect(value)
                }
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val itemWidth = 92.dp
        val edgePad = ((maxWidth - itemWidth) / 2).coerceAtLeast(0.dp)
        // 中央选中槽
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .width(82.dp)
                .height(42.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Graphite.track)
                .border(1.dp, Graphite.accentLine, RoundedCornerShape(14.dp)),
        )
        LazyRow(
            state = listState,
            flingBehavior = rememberSnapFlingBehavior(listState),
            contentPadding = PaddingValues(horizontal = edgePad),
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            itemsIndexed(values) { index, value ->
                val isCentered = index == centerIndex
                val textColor by animateColorAsState(
                    targetValue = if (isCentered) Graphite.accentText else Graphite.muted,
                    animationSpec = tween(Motion.FAST, easing = Motion.easeOut),
                    label = "wheelColor",
                )
                val distance = remember(index) {
                    derivedStateOf {
                        val info = listState.layoutInfo
                        val center = (info.viewportStartOffset + info.viewportEndOffset) / 2f
                        val item = info.visibleItemsInfo.firstOrNull { it.index == index }
                        if (item == null) 1.5f else ((item.offset + item.size / 2f) - center) / item.size
                    }
                }
                Box(
                    modifier = Modifier
                        .width(itemWidth)
                        .fillMaxHeight()
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                        ) {
                            scope.launch { listState.animateScrollToItem(index) }
                            if (value != currentValue) onSelect(value)
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = label(value),
                        color = textColor,
                        fontSize = 16.sp,
                        fontWeight = if (isCentered) FontWeight.Bold else FontWeight.Normal,
                        maxLines = 1,
                        modifier = Modifier.graphicsLayer {
                            val d = distance.value.coerceIn(-1.5f, 1.5f)
                            val a = abs(d).coerceAtMost(1f)
                            val k = 1f - 0.16f * a
                            scaleX = k
                            scaleY = k
                            alpha = 1f - 0.56f * a
                            if (rotated) rotationZ = 90f
                        },
                    )
                }
            }
        }
    }
}

private fun pickerValues(
    key: PropKey,
    isoOptions: List<Long>,
    shutterOptions: List<Long>,
    apertureOptions: List<Long>,
    evOptions: List<Long>,
    wbOptions: List<Long>,
): List<Long> = when (key) {
    PropKey.ISO -> isoOptions
    PropKey.SHUTTER -> shutterOptions
    PropKey.APERTURE -> apertureOptions
    PropKey.EV -> evOptions
    PropKey.WB -> wbOptions
}

@Composable
private fun pickerCurrentValue(key: PropKey, lvViewModel: LiveViewViewModel): Long? = when (key) {
    PropKey.ISO -> lvViewModel.isoValue.collectAsState().value
    PropKey.SHUTTER -> lvViewModel.shutterValue.collectAsState().value
    PropKey.APERTURE -> lvViewModel.apertureValue.collectAsState().value
    PropKey.EV -> lvViewModel.evValue.collectAsState().value
    PropKey.WB -> lvViewModel.wbCode.collectAsState().value
}

/** WB 标签预解析表（组合上下文中一次性构建，供非组合 lambda 使用）。 */
@Composable
private fun wbLabelTable(values: List<Long>): Map<Long, String> =
    values.associateWith { v -> wbDisplayLabel(v) }

@Composable
private fun pickerLabel(
    key: PropKey,
    wbLabels: Map<Long, String>,
    supportsUltraFastShutter: Boolean = false,
): (Long) -> String = when (key) {
    PropKey.ISO -> { v -> v.toString() }
    PropKey.SHUTTER -> { v -> formatShutterValue(v, supportsUltraFast = supportsUltraFastShutter) }
    PropKey.APERTURE -> { v -> "f/${v / 100.0}" }
    PropKey.EV -> { v -> formatEvLabel(v) }
    PropKey.WB -> { v -> wbLabels[v] ?: "0x%04X".format(v) }
}

private fun pickerSelect(key: PropKey, lvViewModel: LiveViewViewModel, value: Long) {
    when (key) {
        PropKey.ISO -> lvViewModel.setProp(PropSpecs.ISO, value)
        PropKey.SHUTTER -> lvViewModel.setProp(PropSpecs.SHUTTER, value)
        PropKey.APERTURE -> lvViewModel.setProp(PropSpecs.APERTURE, value)
        PropKey.EV -> lvViewModel.setProp(PropSpecs.EV, value)
        PropKey.WB -> lvViewModel.setProp(PropSpecs.WHITE_BALANCE, value)
    }
}

/** 取景参数方块键：本地化标题经资源 id 关联（避免以文案做逻辑键）。 */
private enum class PropKey(val titleRes: Int) {
    EV(R.string.prop_ev),
    WB(R.string.prop_wb),
    ISO(R.string.prop_iso),
    SHUTTER(R.string.prop_shutter),
    APERTURE(R.string.prop_aperture),
}

/** 白平衡码 → 显示名（本地化），未知码回退十六进制。 */
@Composable
internal fun wbDisplayLabel(v: Long?): String {
    if (v == null) return "--"
    return when (v) {
        0x0002L -> stringResource(R.string.wb_auto)
        0x0004L -> stringResource(R.string.wb_daylight)
        0x0005L -> stringResource(R.string.wb_fluorescent)
        0x0006L -> stringResource(R.string.wb_incandescent)
        0x0007L -> stringResource(R.string.wb_flash)
        0x8010L -> stringResource(R.string.wb_cloudy)
        0x8011L -> stringResource(R.string.wb_shade)
        0x8012L -> stringResource(R.string.wb_colortemp)
        0x8013L -> stringResource(R.string.wb_preset)
        0x8016L -> stringResource(R.string.wb_natural)
        else -> "0x%04X".format(v)
    }
}

/** 快门按钮：琥珀内芯 + 白色外环，按压缩放。 */
@Composable
private fun ShutterButton(onClick: () -> Unit, rotated: Boolean = false) {
    val interaction = remember { MutableInteractionSource() }
    val scale = rememberPressScale(interaction, 0.88f)
    val ringAlpha by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(Motion.MEDIUM),
        label = "shutterRing",
    )
    Box(
        modifier = Modifier
            .size(66.dp)
            .graphicsLayer {
                if (rotated) rotationZ = 90f
                scaleX = scale
                scaleY = scale
            }
            .clip(CircleShape)
            .border(2.5.dp, Graphite.text.copy(alpha = 0.9f * ringAlpha), CircleShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .padding(9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(Graphite.accent),
        )
    }
}
