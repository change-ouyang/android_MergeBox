package com.mergebox.app.dl

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.mergebox.app.data.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.OutputStream

/**
 * 把网络图片写进系统相册。
 * Android 10 (Q) 及以上走 MediaStore + IS_PENDING，全程不要存储权限；
 * 9 及以下走公共 Pictures 目录 + MediaScanner，需要外部存储写权限。
 */
object SaveToGallery {

    private const val ALBUM = "PStation"

    fun hasStoragePermission(context: Context): Boolean =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
            ) == PackageManager.PERMISSION_GRANTED

    suspend fun save(
        context: Context,
        url: String,
        displayName: String,
        mime: String,
        album: String = ALBUM,
    ): Uri? = withContext(Dispatchers.IO) {
        if (!hasStoragePermission(context)) return@withContext null

        runCatching {
            Http.client.newCall(Http.imageRequest(url)).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body ?: return@use null
                writeStream(context, album, displayName, mime) { out ->
                    body.byteStream().use { it.copyTo(out) }
                }
            }
        }.getOrNull()
    }

    /**
     * 把本地 [Bitmap] 写入系统相册（默认保存到 `Pictures/MergeBox`，与 P站 `Pictures/PStation` 互不干扰）。
     */
    suspend fun saveBitmap(
        context: Context,
        bitmap: Bitmap,
        displayName: String,
        format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG,
        quality: Int = 95,
        album: String = "MergeBox",
    ): Uri? = withContext(Dispatchers.IO) {
        if (!hasStoragePermission(context)) return@withContext null
        val mime = when (format) {
            Bitmap.CompressFormat.PNG -> "image/png"
            else -> "image/jpeg"
        }

        runCatching {
            writeStream(context, album, displayName, mime) { out ->
                if (!bitmap.compress(format, quality, out)) {
                    throw IOException("bitmap.compress returned false")
                }
            }
        }.getOrNull()
    }

    private fun writeStream(
        context: Context,
        album: String,
        displayName: String,
        mime: String,
        writer: (OutputStream) -> Unit,
    ): Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        saveViaMediaStore(context, album, displayName, mime, writer)
    } else {
        saveViaPublicDir(context, album, displayName, mime, writer)
    }

    @RequiresApi(Build.VERSION_CODES.Q)
    private fun saveViaMediaStore(
        context: Context,
        album: String,
        displayName: String,
        mime: String,
        writer: (OutputStream) -> Unit,
    ): Uri? {
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$album")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: return null

        try {
            val out = resolver.openOutputStream(uri)
                ?: throw IOException("openOutputStream returned null")
            out.use(writer)
        } catch (t: Throwable) {
            // 失败时把这行 pending 记录删掉，别在相册数据库里留半截空行
            runCatching { resolver.delete(uri, null, null) }
            throw t
        }

        values.clear()
        values.put(MediaStore.MediaColumns.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    @Suppress("DEPRECATION")
    private fun saveViaPublicDir(
        context: Context,
        album: String,
        displayName: String,
        mime: String,
        writer: (OutputStream) -> Unit,
    ): Uri? {
        val root = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES)
        val dir = File(root, album)
        if (!dir.exists() && !dir.mkdirs()) return null

        val file = File(dir, displayName)
        file.outputStream().use(writer)

        MediaScannerConnection.scanFile(context, arrayOf(file.absolutePath), arrayOf(mime), null)
        return Uri.fromFile(file)
    }
}