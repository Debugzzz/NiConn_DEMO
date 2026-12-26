package com.niconn.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.niconn.service.AppSettingsStore
import androidx.annotation.StringRes

enum class AppTab(
    @StringRes val labelRes: Int,
    val iconOn: ImageVector,
    val iconOff: ImageVector,
) {
    CONNECTION(R.string.tab_connection, Icons.Filled.Wifi, Icons.Outlined.Wifi),
    LIVE_VIEW(R.string.tab_live_view, Icons.Filled.PhotoCamera, Icons.Outlined.PhotoCamera),
    GALLERY(R.string.tab_gallery, Icons.Filled.PhotoLibrary, Icons.Outlined.PhotoLibrary),
    WATERMARK(R.string.tab_watermark, Icons.Filled.Brush, Icons.Outlined.Brush),
}

@Composable
fun MainScreen(viewModel: ConnectionViewModel, settings: AppSettingsStore) {
    var tab by rememberSaveable { mutableStateOf(AppTab.CONNECTION) }
    var showSettings by remember { mutableStateOf(false) }
    var hideBottomBar by remember { mutableStateOf(false) }
    // 离开取景页时恢复导航栏
    LaunchedEffect(tab) {
        if (tab != AppTab.LIVE_VIEW) hideBottomBar = false
    }
    Box(Modifier.fillMaxSize().background(Graphite.bg)) {
        Scaffold(
            containerColor = Graphite.bg,
            contentColor = Graphite.text,
            bottomBar = {
                androidx.compose.animation.AnimatedVisibility(
                    visible = !hideBottomBar,
                    enter = androidx.compose.animation.slideInVertically { it } + fadeIn(tween(Motion.MEDIUM, easing = Motion.easeOut)),
                    exit = androidx.compose.animation.slideOutVertically { it } + fadeOut(tween(Motion.FAST, easing = Motion.easeIn)),
                ) {
                    GraphiteTabBar(selected = tab, onSelect = { tab = it })
                }
            },
        ) { innerPadding ->
            AnimatedContent(
                targetState = tab,
                transitionSpec = {
                    val forward = targetState.ordinal > initialState.ordinal
                    val dir = if (forward) 1 else -1
                    (
                        fadeIn(tween(Motion.MEDIUM, easing = Motion.easeOut)) +
                            slideInHorizontally(tween(Motion.MEDIUM, easing = Motion.easeOut)) { it / 14 * dir }
                        ).togetherWith(
                        fadeOut(tween(Motion.FAST, easing = Motion.easeIn)) +
                            slideOutHorizontally(tween(Motion.FAST, easing = Motion.easeIn)) { -it / 14 * dir },
                    )
                },
                label = "tabContent",
                modifier = Modifier
                    .fillMaxSize()
                    .background(Graphite.bg)
                    .padding(innerPadding),
            ) { current ->
                when (current) {
                    AppTab.CONNECTION -> ConnectionScreen(
                        viewModel,
                        onOpenSettings = { showSettings = true },
                    )
                    AppTab.LIVE_VIEW -> LiveViewScreen(
                        viewModel,
                        settings,
                        onFullscreenChanged = { hideBottomBar = it },
                    )
                    AppTab.GALLERY -> GalleryScreen(viewModel, settings)
                    AppTab.WATERMARK -> com.niconn.watermark.WatermarkScreen()
                }
            }
        }
        SettingsDrawer(settings = settings, visible = showSettings, onClose = { showSettings = false })
    }
}

/** 底部导航：炭灰底 + 琥珀滑动指示块 + 发丝分隔线。 */
@Composable
private fun GraphiteTabBar(selected: AppTab, onSelect: (AppTab) -> Unit) {
    Box(Modifier.fillMaxWidth().background(Graphite.bg).navigationBarsPadding()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Graphite.line),
        )
        // 底部安全区由系统导航条覆盖，额外留出呼吸空间
        Box(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp)) {
            BoxWithConstraints(Modifier.fillMaxWidth().height(58.dp)) {
                val entries = AppTab.entries
                val itemWidth = maxWidth / entries.size
                val targetIndex = entries.indexOf(selected).coerceAtLeast(0)
                val indicatorX by animateDpAsState(
                    targetValue = itemWidth * targetIndex,
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = 0.78f,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow,
                    ),
                    label = "tabIndicator",
                )
                // 指示块：圆角 99 的琥珀柔光底
                Box(
                    Modifier
                        .offset(x = indicatorX)
                        .width(itemWidth)
                        .height(58.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Box(
                        Modifier
                            .width(56.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Graphite.accentSoft),
                    )
                }
                Row(Modifier.fillMaxSize()) {
                    entries.forEach { item ->
                        val isSelected = item == selected
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .height(58.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onSelect(item) },
                                )
                                .padding(top = 4.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Spacer(Modifier.height(2.dp))
                            Crossfade(
                                targetState = isSelected,
                                animationSpec = tween(Motion.FAST, easing = Motion.easeOut),
                                label = "tabIcon",
                            ) { on ->
                                Icon(
                                    imageVector = if (on) item.iconOn else item.iconOff,
                                    contentDescription = stringResource(item.labelRes),
                                    tint = if (on) Graphite.accentText else Graphite.muted,
                                    modifier = Modifier.size(21.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = stringResource(item.labelRes),
                                color = if (isSelected) Graphite.accentText else Graphite.muted,
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}
