package com.wxjxpp.neiro.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import coil.size.Size
import com.wxjxpp.neiro.core.model.Song

/**
 * 歌曲封面。
 *
 * 有 coverUri 时用 Coil 加载真实封面（MediaStore albumart 是 content URI，Coil 可直接读）；
 * 加载中或失败时回落到按专辑散列的渐变占位，避免闪空白。
 *
 * ## 性能（v5）
 * 原实现用 `SubcomposeAsyncImage`。它为 loading/error 状态各起一次
 * **子组合（subcomposition）**，Coil 官方文档明确标注其显著慢于 `AsyncImage`，
 * 不应在 LazyColumn/LazyGrid 的 item 中使用——每次 item 复用都要重跑子组合。
 * 现在改为 `AsyncImage` + 底层渐变占位：占位由 `Modifier.background` 直接绘制，
 * 图片加载完成后覆盖在其上，视觉效果一致但没有子组合开销。
 */
@Composable
fun SongCover(
    song: Song,
    size: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
    fullQuality: Boolean = false,
    /** fullQuality 时钉住的解码尺寸（dp）；缺省用当前 [size]。 */
    fullQualitySize: Dp? = null,
) = SongCover(
    coverUri = song.coverUri,
    seedColor = song.coverSeedColor,
    size = size,
    radius = radius,
    modifier = modifier,
    fullQuality = fullQuality,
    fullQualitySize = fullQualitySize,
)
@Composable
fun SongCover(
    coverUri: String?,
    seedColor: Long,
    size: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
    /**
     * Expr：详情页大图模式——解码尺寸钉死在 [fullQualitySize]（大图最大尺寸），
     * 不跟随布局尺寸变化。详见下方注释。
     */
    fullQuality: Boolean = false,
    /** fullQuality 时钉住的解码尺寸（dp）；缺省用当前 [size]。 */
    fullQualitySize: Dp? = null,
) {
    val shaped = modifier.size(size).clip(RoundedCornerShape(radius))
    if (coverUri.isNullOrBlank()) {
        GradientPlaceholder(seedColor, shaped)
        return
    }
    val context = LocalContext.current
    // 渐变占位直接作为背景绘制在同一节点下层：图片就绪后覆盖，无子组合
    val seed = Color(seedColor)
    val surfaceVariant = MaterialTheme.colorScheme.surfaceVariant
    val placeholderBrush = remember(seedColor, surfaceVariant) {
        Brush.linearGradient(
            listOf(
                seed.copy(alpha = 0.95f),
                seed.copy(alpha = 0.55f),
                surfaceVariant,
            ),
        )
    }
    // ImageRequest 只在 uri/尺寸模式变化时重建（避免每次重组都构造新请求对象，
    // 那会导致 Coil 认为是新请求并重新走一遍 key 计算）
    //
    // Expr：详情页大图（fullQuality）必须**显式钉住解码尺寸**。
    // 根因（Coil 2.7 AsyncImage 内部行为）：
    //   1. AsyncImage 用 requestOfWithSizeResolver() = remember(model, sizeResolver) 缓存请求；
    //   2. 默认 sizeResolver 是同一个 ConstraintsSizeResolver 实例，随布局约束变化但**实例不变**；
    //   3. DefaultModelEqualityDelegate 只比较 sizeResolver 的引用（RealSizeResolver 才按值比较），
    //      于是尺寸变化后 model 仍判定"相等"，painter 的 snapshotFlow{request} 不发射 → 不重新请求。
    // 结果：在歌词页（52dp）切歌时按小尺寸解码，回到大图页 coverUri 未变 → 沿用那张小图放大 → 发糊。
    // 修复：显式 size() 走 RealSizeResolver（按 Size 值判等），并把解码目标钉在
    // **大图最大尺寸**（fullQualitySize）上——歌词页阶段也按大图解码（仅缩小显示），
    // 回到大图时命中的就是同一张高清位图。
    val density = LocalDensity.current
    val fixedDecodePx = if (fullQuality) {
        with(density) { (fullQualitySize ?: size).roundToPx() }.coerceAtLeast(1)
    } else {
        0
    }
    val request = remember(coverUri, fullQuality, fixedDecodePx) {
        ImageRequest.Builder(context)
            .data(coverUri)
            .crossfade(true)
            .apply {
                // 两种模式都按物理像素精确解码，禁止 Coil 缩到逻辑像素导致大图发糊
                precision(Precision.EXACT)
                scale(Scale.FIT)
                if (fullQuality) {
                    // 显式指定解码尺寸：不跟随布局尺寸变化，内存/磁盘缓存键因此稳定，
                    // 大图与小图阶段共用同一张高清位图
                    size(Size(fixedDecodePx, fixedDecodePx))
                }
            }
            .build()
    }
    AsyncImage(
        model = request,
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = shaped.background(placeholderBrush),
    )
}

@Composable
private fun GradientPlaceholder(seedColor: Long, modifier: Modifier) {
    val seed = Color(seedColor)
    Box(
        modifier = modifier.background(
            Brush.linearGradient(
                listOf(
                    seed.copy(alpha = 0.95f),
                    seed.copy(alpha = 0.55f),
                    MaterialTheme.colorScheme.surfaceVariant,
                )
            )
        )
    )
}