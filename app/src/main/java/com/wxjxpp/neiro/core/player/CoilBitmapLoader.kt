package com.wxjxpp.neiro.core.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.net.Uri
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import coil.Coil
import coil.request.ErrorResult
import coil.request.ImageRequest
import coil.request.SuccessResult
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * 媒体通知 / 控制中心封面加载器。
 *
 * Media3 默认的 `DataSourceBitmapLoader` 只认它自己的 DataSource 能读的 URI；
 * 本应用的封面（MediaStore content URI、本地文件路径、在线封面 http…）在界面里
 * 都是靠 Coil 加载的，通知里改用同一个 Coil ImageLoader，保证“界面能显示的封面，通知也能显示”。
 */
@UnstableApi
class CoilBitmapLoader(context: Context) : BitmapLoader {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun supportsMimeType(mimeType: String): Boolean = mimeType.startsWith("image/")

    override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> = future {
        BitmapFactory.decodeByteArray(data, 0, data.size)
            ?: throw IllegalArgumentException("无法解码封面数据")
    }

    override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> = future {
        // 通知大图不需要原图：限制在 512px 内，省内存也更快
        val request = ImageRequest.Builder(appContext)
            .data(uri.toString())
            .size(NOTIFICATION_ART_SIZE)
            .allowHardware(false) // 通知 / 会话需要可读像素的软件位图
            .build()
        when (val result = Coil.imageLoader(appContext).execute(request)) {
            is SuccessResult -> result.drawable.toBitmapCompat()
            is ErrorResult -> throw result.throwable
        }
    }

    private fun future(block: suspend () -> Bitmap): ListenableFuture<Bitmap> {
        val future = SettableFuture.create<Bitmap>()
        scope.launch {
            runCatching { block() }
                .onSuccess { future.set(it) }
                .onFailure { future.setException(it) }
        }
        return future
    }

    private fun android.graphics.drawable.Drawable.toBitmapCompat(): Bitmap {
        if (this is BitmapDrawable && bitmap != null) return bitmap
        val w = intrinsicWidth.coerceAtLeast(1)
        val h = intrinsicHeight.coerceAtLeast(1)
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { bmp ->
            val canvas = Canvas(bmp)
            setBounds(0, 0, w, h)
            draw(canvas)
        }
    }

    private companion object {
        const val NOTIFICATION_ART_SIZE = 512
    }
}
