package com.niconn.app

import android.content.Intent
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.niconn.service.AppSettingsStore
import com.niconn.service.FrameRateMode
import com.niconn.service.ThemeMode
import com.niconn.update.UpdateChecker
import com.niconn.update.UpdateResult
import kotlinx.coroutines.launch

private const val REPO_URL = "https://github.com/Debugzzz/NiConn_DEMO"

/**
 * 左侧设置抽屉：占屏宽约 3/4，深色遮罩点击关闭，支持返回键关闭。
 */
@Composable
fun SettingsDrawer(
    settings: AppSettingsStore,
    visible: Boolean,
    onClose: () -> Unit,
) {
    BackHandler(enabled = visible) { onClose() }

    // 检查更新状态
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var updateHint by remember { mutableStateOf<String?>(null) }
    var pendingUpdate by remember { mutableStateOf<UpdateResult.Available?>(null) }

    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(tween(Motion.MEDIUM, easing = Motion.easeOut)),
            exit = fadeOut(tween(Motion.FAST, easing = Motion.easeIn)),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable(
                        interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                        indication = null,
                        onClick = onClose,
                    ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = slideInHorizontally(tween(Motion.SLOW, easing = Motion.easeOut)) { -it },
            exit = slideOutHorizontally(tween(Motion.FAST, easing = Motion.easeIn)) { -it },
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .fillMaxWidth(0.8f)
                    .clip(RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp))
                    .background(Graphite.bg)
                    .border(
                        1.dp,
                        Graphite.line,
                        RoundedCornerShape(topEnd = 28.dp, bottomEnd = 28.dp),
                    )
                    .statusBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 28.dp),
            ) {
                DrawerHeader(onClose = onClose)
                val themeMode by settings.themeMode.collectAsState()
                GraphiteSectionHeader(stringResource(R.string.settings_theme))
                GraphiteCard(Modifier.padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                        val themeLabels = ThemeMode.entries.map { stringResource(it.labelRes) }
                        GraphiteSegmented(
                            options = ThemeMode.entries,
                            selected = themeMode,
                            label = { mode -> themeLabels[ThemeMode.entries.indexOf(mode)] },
                        ) { settings.setThemeMode(it) }
                    }
                }
                val frameRate by settings.frameRate.collectAsState()
                val defaultLandscape by settings.defaultLandscape.collectAsState()
                val keepScreenOn by settings.keepScreenOn.collectAsState()
                // 语言：应用内切换（AppCompatDelegate 持久化，Activity 自动重建）
                GraphiteSectionHeader(stringResource(R.string.settings_language))
                GraphiteCard(Modifier.padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                        val langTags = listOf("system", "zh", "en")
                        val langLabels = listOf(
                            stringResource(R.string.settings_language_system),
                            "中文",
                            "English",
                        )
                        val currentTag = currentLanguageTag()
                        GraphiteSegmented(
                            options = langLabels,
                            selected = langLabels[langTags.indexOf(currentTag).coerceAtLeast(0)],
                        ) { label ->
                            setAppLanguage(langTags[langLabels.indexOf(label)])
                        }
                    }
                }
                GraphiteSectionHeader(stringResource(R.string.settings_liveview))
                GraphiteCard(Modifier.padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                        Text(
                            stringResource(R.string.settings_frame_rate),
                            color = Graphite.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(9.dp))
                        val frameRateLabels = FrameRateMode.entries.map { stringResource(it.labelRes) }
                        GraphiteSegmented(
                            options = frameRateLabels,
                            selected = stringResource(frameRate.labelRes),
                        ) { label ->
                            FrameRateMode.entries.getOrNull(frameRateLabels.indexOf(label))
                                ?.let { settings.setFrameRate(it) }
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            stringResource(R.string.settings_frame_rate_hint),
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            color = Graphite.muted,
                        )
                        GraphiteDivider(Modifier.padding(top = 12.dp))
                        SwitchRow(
                            title = stringResource(R.string.settings_default_landscape),
                            subtitle = stringResource(R.string.settings_default_landscape_hint),
                            checked = defaultLandscape,
                        ) { settings.setDefaultLandscape(it) }
                        GraphiteDivider()
                        SwitchRow(
                            title = stringResource(R.string.settings_keep_screen_on),
                            subtitle = stringResource(R.string.settings_keep_screen_on_hint),
                            checked = keepScreenOn,
                        ) { settings.setKeepScreenOn(it) }
                    }
                }
                val gridColumns by settings.gridColumns.collectAsState()
                GraphiteSectionHeader(stringResource(R.string.settings_gallery))
                GraphiteCard(Modifier.padding(horizontal = 16.dp)) {
                    Column(Modifier.padding(horizontal = 12.dp, vertical = 12.dp)) {
                        Text(
                            stringResource(R.string.settings_grid_columns),
                            color = Graphite.text,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(9.dp))
                        GraphiteSegmented(
                            options = listOf("3", "4", "5"),
                            selected = gridColumns.toString(),
                        ) { settings.setGridColumns(it.toInt()) }
                    }
                }
                GraphiteSectionHeader(stringResource(R.string.settings_diagnostics))
                val context = LocalContext.current
                GraphiteCard(Modifier.padding(horizontal = 16.dp)) {
                    Column {
                        AboutActionRow(stringResource(R.string.settings_export_logs), Icons.Filled.ChevronRight) {
                            exportLogs(context)
                        }
                        GraphiteDivider(Modifier.padding(start = 14.dp))
                        AboutActionRow(stringResource(R.string.settings_clear_logs), Icons.Filled.ChevronRight) {
                            com.niconn.AppLog.clear()
                        }
                    }
                }
                GraphiteSectionHeader(stringResource(R.string.settings_about))
                GraphiteCard(Modifier.padding(horizontal = 16.dp)) {
                    Column {
                        AboutValueRow(stringResource(R.string.settings_version), BuildConfig.VERSION_NAME)
                        GraphiteDivider(Modifier.padding(start = 14.dp))
                        AboutActionRow(
                            label = stringResource(R.string.settings_check_update),
                            icon = Icons.Filled.ChevronRight,
                            value = if (checking) stringResource(R.string.settings_checking) else updateHint,
                        ) {
                            if (checking) return@AboutActionRow
                            checking = true
                            updateHint = null
                            scope.launch {
                                when (val result = UpdateChecker.check(BuildConfig.VERSION_NAME)) {
                                    is UpdateResult.Available -> {
                                        updateHint = localString(context, R.string.settings_update_available, result.latestVersion)
                                        pendingUpdate = result
                                    }
                                    UpdateResult.UpToDate -> updateHint = context.getString(R.string.settings_up_to_date)
                                    is UpdateResult.Failed -> updateHint = context.getString(R.string.settings_check_failed)
                                }
                                checking = false
                            }
                        }
                        GraphiteDivider(Modifier.padding(start = 14.dp))
                        AboutActionRow(stringResource(R.string.settings_github), Icons.Filled.ChevronRight) {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(REPO_URL)))
                            }
                        }
                        GraphiteDivider(Modifier.padding(start = 14.dp))
                        AboutValueRow(stringResource(R.string.settings_license), "PolyForm NC 1.0.0")
                        GraphiteDivider(Modifier.padding(start = 14.dp))
                        AboutValueRow(stringResource(R.string.settings_device_support), stringResource(R.string.settings_device_support_value))
                    }
                }
                Text(
                    stringResource(R.string.settings_legal),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    color = Graphite.muted,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp),
                )

                pendingUpdate?.let { info ->
                    GraphiteAlert(
                        title = localString(context, R.string.settings_update_dialog_title, info.latestVersion),
                        onDismiss = { pendingUpdate = null },
                        confirmText = stringResource(R.string.settings_update_go),
                        onConfirm = {
                            runCatching {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(info.releaseUrl)))
                            }
                            pendingUpdate = null
                        },
                        dismissText = stringResource(R.string.settings_update_later),
                        hasBody = true,
                    ) {
                        Text(
                            localString(context, R.string.settings_update_dialog_body, BuildConfig.VERSION_NAME),
                            fontSize = 13.sp,
                            lineHeight = 19.sp,
                            color = Graphite.muted,
                        )
                    }
                }
            }
        }
    }
}

