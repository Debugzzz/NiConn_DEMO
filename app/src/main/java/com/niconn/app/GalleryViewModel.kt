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
import com.niconn.service.DownloadOutcome
import com.niconn.service.GalleryController
import com.niconn.service.ThumbCache
import com.niconn.service.extractLargestEmbeddedJpegFromFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import kotlin.math.abs

/** 相册格式筛选：全部 / 仅 JPG / 仅 NEF（相机同时保存 JPG+NEF 时可去掉重复项）。 */
enum class GalleryFilter { ALL, JPG, NEF }

class GalleryViewModel(
    private val getSession: () -> PtpIpSession?,
    private val getThumbCache: () -> ThumbCache? = { null },
    private val getFullCache: () -> ThumbCache? = { null },
    /** 1920×1080 GetFhdPicture 屏幕预览缓存（与全分辨率内嵌预览缓存分离）。 */
    private val getFhdCache: () -> ThumbCache? = { null },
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

    /** 下载总进度：第几个文件 + 当前文件字节进度。 */
    data class DownloadProgress(
        val totalFiles: Int,
        val completedFiles: Int,
        val currentFileIndex: Int,
        val currentBytes: Long,
        val currentTotalBytes: Long?,
    ) {
        val fraction: Float
            get() {
                if (totalFiles <= 0) return 0f
                val fileFraction = currentTotalBytes?.takeIf { it > 0 }?.let { total ->
                    (currentBytes.toFloat() / total).coerceIn(0f, 1f)
                } ?: 0f
                return ((completedFiles + fileFraction) / totalFiles).coerceIn(0f, 1f)
            }
    }

    private val _downloadProgress = MutableStateFlow<DownloadProgress?>(null)
    val downloadProgress: StateFlow<DownloadProgress?> = _downloadProgress
    private val _cancelling = MutableStateFlow(false)
    val cancelling: StateFlow<Boolean> = _cancelling
    private val cancelRequested = java.util.concurrent.atomic.AtomicBoolean(false)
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
                // 大文件下载期间暂停预取：HighSpeed 传输中插入 GetThumb 会让相机重置进度
                if (_downloading.value) _downloading.first { !it }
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
                getFhdCache()?.retain(handles.toSet())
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
            var bitmap = cacheStore?.fileFor(handle)?.let { decodeSampledFile(it, 320) }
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
        /** 是否已经拿到全分辨率内嵌预览（false 表示当前是 FHD/大缩略图档，可放大后再取）。 */
        val fullResolution: Boolean = fromFullCache,
    )

    /**
     * 全屏查看·快速档：磁盘缓存（命中即最终画质，直接全分辨率解码）→
     * GetLargeThumb（0x90C4，3:2 照片实际约 640×424）过渡图。
     */
    suspend fun loadQuickPreview(handle: Int): PreviewResult = withContext(Dispatchers.IO) {
        val fullCache = getFullCache()
        fullCache?.fileFor(handle)?.let { file ->
            return@withContext PreviewResult(
                decodeSharpFile(file),
                parseExifFile(file),
                fromFullCache = true,
                fullResolution = true,
            )
        }
        if (largeThumbUnsupported) return@withContext PreviewResult(null, null, false, false)
        val session = getSession() ?: return@withContext PreviewResult(null, null, false, false)
        val bytes = GalleryController(session).loadLargeThumb(handle) { largeThumbUnsupported = true }
        PreviewResult(
            bytes?.let { decodeSampledRotated(it, 2048) },
            bytes?.let { parseExif(it) },
            fromFullCache = false,
            fullResolution = false,
        )
    }

    /**
     * 全屏查看·清晰档（性能优先）：
     * 全分辨率缓存 → GetFhdPicture（1920×1080，单命令小数据量）→ 失败才回退内嵌/整图流式。
     */
    suspend fun loadSharpPreview(handle: Int): PreviewResult = withContext(Dispatchers.IO) {
        val fullCache = getFullCache()
        fullCache?.fileFor(handle)?.let { file ->
            return@withContext PreviewResult(
                decodeSharpFile(file),
                parseExifFile(file),
                fromFullCache = true,
                fullResolution = true,
            )
        }
        val fhdCache = getFhdCache()
        fhdCache?.fileFor(handle)?.let { file ->
            return@withContext PreviewResult(
                decodeSampledRotatedFile(file, 2048),
                parseExifFile(file),
                fromFullCache = false,
                fullResolution = false,
            )
        }
        val session = getSession() ?: return@withContext PreviewResult(null, null, false, false)
        val controller = GalleryController(session)
        val fhd = runCatching { controller.loadFhdPicture(handle) }.getOrNull()
        if (fhd != null) {
            if (getSession() === session) fhdCache?.store(handle, fhd)
            return@withContext PreviewResult(
                decodeSampledRotated(fhd, 2048),
                parseExif(fhd),
                fromFullCache = false,
                fullResolution = false,
            )
        }
        loadHiResPreviewFromSession(session, handle)
    }

    /**
     * 全屏放大后才请求的全分辨率档：
     * NEF 走 GetPartialObjectEx 只读内嵌 JPEG 范围（不传整张 RAW）；
     * 定位失败/JPEG 才流式落盘兜底。
     */
    suspend fun loadHiResPreview(handle: Int): PreviewResult = withContext(Dispatchers.IO) {
        val fullCache = getFullCache()
        fullCache?.fileFor(handle)?.let { file ->
            return@withContext PreviewResult(
                decodeSharpFile(file),
                parseExifFile(file),
                fromFullCache = true,
                fullResolution = true,
            )
        }
        val session = getSession() ?: return@withContext PreviewResult(null, null, false, false)
        loadHiResPreviewFromSession(session, handle)
    }

    private suspend fun loadHiResPreviewFromSession(session: PtpIpSession, handle: Int): PreviewResult {
        val controller = GalleryController(session)
        val info = runCatching { controller.objectInfo(handle) }.getOrNull()
        val format = info?.format ?: handleFormats[handle]
        val total = info?.compressedSize?.takeIf { it > 0 && it != 0xFFFFFFFFL }
        val fullCache = getFullCache()

        // RAW/NEF：先尝试只读内嵌预览范围（不下载整文件）
        if (format != 0x3801 && total != null) {
            val embedded = runCatching { controller.loadEmbeddedPreview(handle, total) }.getOrNull()
            if (embedded != null) {
                if (getSession() === session) fullCache?.store(handle, embedded)
                return PreviewResult(
                    decodeSharp(embedded),
                    parseExif(embedded),
                    fromFullCache = true,
                    fullResolution = true,
                )
            }
        }

        // 兜底：流式下载整图到临时文件（不占内存，HighSpeed/GetObject 自动选择）
        val temp = createTempFile(handle) ?: return PreviewResult(null, null, false, false)
        try {
            if (controller.downloadImageToFile(handle, temp) != DownloadOutcome.SUCCESS) {
                return PreviewResult(null, null, false, false)
            }
            if (getSession() !== session) return PreviewResult(null, null, false, false)
            if (format == 0x3801) {
                fullCache?.storeFromFile(handle, temp)
                return PreviewResult(
                    decodeSharpFile(temp),
                    parseExifFile(temp),
                    fromFullCache = true,
                    fullResolution = true,
                )
            }
            val embedded = extractLargestEmbeddedJpegFromFile(temp)
            if (embedded != null) {
                fullCache?.store(handle, embedded)
                return PreviewResult(
                    decodeSharp(embedded),
                    parseExif(embedded),
                    fromFullCache = true,
                    fullResolution = true,
                )
            }
            // 未知容器但本身是 JPEG 的情况
            val bitmap = decodeSharpFile(temp)
            if (bitmap != null) {
                fullCache?.storeFromFile(handle, temp)
                return PreviewResult(bitmap, parseExifFile(temp), true, true)
            }
            return PreviewResult(null, null, false, false)
        } finally {
            temp.delete()
        }
    }

    private fun createTempFile(handle: Int): File? =
        (getFullCache() ?: getThumbCache())?.createTempFile("dl-$handle")
            ?: runCatching { File.createTempFile("niconn-$handle-", ".tmp") }.getOrNull()

    /** 全分辨率解码（保证放大清晰度），OOM 时降档 4096。 */
    private fun decodeSharp(bytes: ByteArray): android.graphics.Bitmap? =
        runCatching { decodeSampledRotated(bytes, 8192) }.getOrNull()
            ?: runCatching { decodeSampledRotated(bytes, 4096) }.getOrNull()

    private fun decodeSharpFile(file: File): android.graphics.Bitmap? =
        runCatching { decodeSampledRotatedFile(file, 8192) }.getOrNull()
            ?: runCatching { decodeSampledRotatedFile(file, 4096) }.getOrNull()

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

    /** 全选/取消全选当前筛选下的列表（ALL/JPG/NEF）；选中后再由底部操作条下载或删除。 */
    fun toggleSelectAll() {
        if (_downloading.value) return
        val visible = _items.value.map { it.handle }.toSet()
        if (visible.isEmpty()) return
        _selection.value = if (_selection.value.containsAll(visible)) emptySet() else visible
    }

    fun cancelDownload() {
        if (!_downloading.value) return
        cancelRequested.set(true)
        _cancelling.value = true
    }

    fun downloadSelected(context: Context) {
        val session = getSession() ?: return
        val handles = _selection.value.toList()
        if (handles.isEmpty() || _downloading.value) return
        cancelRequested.set(false)
        _cancelling.value = false
        _downloading.value = true
        _downloadProgress.value = DownloadProgress(
            totalFiles = handles.size,
            completedFiles = 0,
            currentFileIndex = 1,
            currentBytes = 0,
            currentTotalBytes = null,
        )
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val controller = GalleryController(session)
                    downloadLoop@ for ((index, handle) in handles.withIndex()) {
                        if (cancelRequested.get()) break@downloadLoop
                        val fileNo = index + 1
                        _downloadProgress.value = DownloadProgress(
                            totalFiles = handles.size,
                            completedFiles = index,
                            currentFileIndex = fileNo,
                            currentBytes = 0,
                            currentTotalBytes = null,
                        )
                        val temp = createTempFile(handle)
                            ?: throw IOException("无法创建临时文件")
                        try {
                            val outcome = controller.downloadImageToFile(
                                handle = handle,
                                file = temp,
                                onProgress = { downloaded, total ->
                                    _downloadProgress.value = DownloadProgress(
                                        totalFiles = handles.size,
                                        completedFiles = index,
                                        currentFileIndex = fileNo,
                                        currentBytes = downloaded,
                                        currentTotalBytes = total.takeIf { it > 0 },
                                    )
                                },
                                isCancelled = { cancelRequested.get() },
                            )
                            when (outcome) {
                                DownloadOutcome.CANCELLED -> break@downloadLoop
                                DownloadOutcome.FAILED -> throw IOException("下载失败：句柄 $handle")
                                DownloadOutcome.SUCCESS -> {
                                    val format = handleFormats[handle] ?: controller.objectFormat(handle)
                                    val (ext, mime) = downloadMeta(format)
                                    saveToDownloads(context, "NiConn_$handle$ext", mime, temp)
                                    _downloadProgress.value = DownloadProgress(
                                        totalFiles = handles.size,
                                        completedFiles = index + 1,
                                        currentFileIndex = fileNo,
                                        currentBytes = 0,
                                        currentTotalBytes = null,
                                    )
                                }
                            }
                        } finally {
                            temp.delete()
                        }
                    }
                }
            } catch (e: Exception) {
                _error.value = AppLanguage.tr("下载失败", "Download failed") + ": ${e.message}"
            } finally {
                _downloading.value = false
                _cancelling.value = false
                cancelRequested.set(false)
                _downloadProgress.value = null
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
                    // 同步清各级磁盘缓存，防同号句柄复用时串图
                    getThumbCache()?.remove(it)
                    getFullCache()?.remove(it)
                    getFhdCache()?.remove(it)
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

    private fun downloadMeta(format: Int?): Pair<String, String> = when (format) {
        0x3801 -> ".jpg" to "image/jpeg"
        0x3000, 0x3800 -> ".nef" to "image/x-nikon-nef"
        0xB200 -> ".heic" to "image/heif"
        else -> ".bin" to "application/octet-stream"
    }

    private fun saveToDownloads(context: Context, name: String, mime: String, file: File) {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: throw IOException("无法创建下载文件")
        try {
            val output = resolver.openOutputStream(uri) ?: throw IOException("无法写入下载文件")
            output.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out, 64 * 1024) }
            }
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            throw e
        }
    }
}
