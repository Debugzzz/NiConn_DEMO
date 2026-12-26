package com.niconn.app

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.niconn.protocol.PtpIpSession
import com.niconn.service.GalleryController
import com.niconn.service.ThumbCache
import com.niconn.watermark.extractLargestEmbeddedJpeg
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/** 相册格式筛选：全部 / 仅 JPG / 仅 NEF（相机同时保存 JPG+NEF 时可去掉重复项）。 */
enum class GalleryFilter { ALL, JPG, NEF }

class GalleryViewModel(
    private val getSession: () -> PtpIpSession?,
    private val getThumbCache: () -> ThumbCache? = { null },
    private val getFullCache: () -> ThumbCache? = { null },
) : ViewModel() {
    /** 网格条目：句柄 + 角标。加载完成后保持不变，缩略图走独立 map。 */
    data class GalleryItem(
        val handle: Int,
        val formatLabel: String? = null,
    )

    val gridState = LazyGridState()
    private val _items = MutableStateFlow<List<GalleryItem>>(emptyList())
    val items: StateFlow<List<GalleryItem>> = _items
    private var allItems: List<GalleryItem> = emptyList()
    private val _filter = MutableStateFlow(GalleryFilter.ALL)
    val filter: StateFlow<GalleryFilter> = _filter
    private val _selection = MutableStateFlow<Set<Int>>(emptySet())
    val selection: StateFlow<Set<Int>> = _selection
    private val _downloading = MutableStateFlow(false)
    val downloading: StateFlow<Boolean> = _downloading
    private val _error = MutableStateFlow<String?>(null)
    val error: StateFlow<String?> = _error

    /** 句柄 → 已解码缩略图。增量发布，条目到达不重建网格列表。 */
    private val _thumbs = MutableStateFlow<Map<Int, Bitmap>>(emptyMap())
    val thumbs: StateFlow<Map<Int, Bitmap>> = _thumbs

    /** 会话内格式表（refresh 时 3 次过滤查询得到，替代逐张 GetObjectInfo）。 */
    private val handleFormats = HashMap<Int, Int>()

    /** 格式表所属会话：换会话（重连/换相机）时清空，避免句柄重排后串角标。 */
    private var formatsSession: PtpIpSession? = null

    /** 加载失败黑名单：避免反复重试打爆会话；手动刷新时清空重试。 */
    private val failed = MutableStateFlow<Set<Int>>(emptySet())

    /** 预取队列：单工作协程顺序回源（相机命令本就串行，排队还能按视口距离重排优先级）。 */
    private val fetchQueue = Channel<Int>(Channel.UNLIMITED)
    private val queued = java.util.concurrent.ConcurrentHashMap<Int, Unit>()

    /**
     * 预取暂停：全屏看图时置 true——原图请求与预取共用一条串行会话，
     * 不暂停会被排队中的缩略图卡住（点开一直转圈的根因）。
     */
    private val prefetchPaused = MutableStateFlow(false)

    /** 本会话相机是否明确不支持 GetLargeThumb（0x2005），不支持则跳过探测省一个往返。 */
    private var largeThumbUnsupported = false

    init {
        viewModelScope.launch(Dispatchers.Default) {
            for (handle in fetchQueue) {
                if (prefetchPaused.value) prefetchPaused.first { !it }
                fetchThumb(handle)
                queued.remove(handle)
            }
        }
    }

    fun setPrefetchPaused(paused: Boolean) {
        prefetchPaused.value = paused
    }

    fun refresh() {
        val session = getSession()
        if (session == null) {
            _error.value = AppLanguage.tr("请先在连接页连接相机", "Connect to a camera first")
            return
        }
        viewModelScope.launch {
            _error.value = null
            try {
                val controller = GalleryController(session)
                val handles = controller.listHandles()
                failed.value = emptySet()
                if (formatsSession !== session) {
                    handleFormats.clear()
                    formatsSession = session
                }
                // 网格立即可见：只取句柄列表；磁盘缓存校验（句柄消失则整册失效）
                getThumbCache()?.retain(handles.toSet())
                getFullCache()?.retain(handles.toSet())
                allItems = handles.map { GalleryItem(it, label(it)) }
                _items.value = applyFilter(allItems)
                // 格式角标：3 次按格式过滤的批量查询，不再逐张 GetObjectInfo
                val formats = controller.formatByHandle()
                handleFormats.putAll(formats)
                allItems = handles.map { GalleryItem(it, label(it)) }
                _items.value = applyFilter(allItems)
                com.niconn.AppLog.d("GAL", "refresh total=${handles.size} thumbs=${_thumbs.value.size} formats=${formats.size}")
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("读取相册失败", "Failed to read gallery") + ": ${e.message}"
            }
        }
    }

    /**
     * 网格滚动时上报可见窗口：可见项优先、再预取下方一屏，
     * 按与窗口中心的距离排序入队（滚得快时后入队的最新意图仍按序消费）。
     */
    fun requestWindow(firstIndex: Int, lastIndex: Int, pageSize: Int, total: Int) {
        if (total <= 0 || pageSize <= 0) return
        val items = _items.value
        val center = (firstIndex + lastIndex) / 2f
        val from = firstIndex.coerceIn(0, items.size - 1)
        val to = minOf(items.size - 1, maxOf(lastIndex, firstIndex + pageSize - 1) + pageSize)
        (from..to)
            .sortedBy { abs(it - center) }
            .map { items[it].handle }
            .forEach { enqueue(it) }
    }

    private fun enqueue(handle: Int) {
        if (_thumbs.value.containsKey(handle)) return
        if (handle in failed.value) return
        if (queued.putIfAbsent(handle, Unit) != null) return
        fetchQueue.trySend(handle)
    }

    /** 缩略图回源：磁盘缓存 → GetThumb；磁盘文件解码失败视为未命中。 */
    private suspend fun fetchThumb(handle: Int) {
        if (_thumbs.value.containsKey(handle) || handle in failed.value) return
        val session = getSession() ?: return
        try {
            val cacheStore = getThumbCache()
            var bitmap = cacheStore?.load(handle)?.let { decodeSampled(it, 320) }
            if (bitmap == null) {
                val bytes = GalleryController(session).loadThumb(handle)
                bitmap = bytes?.let { decodeSampled(it, 320) }
                if (bytes != null && getSession() === session) cacheStore?.store(handle, bytes)
            }
            if (bitmap != null) {
                _thumbs.value = _thumbs.value + (handle to bitmap)
            } else {
                failed.value = failed.value + handle
            }
        } catch (e: Exception) {
            failed.value = failed.value + handle
            com.niconn.AppLog.d("GAL", "thumb failed handle=$handle: ${e.message}")
        }
    }

    /** 全屏查看取图结果：解码在 IO 线程完成，主线程只拿结果。 */
    data class PreviewResult(
        val bitmap: android.graphics.Bitmap?,
        val exif: PhotoExif?,
        /** 命中原图缓存：已是最终画质，无需再取原图档。 */
        val fromFullCache: Boolean,
    )

    /**
     * 全屏查看·快速档：磁盘缓存（命中即最终画质，直接全分辨率解码）→
     * GetLargeThumb（0x90C4，3:2 照片实际约 640×424）过渡图。
     */
    suspend fun loadQuickPreview(handle: Int): PreviewResult = withContext(Dispatchers.IO) {
        val fullCache = getFullCache()
        val cached = fullCache?.load(handle)
        if (cached != null) {
            return@withContext PreviewResult(decodeSharp(cached), parseExif(cached), true)
        }
        if (largeThumbUnsupported) return@withContext PreviewResult(null, null, false)
        val session = getSession() ?: return@withContext PreviewResult(null, null, false)
        val bytes = GalleryController(session).loadLargeThumb(handle) { largeThumbUnsupported = true }
        PreviewResult(bytes?.let { decodeSampledRotated(it, 2048) }, bytes?.let { parseExif(it) }, false)
    }

    /**
     * 全屏查看·原图档：磁盘缓存命中直接返回；否则 GetObject（NEF 取内嵌
     * JPEG 预览），字节落盘供下次秒开。
     */
    suspend fun loadSharpPreview(handle: Int): PreviewResult = withContext(Dispatchers.IO) {
        val fullCache = getFullCache()
        val cached = fullCache?.load(handle)
        if (cached != null) {
            return@withContext PreviewResult(decodeSharp(cached), parseExif(cached), true)
        }
        val session = getSession() ?: return@withContext PreviewResult(null, null, false)
        val raw = GalleryController(session).loadImage(handle)
        // JPEG 原图直接使用（保留完整 EXIF）；只有 NEF 等 RAW 容器才提取内嵌预览 JPEG
        val bytes = when {
            raw == null -> null
            raw.size >= 2 && raw[0] == 0xFF.toByte() && raw[1] == 0xD8.toByte() -> raw
            else -> extractLargestEmbeddedJpeg(raw) ?: raw
        }
        if (bytes != null && getSession() === session) fullCache?.store(handle, bytes)
        PreviewResult(bytes?.let { decodeSharp(it) }, bytes?.let { parseExif(it) }, false)
    }

    /** 全分辨率解码（保证放大清晰度），OOM 时降档 4096。 */
    private fun decodeSharp(bytes: ByteArray): android.graphics.Bitmap? =
        runCatching { decodeSampledRotated(bytes, 8192) }.getOrNull()
            ?: runCatching { decodeSampledRotated(bytes, 4096) }.getOrNull()

    fun toggleSelect(handle: Int) {
        _selection.value = if (handle in _selection.value) {
            _selection.value - handle
        } else {
            _selection.value + handle
        }
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    fun setFilter(filter: GalleryFilter) {
        if (_filter.value == filter) return
        _filter.value = filter
        _selection.value = emptySet()
        _items.value = applyFilter(allItems)
        viewModelScope.launch { gridState.scrollToItem(0) }
    }

    private fun applyFilter(list: List<GalleryItem>): List<GalleryItem> = when (_filter.value) {
        GalleryFilter.ALL -> list
        GalleryFilter.JPG -> list.filter { it.formatLabel == "JPEG" || it.formatLabel == "JPG" }
        GalleryFilter.NEF -> list.filter { it.formatLabel == "NEF" }
    }

    fun downloadSelected(context: Context) {
        val session = getSession() ?: return
        if (_selection.value.isEmpty()) return
        _downloading.value = true
        viewModelScope.launch {
            try {
                val controller = GalleryController(session)
                _selection.value.forEach { handle ->
                    controller.loadImage(handle)?.let { saveToDownloads(context, "NiConn_$handle.jpg", it) }
                }
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("下载失败", "Download failed") + ": ${e.message}"
            } finally {
                _downloading.value = false
                _selection.value = emptySet()
            }
        }
    }

    fun deleteSelected() {
        val session = getSession() ?: return
        if (_selection.value.isEmpty()) return
        viewModelScope.launch {
            try {
                val controller = GalleryController(session)
                val deleted = _selection.value.filter { controller.delete(it) }.toSet()
                // 本地直接移除已删项，不做整册刷新（照片多时太慢）
                allItems = allItems.filter { it.handle !in deleted }
                _items.value = applyFilter(allItems)
                _thumbs.value = _thumbs.value.filterKeys { it !in deleted }
                deleted.forEach {
                    handleFormats.remove(it)
                    // 同步清两级磁盘缓存，防同号句柄复用时串图
                    getThumbCache()?.remove(it)
                    getFullCache()?.remove(it)
                }
                _selection.value = emptySet()
                com.niconn.AppLog.d("GAL", "deleted=${deleted.size} remaining=${_items.value.size}")
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("删除失败", "Delete failed") + ": ${e.message}"
            }
        }
    }

    private fun label(handle: Int): String? =
        handleFormats[handle]?.let { GalleryController.formatLabel(it) }

    private fun saveToDownloads(context: Context, name: String, bytes: ByteArray) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, "image/jpeg")
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return
        context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
    }
}
