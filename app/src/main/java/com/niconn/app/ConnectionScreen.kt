package com.niconn.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.SdCard
import androidx.compose.material.icons.outlined.ShutterSpeed
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.niconn.discovery.CameraInfo
import com.niconn.service.CameraDetails
import com.niconn.service.ConnectionState

@Composable
fun ConnectionScreen(viewModel: ConnectionViewModel, onOpenSettings: () -> Unit = {}) {
    val state by viewModel.state.collectAsState()
    val cameras by viewModel.cameras.collectAsState()
    val savedCamera by viewModel.savedCamera.collectAsState()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Graphite.bg),
    ) {
        // 顶栏：品牌字标 + 设置入口
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 22.dp, end = 16.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("Ni", color = Graphite.accentText, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
                Text("Conn", color = Graphite.text, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.6).sp)
            }
            Spacer(Modifier.weight(1f))
            GraphiteIconButton(
                icon = Icons.Filled.Settings,
                contentDescription = stringResource(R.string.settings_title),
                onClick = onOpenSettings,
                background = Graphite.surface,
                tint = Graphite.muted,
                size = 38,
            )
        }
        AnimatedContent(
            targetState = state,
            contentKey = { it::class },
            transitionSpec = {
                (
                    fadeIn(tween(Motion.MEDIUM, easing = Motion.easeOut)) +
                        slideInVertically(tween(Motion.MEDIUM, easing = Motion.easeOut)) { it / 16 }
                    ).togetherWith(
                    fadeOut(tween(Motion.FAST, easing = Motion.easeIn)) +
                        slideOutVertically(tween(Motion.FAST, easing = Motion.easeIn)) { -it / 24 },
                )
            },
            label = "connState",
            modifier = Modifier.fillMaxSize().padding(top = 12.dp),
        ) { current ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                when (current) {
                    is ConnectionState.Idle -> {
                        ReadyHeroCard()
                        GuideSteps()
                        savedCamera?.let { camera ->
                            SavedCameraCard(
                                camera,
                                onConnect = { viewModel.connectSaved() },
                                onDelete = { viewModel.clearSaved() },
                            )
                        }
                        GraphitePrimaryButton(
                            text = stringResource(R.string.conn_start_discovery),
                            onClick = { viewModel.startDiscovery() },
                            icon = Icons.Filled.Wifi,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
                    }
                    is ConnectionState.Discovering -> {
                        ScanningCard(cameras.size)
                        if (cameras.isEmpty()) {
                            Text(
                                text = stringResource(R.string.conn_discovering_hint),
                                color = Graphite.muted,
                                fontSize = 12.sp,
                                textAlign = TextAlign.Center,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 40.dp, vertical = 12.dp),
                            )
                        } else {
                            cameras.forEach { camera ->
                                CameraRow(camera) { viewModel.connect(camera) }
                            }
                        }
                    }
                    is ConnectionState.Connecting -> {
                        ConnectingCard(current.target.instanceName)
                    }
                    is ConnectionState.Session -> {
                        ConnectedCameraView(current, onDisconnect = viewModel::disconnect)
                    }
                    is ConnectionState.PairingComplete -> {
                        PairingCard(
                            code = current.code,
                            onReconnect = { viewModel.reconnect(current.camera) },
                            onCancel = viewModel::disconnect,
                        )
                    }
                    is ConnectionState.Error -> {
                        ErrorCard(current.reason, onRetry = { viewModel.startDiscovery() })
                    }
                }
            }
        }
    }
}

/** 待机主卡：雷达 + 引导文案。 */
@Composable
private fun ReadyHeroCard() {
    GraphiteCard(Modifier.padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScanRadar(size = 78.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PulsingDot(color = Graphite.ok, size = 7)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.conn_chip_ready),
                        color = Graphite.ok,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    stringResource(R.string.conn_ready_title),
                    color = Graphite.text,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.height(5.dp))
                Text(
                    stringResource(R.string.conn_ready_sub),
                    color = Graphite.muted,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                )
            }
        }
    }
}

