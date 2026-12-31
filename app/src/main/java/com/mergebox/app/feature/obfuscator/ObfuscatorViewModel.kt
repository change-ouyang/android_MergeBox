package com.mergebox.app.feature.obfuscator

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mergebox.app.dl.SaveToGallery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class OutputFormat(
    val label: String,
    val ext: String,
    val compressFormat: Bitmap.CompressFormat,
    val quality: Int,
) {
    JPEG_95("JPG 95", "jpg", Bitmap.CompressFormat.JPEG, 95),
    PNG("PNG 无损", "png", Bitmap.CompressFormat.PNG, 100),
}

enum class TransformKind(val label: String) {
    ORIGINAL("原图"),
    OBFUSCATED("已混淆"),
    DEOBFUSCATED("已解混淆"),
}

data class ObfuscatorUiState(
    val original: Bitmap? = null,
    val display: Bitmap? = null,
    val displayVersion: Int = 0,
    val kind: TransformKind = TransformKind.ORIGINAL,
    val format: OutputFormat = OutputFormat.JPEG_95,
    val processing: Boolean = false,
    val saving: Boolean = false,
    val message: String? = null,
) {
    val hasImage: Boolean get() = display != null
    val isBusy: Boolean get() = processing || saving
    val width: Int get() = display?.width ?: 0
    val height: Int get() = display?.height ?: 0
}

class ObfuscatorViewModel(app: Application) : AndroidViewModel(app) {

    private val _state = MutableStateFlow(ObfuscatorUiState())
    val state: StateFlow<ObfuscatorUiState> = _state.asStateFlow()

    private var workJob: Job? = null

    fun setFormat(format: OutputFormat) {
        if (_state.value.isBusy) return
        _state.update { it.copy(format = format) }
    }

    fun consumeMessage() {
        _state.update { it.copy(message = null) }
    }

    fun loadImage(uri: Uri) {
        workJob?.cancel()
        _state.update { it.copy(processing = true, message = null) }
        val ctx = getApplication<Application>()

        workJob = viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { decodeBitmap(ctx, uri) }
            }
            result.onSuccess { bmp ->
                if (bmp == null) {
                    _state.update { it.copy(processing = false, message = "无法读取该图片") }
                } else {
                    _state.update { cur ->
                        cur.copy(
                            original = bmp,
                            display = bmp,
                            displayVersion = cur.displayVersion + 1,
                            kind = TransformKind.ORIGINAL,
                            processing = false,
                        )
                    }
                }
            }.onFailure { err ->
                val msg = if (err is OutOfMemoryError) {
                    "图片分辨率过大，内存不足"
                } else {
                    "图片解码失败"
                }
                _state.update { it.copy(processing = false, message = msg) }
            }
        }
    }

    fun obfuscate() = transform(encrypt = true)

    fun deobfuscate() = transform(encrypt = false)

    fun restore() {
        val orig = _state.value.original ?: return
        if (_state.value.isBusy) return
        _state.update { cur ->
            cur.copy(
                display = orig,
                displayVersion = cur.displayVersion + 1,
                kind = TransformKind.ORIGINAL,
                message = "已还原原图",
            )
        }
    }

    private fun transform(encrypt: Boolean) {
        val current = _state.value.display ?: return
        if (_state.value.isBusy) return

        _state.update { it.copy(processing = true, message = null) }
        workJob = viewModelScope.launch {
            val result = withContext(Dispatchers.Default) {
                try {
                    val w = current.width
                    val h = current.height
                    val pixels = IntArray(w * h)
                    current.getPixels(pixels, 0, w, 0, 0, w, h)
                    val outPixels = if (encrypt) {
                        Gilbert2d.obfuscate(pixels, w, h)
                    } else {
                        Gilbert2d.deobfuscate(pixels, w, h)
                    }
                    val outBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    outBmp.setPixels(outPixels, 0, w, 0, 0, w, h)
                    Result.success(outBmp)
                } catch (e: OutOfMemoryError) {
                    Result.failure(e)
                } catch (e: Throwable) {
                    Result.failure(e)
                }
            }

            result.onSuccess { outBmp ->
                _state.update { cur ->
                    cur.copy(
                        display = outBmp,
                        displayVersion = cur.displayVersion + 1,
                        kind = if (encrypt) TransformKind.OBFUSCATED else TransformKind.DEOBFUSCATED,
                        processing = false,
                    )
                }
            }.onFailure { err ->
                val msg = if (err is OutOfMemoryError) {
                    "图片分辨率过大，内存不足，请先适当裁剪后再试"
                } else {
                    "处理失败：${err.message ?: "未知错误"}"
                }
                _state.update { it.copy(processing = false, message = msg) }
            }
        }
    }

    fun saveCurrent() {
        val snapshot = _state.value
        val bmp = snapshot.display ?: return
        if (snapshot.isBusy) return

        val ctx = getApplication<Application>()
        val fmt = snapshot.format
        val prefix = when (snapshot.kind) {
            TransformKind.OBFUSCATED -> "obf"
            TransformKind.DEOBFUSCATED -> "deobf"
            TransformKind.ORIGINAL -> "img"
        }
        val name = "${prefix}_${System.currentTimeMillis()}.${fmt.ext}"

        _state.update { it.copy(saving = true, message = null) }
        viewModelScope.launch {
            val uri = SaveToGallery.saveBitmap(
                context = ctx,
                bitmap = bmp,
                displayName = name,
                format = fmt.compressFormat,
                quality = fmt.quality,
            )
            _state.update {
                it.copy(
                    saving = false,
                    message = if (uri != null) {
                        "已保存到相册 Pictures/MergeBox"
                    } else if (!SaveToGallery.hasStoragePermission(ctx)) {
                        "保存失败：Android 9 及以下需要存储权限"
                    } else {
                        "保存失败，请重试"
                    },
                )
            }
        }
    }

    private fun decodeBitmap(ctx: Application, uri: Uri): Bitmap? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val source = ImageDecoder.createSource(ctx.contentResolver, uri)
            val decoded = ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = false
            }
            if (decoded.config == Bitmap.Config.ARGB_8888) {
                decoded
            } else {
                decoded.copy(Bitmap.Config.ARGB_8888, false)
            }
        } else {
            val opts = BitmapFactory.Options().apply {
                inScaled = false
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            ctx.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, opts)
            }
        }
    }
}
