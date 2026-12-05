package com.wxjxpp.neiro.ui.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color as AColor
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * 封面取色 + 为 HyperOS 背景着色器生成配色。
 *
 * 流程：封面缩到 48px → 按色相分 24 档统计（权重 = 饱和度 × 亮度，
 * 偏向鲜艳明亮的像素，压低近黑 / 灰色像素）→ 取色相互相拉开的 4 个主色 →
 * 按亮 / 暗主题映射成着色器需要的 3 套 × 4 点 × RGBA。
 */
internal object CoverPalette {

    private const val BINS = 24
    private const val SAMPLE = 48

    /** 加载封面位图：优先走 Coil（与界面显示一致），失败再读本地文件内嵌封面。 */
    suspend fun loadBitmap(context: Context, coverUri: String?, embeddedArtUri: String?): Bitmap? {
        if (!coverUri.isNullOrBlank()) {
            val request = ImageRequest.Builder(context)
                .data(coverUri)
                .size(128)
                .allowHardware(false) // 必须软件位图才能读像素
                .build()
            val result = runCatching { context.imageLoader.execute(request) }.getOrNull()
            (result as? SuccessResult)?.drawable?.let { d ->
                runCatching { d.toBitmap() }.getOrNull()?.let { return it }
            }
        }
        if (!embeddedArtUri.isNullOrBlank()) {
            return readEmbeddedArt(context, embeddedArtUri)
        }
        return null
    }