/** 三步引导：编号 + 错落入场。 */
@Composable
private fun GuideSteps() {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val steps = listOf(
        stringResource(R.string.conn_guide_1),
        stringResource(R.string.conn_guide_2),
        stringResource(R.string.conn_guide_3),
    )
    Column(
        modifier = Modifier.padding(horizontal = 26.dp),
        verticalArrangement = Arrangement.spacedBy(11.dp),
    ) {
        steps.forEachIndexed { index, text ->
            val alpha by animateFloatAsState(
                targetValue = if (entered) 1f else 0f,
                animationSpec = tween(Motion.SLOW, delayMillis = index * 70, easing = Motion.easeOut),
                label = "stepAlpha$index",
            )
            val offset by animateDpAsState(
                targetValue = if (entered) 0.dp else 12.dp,
                animationSpec = tween(Motion.SLOW, delayMillis = index * 70, easing = Motion.easeOut),
                label = "stepOffset$index",
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .graphicsLayer { this.alpha = alpha; translationY = offset.toPx() },
                verticalAlignment = Alignment.Top,
            ) {
                Text(
                    text = "0${index + 1}",
                    color = Graphite.accentText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp,
                    modifier = Modifier.width(26.dp).padding(top = 1.dp),
                )
                Text(
                    text = text,
                    color = Graphite.textDim,
                    fontSize = 12.5.sp,
                    lineHeight = 19.sp,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

/** 已保存相机卡：图标 + 信息 + 连接/删除。 */
@Composable
private fun SavedCameraCard(camera: CameraInfo, onConnect: () -> Unit, onDelete: () -> Unit) {
    GraphiteCard(Modifier.padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Graphite.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, tint = Graphite.accentText, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.conn_saved_title),
                    color = Graphite.muted,
                    fontSize = 10.sp,
                    letterSpacing = 0.6.sp,
                )
                Text(
                    camera.instanceName,
                    color = Graphite.text,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 2.dp),
                )
                Text(
                    "${camera.host} · ${stringResource(R.string.conn_saved_last)}",
                    color = Graphite.muted,
                    fontSize = 10.sp,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
            Spacer(Modifier.width(8.dp))
            val interaction = remember { MutableInteractionSource() }
            val scale = rememberPressScale(interaction, 0.92f)
            Box(
                modifier = Modifier
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(50))
                    .background(Graphite.accentSoft)
                    .clickable(interactionSource = interaction, indication = null, onClick = onConnect)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    stringResource(R.string.conn_connect),
                    color = Graphite.accentText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.width(4.dp))
            GraphiteIconButton(
                icon = Icons.Filled.DeleteOutline,
                contentDescription = stringResource(R.string.conn_delete_record),
                onClick = onDelete,
                background = Color.Transparent,
                tint = Graphite.muted,
                size = 34,
            )
        }
    }
}

/** 发现中状态卡。 */
@Composable
private fun ScanningCard(foundCount: Int) {
    GraphiteCard(Modifier.padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScanRadar(size = 58.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    PulsingDot(color = Graphite.ok, size = 6)
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(R.string.conn_chip_scanning),
                        color = Graphite.ok,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.SemiBold,
                        letterSpacing = 1.4.sp,
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    stringResource(R.string.conn_discovering),
                    color = Graphite.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                if (foundCount > 0) {
                    Text(
                        stringResource(R.string.conn_discovered_count, foundCount),
                        color = Graphite.muted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
        }
    }
}

/** 发现到的相机行：滑入 + 淡入。 */
@Composable
private fun CameraRow(camera: CameraInfo, onClick: () -> Unit) {
    var appeared by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { appeared = true }
    val alpha by animateFloatAsState(
        targetValue = if (appeared) 1f else 0f,
        animationSpec = tween(Motion.MEDIUM, easing = Motion.easeOut),
        label = "cameraRowAlpha",
    )
    val offset by animateDpAsState(
        targetValue = if (appeared) 0.dp else 14.dp,
        animationSpec = tween(Motion.MEDIUM, easing = Motion.easeOut),
        label = "cameraRowOffset",
    )
    GraphiteCard(
        modifier = Modifier
            .padding(horizontal = 20.dp)
            .graphicsLayer { this.alpha = alpha; translationY = offset.toPx() },
        onClick = onClick,
        color = Graphite.surface,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Graphite.accentSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.CameraAlt, contentDescription = null, tint = Graphite.accentText, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(camera.instanceName, color = Graphite.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                camera.guid?.let {
                    Text(
                        it,
                        color = Graphite.muted,
                        fontSize = 10.sp,
                        letterSpacing = 0.3.sp,
                        maxLines = 1,
                        overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Text(
                stringResource(R.string.conn_connect),
                color = Graphite.accentText,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
            Icon(
                Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = Graphite.muted,
                modifier = Modifier.padding(start = 2.dp).size(18.dp),
            )
        }
    }
}

/** 连接中状态卡。 */
@Composable
private fun ConnectingCard(targetName: String) {
    GraphiteCard(Modifier.padding(horizontal = 20.dp)) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            ScanRadar(size = 58.dp)
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.conn_connecting, targetName),
                    color = Graphite.text,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    stringResource(R.string.conn_connecting_hint),
                    color = Graphite.muted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}

/**
 * 已连接主视觉（极简相机连接页风格）：
 * 产品图 → 大号型号 → 固件 → Wi-Fi / 连接状态 + 断开 → 快门次数 / 电量 → SD 卡 → 镜头型号。
 */
@Composable
private fun ConnectedCameraView(current: ConnectionState.Session, onDisconnect: () -> Unit) {
    val details = current.details
    val loadingText = stringResource(R.string.conn_info_loading)
    val unavailable = stringResource(R.string.conn_info_unavailable)
    val heroModel = formatHeroModel(details.model ?: current.camera.instanceName)
        ?: current.camera.instanceName
    val firmwareText = formatFirmwareVersion(details.firmwareVersion)
        ?: if (details.loading) loadingText else "Ver. $unavailable"
    val lensText = when {
        !details.lensModel.isNullOrBlank() -> details.lensModel
        details.loading -> loadingText
        details.lensMounted == false -> stringResource(R.string.conn_info_lens_none)
        else -> stringResource(R.string.conn_info_lens_unknown)
    }
    val shutterText = details.shutterCount
        ?.let { stringResource(R.string.conn_info_shutter_value, formatCount(it)) }
        ?: if (details.loading) loadingText else unavailable
    val batteryText = details.batteryPercent?.let { "$it%" }
        ?: if (details.loading) loadingText else unavailable
    val lensLabel = stringResource(R.string.conn_info_lens)
    val lensLabelColor = Graphite.muted
    val lensValueColor = Graphite.text

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        CameraHeroImage(
            modelName = heroModel,
            modifier = Modifier
                .fillMaxWidth()
                .height(216.dp),
        )

        Text(
            text = heroModel,
            color = Graphite.text,
            fontSize = 38.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = (-0.8).sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier.padding(top = 2.dp),
        )
        Text(
            text = firmwareText,
            color = Graphite.muted,
            fontSize = 15.sp,
            fontWeight = FontWeight.Normal,
            letterSpacing = 0.3.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(top = 4.dp),
        )

        Icon(
            imageVector = Icons.Outlined.Wifi,
            contentDescription = null,
            tint = Graphite.text,
            modifier = Modifier
                .padding(top = 16.dp)
                .size(27.dp),
        )
        Row(
            modifier = Modifier.padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.conn_via_hotspot),
                color = Graphite.text,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
            )
            val interaction = remember { MutableInteractionSource() }
            val scale = rememberPressScale(interaction, 0.94f)
            Spacer(Modifier.width(2.dp))
            Text(
                text = stringResource(R.string.conn_disconnect_short),
                color = Graphite.danger,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .graphicsLayer { scaleX = scale; scaleY = scale }
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(interactionSource = interaction, indication = null, onClick = onDisconnect)
                    .padding(horizontal = 8.dp, vertical = 8.dp),
            )
        }

        Row(
            modifier = Modifier.padding(top = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            HeroStat(
                icon = {
                    Icon(
                        imageVector = Icons.Outlined.ShutterSpeed,
                        contentDescription = null,
                        tint = Graphite.text,
                        modifier = Modifier.size(26.dp),
                    )
                },
                text = shutterText,
            )
            Spacer(Modifier.width(30.dp))
            HeroStat(
                icon = {
                    BatteryGlyph(
                        percent = details.batteryPercent,
                        color = Graphite.text,
                        modifier = Modifier.size(29.dp, 16.dp),
                    )
                },
                text = batteryText,
            )
        }
        if (!details.loading && details.shutterCount == null) {
            Text(
                text = stringResource(R.string.conn_info_shutter_hint),
                color = Graphite.muted,
                fontSize = 10.5.sp,
                lineHeight = 15.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        Spacer(Modifier.height(14.dp))
        SdCardHero(details = details, loadingText = loadingText, unavailable = unavailable)

        Spacer(Modifier.height(42.dp))
        LensHero(
            label = lensLabel,
            value = lensText,
            labelColor = lensLabelColor,
            valueColor = lensValueColor,
        )
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * 相机主视觉：已收录的 EXPEED 7 机型显示对应 Nikon 官方正面产品图（去白底、裁切并压缩为透明 WebP）；
 * 未收录机型显示通用相机占位图，避免误用其它机型的图片。
 */
@Composable
private fun CameraHeroImage(modelName: String, modifier: Modifier = Modifier) {
    val palette = LocalGraphite.current
    val imageRes = CameraProductImages.drawableFor(modelName)

    if (imageRes == null) {
        // 未内置官方图的机型：通用相机占位图，实际型号由下方大标题展示
        Box(modifier = modifier, contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(164.dp)
                    .clip(CircleShape)
                    .background(Graphite.surface)
                    .border(1.dp, Graphite.line, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.CameraAlt,
                    contentDescription = stringResource(R.string.conn_camera_image_desc, modelName),
                    tint = Graphite.text.copy(alpha = 0.55f),
                    modifier = Modifier.size(84.dp),
                )
            }
        }
        return
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val cx = size.width / 2f
            if (palette.isDark) {
                val radius = minOf(size.width, size.height) / 2f * 0.95f
                val center = Offset(cx, size.height * 0.5f)
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0xFFE0A030).copy(alpha = 0.16f), Color.Transparent),
                        center = center,
                        radius = radius,
                    ),
                    radius = radius,
                    center = center,
                )
            } else {
                val cy = size.height * 0.945f
                val rx = size.width * 0.33f
                drawOval(
                    Color.Black.copy(alpha = 0.035f),
                    Offset(cx - rx * 1.15f, cy - size.height * 0.030f),
                    Size(rx * 2.3f, size.height * 0.060f),
                )
                drawOval(
                    Color.Black.copy(alpha = 0.05f),
                    Offset(cx - rx * 0.95f, cy - size.height * 0.020f),
                    Size(rx * 1.9f, size.height * 0.040f),
                )
                drawOval(
                    Color.Black.copy(alpha = 0.07f),
                    Offset(cx - rx * 0.72f, cy - size.height * 0.013f),
                    Size(rx * 1.44f, size.height * 0.026f),
                )
            }
        }
        Image(
            painter = painterResource(imageRes),
            contentDescription = stringResource(R.string.conn_camera_image_desc, modelName),
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = 8.dp),
        )
    }
}

