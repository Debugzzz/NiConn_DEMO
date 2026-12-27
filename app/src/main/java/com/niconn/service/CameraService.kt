package com.niconn.service

import com.niconn.discovery.CameraDiscovery
import com.niconn.discovery.CameraInfo
import com.niconn.discovery.DiscoveryHandle
import com.niconn.protocol.ConnectionMode
import com.niconn.protocol.PtpIpSession
import com.niconn.protocol.SessionInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface ConnectionState {
    data object Idle : ConnectionState
    data object Discovering : ConnectionState
    data class Connecting(val target: CameraInfo) : ConnectionState
    data class Session(
        val info: SessionInfo,
        val camera: CameraInfo,
        val details: CameraDetails = CameraDetails(),
    ) : ConnectionState
    data class PairingComplete(val code: String, val camera: CameraInfo) : ConnectionState
    data class Error(val reason: String, val recoverable: Boolean) : ConnectionState
}

class CameraService(
    private val discovery: CameraDiscovery,
    private val sessionFactory: (CameraInfo) -> PtpIpSession,
    val identity: ClientIdentity,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val _state = MutableStateFlow<ConnectionState>(ConnectionState.Idle)
    val state: StateFlow<ConnectionState> = _state
    private var discoveryHandle: DiscoveryHandle? = null
    private var infoJob: Job? = null

    /** 当前活动会话（连接成功后由 CameraService 持有并绑定会话号）。 */
    var session: PtpIpSession? = null
        private set

    fun startDiscovery(onFound: (CameraInfo) -> Unit) {
        _state.value = ConnectionState.Discovering
        discoveryHandle = discovery.discover(scope) { camera ->
            onFound(camera)
        }
    }

    fun connect(
        camera: CameraInfo,
        mode: ConnectionMode = ConnectionMode.SMART_DEVICE,
        identity: ClientIdentity = this.identity,
        pairingPhase: Boolean = true,
    ) {
        _state.value = ConnectionState.Connecting(camera)
        scope.launch {
            try {
                // 重连前先关闭旧会话并取消旧的信息读取，避免两个会话并存/残留 socket
                infoJob?.cancel()
                infoJob = null
                session?.close()
                session = null
                val newSession = sessionFactory(camera)
                val info = newSession.connect(
                    host = camera.host,
                    port = camera.port,
                    uuid = identity.uuid,
                    clientName = identity.name,
                    mode = mode,
                    pairingPhase = pairingPhase,
                )
                _state.value = if (info.pairingCode != null) {
                    newSession.close()
                    session = null
                    ConnectionState.PairingComplete(info.pairingCode, camera)
                } else {
                    newSession.attachSession(info.sessionId)
                    session = newSession
                    val initial = CameraDetails.fromSession(info)
                    infoJob = scope.launch { loadCameraDetails(newSession, info) }
                    ConnectionState.Session(info, camera, initial)
                }
            } catch (e: Exception) {
                _state.value = ConnectionState.Error(
                    reason = e.message ?: "连接失败",
                    recoverable = true,
                )
            }
        }
    }

    /**
     * 连接建立后在后台补齐相机状态：电量、SD 卡、镜头、快门次数。
     * 任意单项失败只留空对应字段，不影响已建立的会话；断开/重连时取消。
     */
    private suspend fun loadCameraDetails(target: PtpIpSession, sessionInfo: SessionInfo) {
        var details = CameraDetails.fromSession(sessionInfo)
        fun publish() {
            if (session !== target) return
            val current = _state.value
            if (current is ConnectionState.Session) {
                _state.value = current.copy(details = details)
            }
        }

        try {
            val controller = CameraInfoController(target)

            details = details.copy(batteryPercent = runCatching { controller.readBatteryPercent() }.getOrNull())
            publish()

            val cards = runCatching { controller.readStorageCards() }.getOrNull()
            details = details.copy(
                storageCards = cards ?: emptyList(),
                storageLoaded = true,
                storageFailed = cards == null,
            )
            publish()

            val lens = runCatching { controller.readLens() }.getOrNull()
            val exif = runCatching { controller.readLatestImageExif() }.getOrNull()
            val lensModel = lens?.model
                ?: exif?.lensModel?.takeIf { lens?.mounted != false }
            details = details.copy(
                lensModel = lensModel,
                lensMounted = lens?.mounted ?: (lensModel != null),
                shutterCount = exif?.shutterCount,
                loading = false,
            )
            com.niconn.AppLog.d(
                "INFO",
                "camera info model=${details.model} firmware=${details.firmwareVersion} " +
                    "battery=${details.batteryPercent} cards=${cards?.size ?: -1} " +
                    "lens=${details.lensModel} shutter=${details.shutterCount}",
            )
            publish()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            com.niconn.AppLog.d("INFO", "camera info load failed: ${e.message}")
            details = details.copy(loading = false)
            publish()
        }
    }

    fun disconnect() {
        infoJob?.cancel()
        infoJob = null
        val closing = session
        session = null
        if (closing != null) {
            scope.launch { closing.close() }
        }
        discoveryHandle?.cancel()
        discoveryHandle = null
        _state.value = ConnectionState.Idle
    }
}


