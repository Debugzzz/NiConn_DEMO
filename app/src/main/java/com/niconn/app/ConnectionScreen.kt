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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.niconn.discovery.CameraInfo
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
                        ConnectedCard(current)
                        GraphiteSecondaryButton(
                            text = stringResource(R.string.conn_disconnect),
                            onClick = viewModel::disconnect,
                            color = Graphite.danger,
                            modifier = Modifier.padding(horizontal = 20.dp),
                        )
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

/** 已连接卡片：状态点 + 设备信息行。 */
@Composable
private fun ConnectedCard(current: ConnectionState.Session) {
    GraphiteCard(Modifier.padding(horizontal = 20.dp)) {
        Column {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Graphite.accentSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Graphite.ok, modifier = Modifier.size(20.dp))
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PulsingDot(color = Graphite.ok, size = 7)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            stringResource(R.string.conn_connected),
                            color = Graphite.ok,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Text(
                        current.camera.instanceName,
                        color = Graphite.muted,
                        fontSize = 11.sp,
                        modifier = Modifier.padding(top = 3.dp),
                    )
                }
            }
            GraphiteDivider(startInset = 16)
            InfoRow(stringResource(R.string.conn_model_serial), current.info.modelSerial)
            GraphiteDivider(startInset = 16)
            InfoRow("GUID", current.info.guid)
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Graphite.muted, fontSize = 12.sp, modifier = Modifier.width(100.dp))
        Text(
            value,
            color = Graphite.text,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f),
            textAlign = TextAlign.End,
            maxLines = 1,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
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