/** 镜头型号：短名称按参考图同行居中，长名称改为上下两行避免在 f/ 处生硬断行。 */
@Composable
private fun LensHero(
    label: String,
    value: String,
    labelColor: Color,
    valueColor: Color,
) {
    if (value.length > 26) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = label,
                color = labelColor,
                fontSize = 14.sp,
                fontWeight = FontWeight.Normal,
                letterSpacing = 0.2.sp,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = value,
                color = valueColor,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium,
                lineHeight = 22.sp,
                textAlign = TextAlign.Center,
            )
        }
    } else {
        Text(
            text = buildAnnotatedString {
                withStyle(SpanStyle(color = labelColor, fontWeight = FontWeight.Normal)) {
                    append(label)
                }
                append("   ")
                withStyle(SpanStyle(color = valueColor, fontWeight = FontWeight.Medium)) {
                    append(value)
                }
            },
            fontSize = 16.sp,
            lineHeight = 23.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
        )
    }
}

/** 横向电池轮廓图标：外框 + 按电量填充的实心条（无电量时仅空心）。 */
@Composable
private fun BatteryGlyph(percent: Int?, color: Color, modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val stroke = h * 0.12f
        val bodyLeft = w * 0.05f
        val bodyTop = h * 0.15f
        val bodyW = w * 0.78f
        val bodyH = h * 0.70f
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyLeft, bodyTop),
            size = Size(bodyW, bodyH),
            cornerRadius = CornerRadius(h * 0.20f),
            style = Stroke(width = stroke),
        )
        // 正极帽
        drawRoundRect(
            color = color,
            topLeft = Offset(bodyLeft + bodyW + stroke * 0.55f, h * 0.36f),
            size = Size(w * 0.085f, h * 0.28f),
            cornerRadius = CornerRadius(h * 0.06f),
        )
        val fraction = ((percent ?: 0).coerceIn(0, 100)) / 100f
        if (fraction > 0f) {
            val pad = stroke * 1.55f
            val maxW = bodyW - pad * 2f
            drawRoundRect(
                color = color,
                topLeft = Offset(bodyLeft + pad, bodyTop + pad),
                size = Size(maxW * fraction, bodyH - pad * 2f),
                cornerRadius = CornerRadius(h * 0.08f),
            )
        }
    }
}

