package com.niconn.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.niconn.protocol.NkOps
import com.niconn.protocol.PtpDataCodec
import com.niconn.protocol.PtpIpSession
import com.niconn.service.AppSettingsStore
import com.niconn.service.DevicePropController
import com.niconn.service.LiveViewController
import com.niconn.service.LiveViewFrame
import com.niconn.service.PropSpecs
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Locale
import kotlin.math.roundToInt

/** 曝光补偿值（EV×1000）转显示文本，如 +333 -> "+0.3"。 */
internal fun formatEvLabel(v: Long?): String = when {
    v == null -> "--"
    v == 0L -> "0.0"
    else -> String.format(Locale.US, "%+.1f", v / 1000.0)
}

/**
 * 快门速度（ExposureTime 0x500D，单位 1/10000 秒）转相机风格的显示文本。
 * 相机枚举是 1/3 档分组合并的（如 31 代表 1/320s、62 代表 1/160s），
 * 直接 10000/v 会得到 1/322、1/161 这类非标准值；这里向下吸附到最近的标准快门档。
 * supportsUltraFast：枚举里含 1（1/8000 起）才启用 1/5000 以上的档位（Z50II 最高 1/4000）。
 */
internal fun formatShutterValue(v: Long?, supportsUltraFast: Boolean = false): String {
    if (v == null) return "--"
    if (v == 0xFFFFFFFFL) return "Bulb"
    if (v == 0xFFFFFFFDL) return "Time"
    if (v >= 10000L) {
        val sec = v / 10000.0
        return if (sec == sec.toLong().toDouble()) "${sec.toLong()}s" else "${trimDecimal(sec)}s"
    }
    val rawDenom = 10000.0 / v
    val standard = if (supportsUltraFast) {
        listOf(
            8000.0, 6400.0, 5000.0, 4000.0, 3200.0, 2500.0, 2000.0, 1600.0, 1250.0, 1000.0,
            800.0, 640.0, 500.0, 400.0, 320.0, 250.0, 200.0, 160.0, 125.0, 100.0,
            80.0, 60.0, 50.0, 40.0, 30.0, 25.0, 20.0, 15.0, 13.0, 10.0,
            8.0, 6.0, 5.0, 4.0, 3.0, 2.5, 2.0, 1.6, 1.3,
        )
    } else {
        listOf(
            4000.0, 3200.0, 2500.0, 2000.0, 1600.0, 1250.0, 1000.0,
            800.0, 640.0, 500.0, 400.0, 320.0, 250.0, 200.0, 160.0, 125.0, 100.0,
            80.0, 60.0, 50.0, 40.0, 30.0, 25.0, 20.0, 15.0, 13.0, 10.0,
            8.0, 6.0, 5.0, 4.0, 3.0, 2.5, 2.0, 1.6, 1.3,
        )
    }
    val snapped = standard.firstOrNull { it <= rawDenom + 0.01 } ?: standard.last()
    return "1/${trimDecimal(snapped)}s"
}