    private fun readEmbeddedArt(context: Context, uri: String): Bitmap? {
        // 优先按图片类型取"专辑封面"：文件里同时有封面和歌手图时，
        // 系统读取器只返回其中一张，很容易把歌手图当封面。
        val pictures = com.wxjxpp.neiro.core.scanner.EmbeddedPictures.read(context, uri)
        val bytes = if (pictures.isNotEmpty()) {
            com.wxjxpp.neiro.core.scanner.EmbeddedPictures.albumCover(pictures)?.data
        } else {
            // 解析不了的格式（如 M4A）退回系统读取器
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uri))
                retriever.embeddedPicture
            } catch (_: Exception) {
                null
            } finally {
                runCatching { retriever.release() }
            }
        } ?: return null
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 256) sample *= 2
            BitmapFactory.decodeByteArray(
                bytes, 0, bytes.size,
                BitmapFactory.Options().apply { inSampleSize = sample },
            )
        } catch (_: Exception) {
            null
        }
    }

    /** 提取 4 个主色（ARGB），按显著度从高到低。始终返回 4 个。 */
    fun extract(input: Bitmap): List<Int> {
        // 硬件位图不能读像素：先拷成软件位图
        val src = if (input.config == Bitmap.Config.HARDWARE) {
            input.copy(Bitmap.Config.ARGB_8888, false) ?: return fromSeed(0xFF808080.toInt())
        } else {
            input
        }
        val w = SAMPLE
        val h = (SAMPLE * src.height.toFloat() / src.width.coerceAtLeast(1)).toInt().coerceIn(8, 128)
        val bmp = Bitmap.createScaledBitmap(src, w, h, true)
        val px = IntArray(w * h)
        bmp.getPixels(px, 0, w, 0, 0, w, h)
        if (bmp !== src) bmp.recycle()

        val weight = FloatArray(BINS)
        val sSum = FloatArray(BINS)
        val vSum = FloatArray(BINS)
        val cosSum = FloatArray(BINS)
        val sinSum = FloatArray(BINS)
        var grayCount = 0f
        var grayV = 0f
        var visibleCount = 0f
        val hsv = FloatArray(3)

        for (p in px) {
            if (AColor.alpha(p) < 128) continue
            visibleCount += 1f
            AColor.colorToHSV(p, hsv)
            val s = hsv[1]
            val v = hsv[2]
            if (s < 0.15f || v < 0.12f) {
                // 近黑/白/灰都属于中性色；不能因 JPEG 的轻微色度噪声注入色相。
                grayCount += 1f
                grayV += v
                continue
            }
            val wgt = s * (0.35f + v)
            val bin = ((hsv[0] / 360f) * BINS).toInt().coerceIn(0, BINS - 1)
            val rad = Math.toRadians(hsv[0].toDouble())
            weight[bin] += wgt
            sSum[bin] += s * wgt
            vSum[bin] += v * wgt
            cosSum[bin] += (cos(rad) * wgt).toFloat()
            sinSum[bin] += (sin(rad) * wgt).toFloat()
        }

        // 相邻档平滑后再排名，避免同一色相被边界劈成两半
        val ranked = FloatArray(BINS) { i ->
            weight[i] + 0.5f * (weight[(i + 1) % BINS] + weight[(i + BINS - 1) % BINS])
        }
        val total = ranked.sum()
        val chosen = ArrayList<FloatArray>() // [h, s, v]
        if (total > 0f) {
            val order = (0 until BINS).sortedByDescending { ranked[it] }
            for (minGap in intArrayOf(40, 24, 12)) {
                for (i in order) {
                    if (chosen.size >= 4) break
                    if (weight[i] <= 0f || ranked[i] < total * 0.02f) continue
                    val hue = hueOf(cosSum[i], sinSum[i])
                    if (chosen.any { hueDistance(it[0], hue) < minGap }) continue
                    chosen += floatArrayOf(hue, sSum[i] / weight[i], vSum[i] / weight[i])
                }
                if (chosen.size >= 4) break
            }
        }

        val result = ArrayList<Int>(4)
        val mostlyNeutral = visibleCount == 0f || grayCount >= visibleCount * 0.82f
        if (chosen.isEmpty() || mostlyNeutral) {
            // 灰度及以中性色为主的封面：即使少量像素带彩度，也保持中性灰。
            val g = if (grayCount > 0f) grayV / grayCount else 0.5f
            val ramp = floatArrayOf(g, (g * 0.8f + 0.1f).coerceIn(0f, 1f), (g * 0.6f + 0.25f).coerceIn(0f, 1f), (g * 0.9f + 0.05f).coerceIn(0f, 1f))
            ramp.forEach { result += AColor.HSVToColor(floatArrayOf(0f, 0f, it)) }
            return result
        }
        // 不足 4 个：围绕首个主色做色相 / 明度微调补齐
        var k = 1
        while (chosen.size < 4) {
            val base = chosen[0]
            val dir = if (k % 2 == 1) 1 else -1
            chosen += floatArrayOf(
                (base[0] + dir * 22f * ((k + 1) / 2) + 360f) % 360f,
                (base[1] * 0.9f).coerceIn(0f, 1f),
                (base[2] + dir * 0.08f).coerceIn(0.2f, 1f),
            )
            k++
        }
        chosen.forEach { result += AColor.HSVToColor(floatArrayOf(it[0], it[1], it[2])) }
        return result
    }

    /** 没有封面 / 加载失败时，用种子色派生一组邻近色相。 */
    fun fromSeed(seedArgb: Int): List<Int> {
        val hsv = FloatArray(3)
        AColor.colorToHSV(seedArgb, hsv)
        return listOf(0f, 28f, -30f, 60f).map { shift ->
            AColor.HSVToColor(floatArrayOf((hsv[0] + shift + 360f) % 360f, hsv[1], hsv[2]))
        }
    }

    /**
     * 生成着色器颜色：3 套（对应 colors1 / colors2 / colors3）× 4 点 × RGBA，共 48 个 float。
     *
     * 配色规则参照 hyperos-bg 的内置预设：
     * - 亮色：低饱和粉彩（S≈0.1~0.45，V≈0.97），不透明；
     * - 暗色：高饱和中明度（S≈0.55~1，V≈0.55~0.9），α≈0.45~0.55，叠在深色底上。
     * 三套之间轮换点位并微移色相，阶段切换时就有色彩流动。
     */
    fun stageColors(palette: List<Int>, dark: Boolean): FloatArray {
        val colors = if (palette.size >= 4) palette else palette + fromSeed(palette.firstOrNull() ?: 0xFF4F5B92.toInt())
        val rotation = intArrayOf(1, 0, 2) // colors1, colors2, colors3
        val hueShift = floatArrayOf(6f, 0f, -8f)
        val darkAlpha = floatArrayOf(0.45f, 0.5f, 0.5f, 0.55f)
        val out = FloatArray(48)
        val hsv = FloatArray(3)
        for (set in 0 until 3) {
            for (i in 0 until 4) {
                AColor.colorToHSV(colors[(i + rotation[set]) % 4], hsv)
                val h = (hsv[0] + hueShift[set] + 360f) % 360f
                val s0 = hsv[1]
                val v0 = hsv[2]
                val s: Float
                val v: Float
                val a: Float
                if (dark) {
                    s = if (s0 < 0.12f) s0 else (0.55f + 0.40f * s0).coerceAtMost(1f)
                    v = (0.55f + 0.35f * v0).coerceIn(0.55f, 0.9f)
                    a = darkAlpha[i]
                } else {
                    s = (0.10f + 0.42f * s0).coerceIn(0.08f, 0.5f).let { if (s0 < 0.12f) s0 * 0.6f else it }
                    v = 0.96f + 0.04f * v0
                    a = 1f
                }
                val rgb = AColor.HSVToColor(floatArrayOf(h, s, v))
                val o = set * 16 + i * 4
                out[o] = AColor.red(rgb) / 255f
                out[o + 1] = AColor.green(rgb) / 255f
                out[o + 2] = AColor.blue(rgb) / 255f
                out[o + 3] = a
            }
        }
        return out
    }

    private fun hueOf(c: Float, s: Float): Float {
        val deg = Math.toDegrees(atan2(s.toDouble(), c.toDouble())).toFloat()
        return (deg + 360f) % 360f
    }

    private fun hueDistance(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}