@Composable
private fun HeroStat(icon: @Composable () -> Unit, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        icon()
        Spacer(Modifier.width(7.dp))
        Text(
            text = text,
            color = Graphite.text,
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
        )
    }
}

@Composable
private fun SdCardHero(
    details: CameraDetails,
    loadingText: String,
    unavailable: String,
) {
    val cards = details.storageCards
    if (cards.isEmpty()) {
        val sdText = when {
            details.loading || !details.storageLoaded -> loadingText
            details.storageFailed -> unavailable
            else -> stringResource(R.string.conn_info_storage_empty)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Outlined.SdCard,
                contentDescription = null,
                tint = Graphite.text,
                modifier = Modifier.size(25.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text("SD", color = Graphite.muted, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.width(8.dp))
            Text(sdText, color = Graphite.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
        }
        return
    }

    cards.forEachIndexed { index, card ->
        if (index > 0) Spacer(Modifier.height(12.dp))
        val label = if (cards.size > 1) "SD ${index + 1}" else "SD"
        val countText = card.photoCount?.let {
            stringResource(R.string.conn_hero_sd_count, formatCount(it))
        } ?: unavailable
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.SdCard,
                    contentDescription = null,
                    tint = Graphite.text,
                    modifier = Modifier.size(25.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(label, color = Graphite.muted, fontSize = 17.sp, fontWeight = FontWeight.Medium)
                Spacer(Modifier.width(8.dp))
                Text(countText, color = Graphite.text, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            }
            val capacity = stringResource(
                R.string.conn_info_storage_detail,
                formatStorageBytes(card.usedBytes),
                formatStorageBytes(card.maxCapacityBytes),
            )
            val detail = if (card.locked) {
                capacity + " · " + stringResource(R.string.conn_info_storage_locked)
            } else {
                capacity
            }
            Text(
                text = detail,
                color = Graphite.muted,
                fontSize = 11.5.sp,
                modifier = Modifier.padding(top = 3.dp),
            )
            val fraction = if (card.maxCapacityBytes > 0L) {
                (card.usedBytes.toDouble() / card.maxCapacityBytes.toDouble())
                    .toFloat()
                    .coerceIn(0f, 1f)
            } else {
                0f
            }
            val barColor = when {
                card.locked -> Graphite.muted
                fraction >= 0.9f -> Graphite.danger
                fraction >= 0.75f -> Graphite.accentText
                else -> Graphite.text.copy(alpha = 0.55f)
            }
            Box(
                modifier = Modifier
                    .padding(top = 6.dp)
                    .width(128.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Graphite.track),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(50))
                        .background(barColor),
                )
            }
        }
    }
}