/** 非组合上下文（如协程回调）取带参本地化字符串。 */
private fun localString(context: android.content.Context, res: Int, arg: String): String =
    context.getString(res, arg)

/** 当前应用语言标签：system / zh / en（以 AppCompatDelegate 状态为准）。 */
private fun currentLanguageTag(): String {
    val locales = AppCompatDelegate.getApplicationLocales()
    return when {
        locales.isEmpty -> "system"
        locales[0]?.language == "zh" -> "zh"
        else -> "en"
    }
}

/** 应用内切换语言：system = 跟随系统；由 AppCompatDelegate 持久化并重建界面。 */
private fun setAppLanguage(tag: String) {
    AppCompatDelegate.setApplicationLocales(
        if (tag == "system") LocaleListCompat.getEmptyLocaleList()
        else LocaleListCompat.forLanguageTags(tag),
    )
}

/** 把环形日志写入缓存文件并通过系统分享面板导出。 */
private fun exportLogs(context: android.content.Context) {
    runCatching {
        val dir = java.io.File(context.cacheDir, "logs").apply { mkdirs() }
        val file = java.io.File(dir, "niconn-log-${System.currentTimeMillis()}.txt")
        file.writeText(com.niconn.AppLog.export())
        val uri = androidx.core.content.FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        context.startActivity(
            Intent.createChooser(
                Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                },
                context.getString(R.string.settings_export_logs),
            ),
        )
    }
}

@Composable
private fun DrawerHeader(onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 14.dp, top = 22.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    "Ni",
                    color = Graphite.accentText,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                )
                Text(
                    "Conn",
                    color = Graphite.text,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp,
                )
            }
            Text(
                stringResource(R.string.settings_title),
                fontSize = 12.sp,
                color = Graphite.muted,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        GraphiteIconButton(
            icon = Icons.Filled.Close,
            contentDescription = stringResource(R.string.gallery_close),
            onClick = onClose,
            background = Graphite.surface,
            tint = Graphite.muted,
            size = 34,
        )
    }
}

/** 深色开关行。 */
@Composable
private fun SwitchRow(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Graphite.text, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            subtitle?.let {
                Text(
                    it,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = Graphite.muted,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
        GraphiteSwitch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun AboutValueRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Graphite.text, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        Text(value, fontSize = 12.5.sp, color = Graphite.muted)
    }
}

@Composable
private fun AboutActionRow(
    label: String,
    icon: ImageVector,
    value: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Graphite.text, fontSize = 14.sp)
        Spacer(Modifier.weight(1f))
        value?.let {
            Text(
                it,
                fontSize = 12.5.sp,
                color = Graphite.muted,
                modifier = Modifier.padding(end = 6.dp),
            )
        }
        Icon(icon, contentDescription = null, tint = Graphite.muted, modifier = Modifier.size(18.dp))
    }
}