private fun trimDecimal(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else value.toString()

class LiveViewViewModel(
    private val getSession: () -> PtpIpSession?,
    private val settings: AppSettingsStore? = null,
) : ViewModel() {
    private val _frame = MutableStateFlow<Bitmap?>(null)
    val frame: StateFlow<Bitmap?> = _frame
    private val _iso = MutableStateFlow("--")
    val iso: StateFlow<String> = _iso
    private val _shutter = MutableStateFlow("--")
    val shutter: StateFlow<String> = _shutter
    private val _aperture = MutableStateFlow("--")
    val aperture: StateFlow<String> = _aperture
    private val _ev = MutableStateFlow("0.0")
    val ev: StateFlow<String> = _ev
    private val _wbCode = MutableStateFlow<Long?>(null)
    val wbCode: StateFlow<Long?> = _wbCode
    private val _isoOptions = MutableStateFlow(listOf(100L, 200L, 400L, 800L, 1600L, 3200L))
    val isoOptions: StateFlow<List<Long>> = _isoOptions
    private val _shutterOptions = MutableStateFlow(listOf(1_0000L, 5_000L, 2_500L, 1_250L, 625L, 313L, 156L))
    val shutterOptions: StateFlow<List<Long>> = _shutterOptions
    private val _apertureOptions = MutableStateFlow(listOf(280L, 400L, 560L, 800L, 1100L))
    val apertureOptions: StateFlow<List<Long>> = _apertureOptions
    private val _evOptions = MutableStateFlow(
        (-15..15).map { it.toLong() * 333 }.filter { it in -5000..5000 },
    )
    val evOptions: StateFlow<List<Long>> = _evOptions
    // 白平衡可选码（Z50II MTP 规范 6.5.1.4；显示名由 UI 层本地化）
    private val _wbOptions = MutableStateFlow(
        listOf(0x0002L, 0x0004L, 0x0005L, 0x0006L, 0x0007L, 0x8010L, 0x8011L, 0x8012L, 0x8013L, 0x8016L),
    )
    val wbOptions: StateFlow<List<Long>> = _wbOptions
    // 参数原始值（滚轮定位用，与显示文案并行维护）
    private val _isoValue = MutableStateFlow<Long?>(null)
    val isoValue: StateFlow<Long?> = _isoValue
    private val _shutterValue = MutableStateFlow<Long?>(null)
    val shutterValue: StateFlow<Long?> = _shutterValue
    private val _apertureValue = MutableStateFlow<Long?>(null)
    val apertureValue: StateFlow<Long?> = _apertureValue
    private val _evValue = MutableStateFlow<Long?>(null)
    val evValue: StateFlow<Long?> = _evValue
    // 当前拍摄模式下该参数是否可调（相机设为 AUTO / 当前模式接管时变灰）
    private val _isoEnabled = MutableStateFlow(true)
    val isoEnabled: StateFlow<Boolean> = _isoEnabled
    private val _shutterEnabled = MutableStateFlow(true)
    val shutterEnabled: StateFlow<Boolean> = _shutterEnabled
    private val _apertureEnabled = MutableStateFlow(true)
    val apertureEnabled: StateFlow<Boolean> = _apertureEnabled
    private val _evEnabled = MutableStateFlow(true)
    val evEnabled: StateFlow<Boolean> = _evEnabled
    private val _wbEnabled = MutableStateFlow(true)
    val wbEnabled: StateFlow<Boolean> = _wbEnabled
    private val _isLive = MutableStateFlow(false)
    val isLive: StateFlow<Boolean> = _isLive
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error
    private val _focusPoint = MutableStateFlow<Pair<Int, Int>?>(null)
    val focusPoint: StateFlow<Pair<Int, Int>?> = _focusPoint
    private val _afFrame = MutableStateFlow<PtpDataCodec.AfFrame?>(null)
    val afFrame: StateFlow<PtpDataCodec.AfFrame?> = _afFrame
    private val _viewInfo = MutableStateFlow<PtpDataCodec.LiveViewInfo?>(null)
    val viewInfo: StateFlow<PtpDataCodec.LiveViewInfo?> = _viewInfo
    private var liveController: LiveViewController? = null
    private var focusJob: Job? = null
    private var syncJob: Job? = null
    private val propMutex = Mutex()
    private var currentMode: Int? = null
    // 对焦坐标换算系数（相机 Whole 坐标 / 位图像素）：始终由每帧 LiveView 头部 whole/image 尺寸推导，
    // 不再用相机反馈的 AF 帧做经验校准（反馈会按 AF 点网格吸附，且帧有延迟，会把系数拉偏）
    private var factorX = 0f
    private var factorY = 0f
    private var wholeWidth = 0
    private var wholeHeight = 0

    fun start() {
        val session = getSession()
        if (session == null) {
            _error.value = AppLanguage.tr("请先在连接页连接相机", "Connect to a camera first")
            return
        }
        if (liveController != null) return
        val controller = LiveViewController(session) { settings?.frameIntervalMs ?: 33L }
        liveController = controller
        _isLive.value = true
        controller.start {
            _error.value = it
            _isLive.value = false
        }
        viewModelScope.launch {
            controller.frame.collect { liveFrame: LiveViewFrame? ->
                liveFrame?.let {
                    _afFrame.value = it.af
                    _viewInfo.value = it.viewInfo
                    val bmp = BitmapFactory.decodeByteArray(it.jpeg, 0, it.jpeg.size)
                    _frame.value = bmp
                    // 换算系数：相机 Whole 坐标 / 位图像素，严格按当前帧头部尺寸比例推导（不做经验校准）
                    it.viewInfo?.let { vi ->
                        if (bmp != null && bmp.width > 0 && bmp.height > 0) {
                            wholeWidth = vi.wholeWidth
                            wholeHeight = vi.wholeHeight
                            val fx = vi.wholeWidth.toFloat() / bmp.width
                            val fy = vi.wholeHeight.toFloat() / bmp.height
                            if (fx != factorX || fy != factorY) {
                                factorX = fx
                                factorY = fy
                                com.niconn.AppLog.d(
                                    "FOCUS",
                                    "factors updated x=$fx y=$fy whole=${vi.wholeWidth}x${vi.wholeHeight} bmp=${bmp.width}x${bmp.height}",
                                )
                            }
                        }
                    }
                }
            }
        }
        // 首次加载：读取相机属性描述（含当前值 / 可写标记 / 枚举）
        viewModelScope.launch {
            try {
                propMutex.withLock { refreshPropertiesLocked(session) }
                logProps()
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("读取参数失败", "Failed to read parameters") + ": ${e.message}"
            }
        }
        // 实时同步：轮询属性描述，相机端改参数 / 切模式 / AUTO 接管时 1 秒内反映到 UI
        syncJob?.cancel()
        syncJob = viewModelScope.launch {
            while (isActive) {
                delay(PROP_SYNC_INTERVAL_MS)
                runCatching { propMutex.withLock { refreshPropertiesLocked(session) } }
            }
        }
    }

    private fun logProps() {
        com.niconn.AppLog.d(
            "PROPS",
            "camera enums: iso=${_isoOptions.value.size} shutter=${_shutterOptions.value.size} " +
                "aperture=${_apertureOptions.value.size} ev=${_evOptions.value.size} wb=${_wbOptions.value.size} " +
                "evValues=${_evOptions.value} wbValues=${_wbOptions.value.map { "0x%04X".format(it) }} " +
                "enabled=[iso=${_isoEnabled.value},shutter=${_shutterEnabled.value},aperture=${_apertureEnabled.value},ev=${_evEnabled.value},wb=${_wbEnabled.value}] mode=$currentMode",
        )
    }

    /** 读取相机当前拍摄模式与五项参数描述（调用方需持有 propMutex）。 */
    private suspend fun refreshPropertiesLocked(session: PtpIpSession) {
        val props = DevicePropController(session)
        props.desc(PropSpecs.EXPOSURE_MODE)?.currentValue?.let { currentMode = it.toInt() }
        val mode = currentMode
        for (spec in SYNC_SPECS) {
            val desc = props.desc(spec)
            if (desc != null) {
                applyDesc(spec, desc, mode)
            } else {
                // 描述读取失败时退回仅读当前值（保留旧枚举与可写状态）
                val v = props.read(spec)
                if (v != null) applyRaw(spec, v, writable = null, mode = mode)
            }
        }
    }

    /** 将一份属性描述应用到 StateFlow（当前值 + 枚举 + 可写状态）。 */
    private fun applyDesc(spec: PropSpecs.PropSpec, desc: PtpDataCodec.PropDesc, mode: Int?) {
        when (spec) {
            PropSpecs.ISO -> if (desc.values.isNotEmpty()) _isoOptions.value = desc.values
            PropSpecs.SHUTTER -> if (desc.values.isNotEmpty()) _shutterOptions.value = desc.values
            PropSpecs.APERTURE -> if (desc.values.isNotEmpty()) _apertureOptions.value = desc.values
            PropSpecs.EV -> if (desc.values.isNotEmpty()) _evOptions.value = desc.values
            PropSpecs.WHITE_BALANCE -> if (desc.values.isNotEmpty()) _wbOptions.value = desc.values
            else -> return
        }
        val writable = isWritable(spec, desc.getSet, mode, desc.currentValue)
        desc.currentValue?.let { applyRaw(spec, it, writable, mode) } ?: applyWritable(spec, writable)
    }

    private fun applyRaw(spec: PropSpecs.PropSpec, value: Long, writable: Boolean?, mode: Int?) {
        when (spec) {
            PropSpecs.ISO -> {
                _isoValue.value = value
                _iso.value = value.toString()
            }
            PropSpecs.SHUTTER -> {
                _shutterValue.value = value
                _shutter.value = formatShutterValue(value, supportsUltraFast = _shutterOptions.value.contains(1L))
            }
            PropSpecs.APERTURE -> {
                _apertureValue.value = value
                _aperture.value = formatAperture(value)
            }
            PropSpecs.EV -> {
                _evValue.value = value
                _ev.value = formatEvLabel(value)
            }
            PropSpecs.WHITE_BALANCE -> _wbCode.value = value
            else -> {}
        }
        val w = writable ?: isWritable(spec, getSet = true, mode = mode, current = value)
        applyWritable(spec, w)
    }

    private fun applyWritable(spec: PropSpecs.PropSpec, writable: Boolean) {
        when (spec) {
            PropSpecs.ISO -> _isoEnabled.value = writable
            PropSpecs.SHUTTER -> _shutterEnabled.value = writable
            PropSpecs.APERTURE -> _apertureEnabled.value = writable
            PropSpecs.EV -> _evEnabled.value = writable
            PropSpecs.WHITE_BALANCE -> _wbEnabled.value = writable
            else -> {}
        }
    }

    /**
     * 当前拍摄模式下该参数是否可调（规范 6.5.1 / 11.3）：
     * GetSet=0 一律只读；P/A 下快门只读，P/S 下光圈只读；AUTO/SCENE 下除曝光补偿外只读；
     * M/S 下快门为 Bulb 时设定被禁用（规范 11.3 *2）。
     */
    private fun isWritable(spec: PropSpecs.PropSpec, getSet: Boolean, mode: Int?, current: Long?): Boolean {
        if (!getSet) return false
        return when (spec) {
            PropSpecs.ISO -> mode == null || mode !in AUTO_MODES
            PropSpecs.SHUTTER -> when (mode) {
                MODE_M, MODE_S -> current != 0xFFFFFFFFL
                MODE_P, MODE_A, MODE_AUTO, MODE_SCENE -> false
                else -> true
            }
            PropSpecs.APERTURE -> when (mode) {
                MODE_M, MODE_A -> true
                MODE_P, MODE_S, MODE_AUTO, MODE_SCENE -> false
                else -> true
            }
            PropSpecs.WHITE_BALANCE -> mode != MODE_AUTO && mode != MODE_SCENE
            PropSpecs.EV -> true
            else -> true
        }
    }

    fun stop() {
        syncJob?.cancel()
        syncJob = null
        liveController?.stop()
        liveController = null
        _isLive.value = false
    }

    fun takePhoto() {
        val session = getSession() ?: return
        viewModelScope.launch {
            try {
                val capture = session.sendCommand(
                    NkOps.InitiateCaptureRecInMedia,
                    listOf(0xFFFFFFFF.toInt(), 0),
                )
                if (capture.code != NkOps.OK) {
                    _error.value = AppLanguage.tr("拍摄失败", "Capture failed") + ": 0x%04X".format(capture.code)
                    return@launch
                }
                repeat(20) {
                    val ready = session.sendCommand(NkOps.DeviceReady)
                    if (ready.code == NkOps.OK) {
                        _error.value = null
                        return@launch
                    }
                    if (!isBusyCode(ready.code)) {
                        _error.value = AppLanguage.tr("拍摄失败", "Capture failed") + ": 0x%04X".format(ready.code)
                        return@launch
                    }
                    delay(100)
                }
                _error.value = AppLanguage.tr("拍摄超时", "Capture timed out")
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("拍摄失败", "Capture failed") + ": ${e.message}"
            }
        }
    }

    fun tapFocus(xPx: Int, yPx: Int) {
        // 换算系数：仅用当前帧 whole/image 尺寸比例；未收到头部前用 5568x3712 / 640x424 兜底
        val fx = if (factorX > 0f) factorX else 8.7f
        val fy = if (factorY > 0f) factorY else 8.7547f
        val maxW = if (wholeWidth > 0) wholeWidth - 1 else Int.MAX_VALUE
        val maxH = if (wholeHeight > 0) wholeHeight - 1 else Int.MAX_VALUE
        val wholeX = (xPx * fx).roundToInt().coerceIn(0, maxW)
        val wholeY = (yPx * fy).roundToInt().coerceIn(0, maxH)
        _focusPoint.value = xPx to yPx
        focusJob?.cancel()
        val session = getSession() ?: return
        focusJob = viewModelScope.launch {
            try {
                // 锁定单点 AF 区域模式（0xD05D=0x8010），避免对焦点被自动区域抢走
                val props = DevicePropController(session)
                val mode = props.read(PropSpecs.AF_AREA_MODE)
                if (mode != null && mode != 0x8010L) {
                    props.write(PropSpecs.AF_AREA_MODE, 0x8010L)
                }
                var area = session.sendCommand(NkOps.ChangeAfArea, listOf(wholeX, wholeY))
                var attempts = 0
                while (area.code != NkOps.OK && attempts < 4 && isBusyCode(area.code)) {
                    delay(80)
                    area = session.sendCommand(NkOps.ChangeAfArea, listOf(wholeX, wholeY))
                    attempts++
                }
                if (area.code == NkOps.NOT_LIVE_VIEW) {
                    liveController?.ensureLiveView()
                    area = session.sendCommand(NkOps.ChangeAfArea, listOf(wholeX, wholeY))
                }
                if (area.code != NkOps.OK) {
                    _error.value = AppLanguage.tr("对焦区域设置失败", "AF area failed") + ": 0x%04X".format(area.code)
                    return@launch
                }
                val af = session.sendCommand(NkOps.AfDrive)
                if (af.code != NkOps.OK && af.code != NkOps.DEVICE_BUSY) {
                    _error.value = AppLanguage.tr("对焦失败", "Focus failed") + ": 0x%04X".format(af.code)
                    return@launch
                }
                // SnapBridge AfDriveAction：AfDrive 后轮询 DeviceReady，直到对焦完成（最多 5s）
                var afRetries = 0
                repeat(50) {
                    val ready = session.sendCommand(NkOps.DeviceReady)
                    when (ready.code) {
                        NkOps.OK -> {
                            _error.value = null
                            return@launch
                        }
                        NkOps.OUT_OF_FOCUS -> {
                            if (afRetries < 2) {
                                afRetries++
                                delay(120)
                                session.sendCommand(NkOps.AfDrive)
                            } else {
                                _error.value = AppLanguage.tr("未合焦（对焦点缺少对比度，请换个位置）", "Out of focus (no contrast at the point; try another spot)")
                                return@launch
                            }
                        }
                        else -> {
                            if (!isBusyCode(ready.code)) {
                                _error.value = AppLanguage.tr("对焦失败", "Focus failed") + ": 0x%04X".format(ready.code)
                                return@launch
                            }
                            delay(100)
                        }
                    }
                }
                _error.value = AppLanguage.tr("对焦超时", "Focus timed out")
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("对焦命令失败", "Focus command failed") + ": ${e.message}"
            }
        }
    }

    private fun isBusyCode(code: Int): Boolean =
        code == NkOps.DEVICE_BUSY || code == 0xA200 || code == 0xA201 || code == 0xA207

    fun setProp(spec: PropSpecs.PropSpec, value: Long) {
        val session = getSession() ?: return
        viewModelScope.launch {
            try {
                val ok = propMutex.withLock {
                    val props = DevicePropController(session)
                    if (!props.write(spec, value)) return@withLock false
                    props.desc(PropSpecs.EXPOSURE_MODE)?.currentValue?.let { currentMode = it.toInt() }
                    val desc = props.desc(spec)
                    if (desc != null) {
                        applyDesc(spec, desc, currentMode)
                    } else {
                        props.read(spec)?.let { applyRaw(spec, it, writable = null, mode = currentMode) }
                    }
                    true
                }
                if (!ok) {
                    _error.value = AppLanguage.tr("设置失败：相机拒绝了该参数（可能当前拍摄模式不允许）", "Set failed: the camera rejected the value (possibly not allowed in the current mode)")
                    return@launch
                }
                _error.value = null
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("设置参数失败", "Failed to set the value") + ": ${e.message}"
            }
        }
    }

    override fun onCleared() {
        stop()
    }

    private fun formatAperture(v: Long?): String = v?.let { "f/${it / 100.0}" } ?: "--"

    private companion object {
        const val PROP_SYNC_INTERVAL_MS = 800L
        // 曝光模式（ExposureProgramMode 0x500E）
        const val MODE_M = 0x0001
        const val MODE_P = 0x0002
        const val MODE_A = 0x0003
        const val MODE_S = 0x0004
        const val MODE_AUTO = 0x8010
        const val MODE_SCENE = 0x8018
        val AUTO_MODES = setOf(MODE_AUTO, MODE_SCENE)
        val SYNC_SPECS = listOf(
            PropSpecs.ISO,
            PropSpecs.SHUTTER,
            PropSpecs.APERTURE,
            PropSpecs.EV,
            PropSpecs.WHITE_BALANCE,
        )
    }
}
