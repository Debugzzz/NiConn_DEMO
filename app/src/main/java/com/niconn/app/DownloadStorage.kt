package com.niconn.app

import android.content.Context
import android.content.Intent
import android.os.Environment
import android.provider.DocumentsContract
import com.niconn.AppLog

/**
 * 打开系统「下载」目录（MediaStore.Downloads 写入的共享 Download 文件夹）。
 *
 * 优先定位外部存储文档 `primary:Download`，失败后尝试系统下载提供者的
 * `downloads` 根文档。两种 URI 都只在系统 DocumentsUI 中打开。
 */
object DownloadStorage {
    private const val EXTERNAL_STORAGE_AUTHORITY = "com.android.externalstorage.documents"
    private const val DOWNLOADS_AUTHORITY = "com.android.providers.downloads.documents"
    private const val TAG = "DL_FOLDER"

    fun openFolder(context: Context): Boolean {
        val candidates = listOf(
            DocumentsContract.buildDocumentUri(
                EXTERNAL_STORAGE_AUTHORITY,
                "primary:${Environment.DIRECTORY_DOWNLOADS}",
            ),
            DocumentsContract.buildDocumentUri(DOWNLOADS_AUTHORITY, "downloads"),
        )
        for (uri in candidates) {
            if (tryOpen(context, uri)) return true
        }
        return false
    }

    private fun tryOpen(context: Context, uri: android.net.Uri): Boolean {
        val view = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val docsUi = context.packageManager.queryIntentActivities(view, 0)
            .firstOrNull { it.activityInfo.packageName.contains("documentsui", ignoreCase = true) }
        if (docsUi != null) {
            val direct = Intent(view).setClassName(
                docsUi.activityInfo.packageName,
                docsUi.activityInfo.name,
            )
            val failure = runCatching { context.startActivity(direct) }.exceptionOrNull()
            if (failure == null) return true
            AppLog.d(TAG, "直接拉起失败($uri): ${failure.message}")
        } else {
            AppLog.d(TAG, "未解析到 documentsui 候选：$uri")
        }
        val failure = runCatching { context.startActivity(view) }.exceptionOrNull()
        if (failure == null) return true
        AppLog.d(TAG, "隐式启动失败($uri): ${failure.message}")
        return false
    }
}