/** 配对成功卡：大号验证码 + 操作按钮。 */
@Composable
private fun PairingCard(code: String, onReconnect: () -> Unit, onCancel: () -> Unit) {
    GraphiteCard(Modifier.padding(horizontal = 20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Graphite.accentText, modifier = Modifier.size(28.dp))
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.conn_pairing_success),
                color = Graphite.accentText,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
                letterSpacing = 0.6.sp,
            )
            Spacer(Modifier.height(12.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .background(Graphite.surfaceHigh)
                    .padding(horizontal = 22.dp, vertical = 12.dp),
            ) {
                Text(
                    code,
                    color = Graphite.text,
                    fontSize = 34.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 6.sp,
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                stringResource(R.string.conn_pairing_hint),
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = Graphite.muted,
                textAlign = TextAlign.Center,
            )
        }
    }
    GraphitePrimaryButton(
        stringResource(R.string.conn_reconnect),
        onClick = onReconnect,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
    GraphiteSecondaryButton(
        stringResource(R.string.conn_cancel),
        onClick = onCancel,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

/** 错误卡：图标 + 原因 + 重试。 */
@Composable
private fun ErrorCard(reason: String, onRetry: () -> Unit) {
    GraphiteCard(Modifier.padding(horizontal = 20.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(Graphite.dangerSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.ErrorOutline, contentDescription = null, tint = Graphite.danger, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.height(10.dp))
            Text(
                reason,
                color = Graphite.textDim,
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                textAlign = TextAlign.Center,
            )
        }
    }
    GraphitePrimaryButton(
        stringResource(R.string.conn_retry),
        onClick = onRetry,
        modifier = Modifier.padding(horizontal = 20.dp),
    )
}

/** 雷达动画：同心圆 + 旋转扫描扇 + 扩散脉冲。 */
@Composable
private fun ScanRadar(size: androidx.compose.ui.unit.Dp, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "radar")
    val rotation by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2600, easing = LinearEasing)),
        label = "radarRotation",
    )
    val pulse by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing)),
        label = "radarPulse",
    )
    val sweepColor = Graphite.accentText
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Graphite.accentSoft),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val maxR = this.size.minDimension / 2f
            // 静态同心环
            drawCircle(color = sweepColor.copy(alpha = 0.22f), radius = maxR * 0.96f, style = Stroke(1.dp.toPx()))
            drawCircle(color = sweepColor.copy(alpha = 0.18f), radius = maxR * 0.64f, style = Stroke(1.dp.toPx()))
            // 旋转扫描扇
            rotate(rotation) {
                drawArc(
                    brush = Brush.sweepGradient(
                        0f to Color.Transparent,
                        0.82f to Color.Transparent,
                        0.98f to sweepColor.copy(alpha = 0.55f),
                        1f to sweepColor,
                        center = Offset(this.size.width / 2f, this.size.height / 2f),
                    ),
                    startAngle = -90f,
                    sweepAngle = 90f,
                    useCenter = false,
                    topLeft = Offset(maxR * 0.04f, maxR * 0.04f),
                    size = androidx.compose.ui.geometry.Size(maxR * 1.92f, maxR * 1.92f),
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
            }
            // 扩散脉冲环
            drawCircle(
                color = sweepColor.copy(alpha = (1f - pulse) * 0.3f),
                radius = maxR * (0.45f + 0.5f * pulse),
                style = Stroke(1.dp.toPx()),
            )
        }
        // 中心相机核心
        Box(
            modifier = Modifier
                .size(size * 0.42f)
                .clip(CircleShape)
                .background(Graphite.accent),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.CameraAlt,
                contentDescription = null,
                tint = Graphite.accentInk,
                modifier = Modifier.size(size * 0.22f),
            )
        }
    }
}

/** 呼吸状态点。 */
@Composable
internal fun PulsingDot(color: Color, size: Int = 7, modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "dotPulse")
    val alpha by transition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(tween(1100, easing = LinearEasing), RepeatMode.Reverse),
        label = "dotAlpha",
    )
    Box(
        modifier = modifier
            .size(size.dp)
            .graphicsLayer { this.alpha = alpha }
            .clip(CircleShape)
            .background(color),
    )
}
