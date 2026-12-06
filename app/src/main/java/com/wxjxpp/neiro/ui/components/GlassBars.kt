package com.wxjxpp.neiro.ui.components

import android.os.Build
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.Alignment
import coil.compose.AsyncImage
import coil.request.ImageRequest
import coil.size.Precision
import coil.size.Scale
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

// ============================================================================
// FluidBackground：Apple Music 风格流体渐变动态背景。
// 4-5 个大型径向渐变圆各自独立动画，沿李萨如曲线缓慢漂移、速度各不相同，
// 整体经 RenderEffect 高斯模糊柔化；API<31 降级 drawIntoCanvas + BlurMaskFilter。
// ============================================================================

@Composable
fun FluidBackground(
    colors: List<Color>,
    modifier: Modifier = Modifier,
) {
    if (colors.isEmpty()) return
    val transition = rememberInfiniteTransition(label = "fluidBackground")
    // 圆数量收敛到规格要求的 4-5 个；每圆独立相位进度，周期互质化保证轨迹长期不重合
    val circleCount = colors.size.coerceIn(4, 5)
    val periods = remember(colors) {
        IntArray(circleCount) { 17_000 + it * 3_100 }
    }
    val progresses = periods.map { period ->
        transition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(period, easing = LinearEasing)),
            label = "fluid_$period",
        )
    }
    val useRenderEffect = Build.VERSION.SDK_INT >= 31
    Canvas(
        modifier = modifier
            .fillMaxSize()
            .then(if (useRenderEffect) {
                // 整体柔化：graphicsLayer 挂 RenderEffect（用户给定框架：
                // RenderEffect.createBlurEffect(40f, 40f, Shader.TileMode.CLAMP)）
                Modifier.graphicsLayer {
                    renderEffect = android.graphics.RenderEffect
                        .createBlurEffect(40f, 40f, android.graphics.Shader.TileMode.CLAMP)
                        .asComposeRenderEffect()
                }
            } else {
                Modifier
            })
            .drawWithCache {
                // API<31：drawIntoCanvas 配合 BlurMaskFilter 替代（性能稍差）
                val phaseValues = progresses.map { it.value }
                onDrawBehind {
                    if (!useRenderEffect) {
                        val nc = drawContext.canvas.nativeCanvas
                        val pad = 120f
                        val blurPaint = android.graphics.Paint()
                        blurPaint.maskFilter = android.graphics.BlurMaskFilter(
                            40f, android.graphics.BlurMaskFilter.Blur.NORMAL,
                        )
                        val sc = nc.saveLayer(
                            android.graphics.RectF(-pad, -pad, size.width + pad, size.height + pad),
                            blurPaint,
                        )
                        drawFluidCircles(colors, phaseValues)
                        nc.restoreToCount(sc)
                    } else {
                        drawFluidCircles(colors, phaseValues)
                    }
                }
            },
    ) {
        // 绘制全部由上方 drawWithCache 承担；此处空实现仅满足 Canvas API 形参
    }
}

/** 李萨如漂移的径向渐变圆群：频率比互异 + 初相错开，运动缓慢且互不同步。 */
private fun DrawScope.drawFluidCircles(colors: List<Color>, phases: List<Float>) {
    val w = size.width
    val h = size.height
    val baseRadius = minOf(w, h) * 0.52f
    val freqPairs = listOf(1 to 2, 2 to 1, 3 to 2, 1 to 3)
    repeat(phases.size) { i ->
        val t = phases[i % phases.size] * 2f * PI.toFloat()
        val (fa, fb) = freqPairs[i % freqPairs.size]
        val ax = w * (0.22f + 0.03f * (i % 3))
        val ay = h * (0.20f + 0.04f * ((i + 1) % 3))
        val cx = w / 2f + ax * sin(fa * t + i * 1.7f)
        val cy = h / 2f + ay * cos(fb * t + i * 2.3f)
        val r = baseRadius * (1f + 0.16f * sin(t * 0.7f + i))
        val color = colors[i % colors.size]
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(color.copy(alpha = 0.82f), Color.Transparent),
                center = Offset(cx, cy),
                radius = r,
            ),
            radius = r,
            center = Offset(cx, cy),
        )
    }
}
// ============================================================================
// 真·实时毛玻璃：把列表内容录进 GraphicsLayer，顶栏下缘的衔接带重绘该画面
// 并施加 RenderEffect 模糊 + 向下渐隐——内容从顶栏下滚过时即被模糊衔接。
// 需要 Compose UI 1.7+（rememberGraphicsLayer / GraphicsLayer.record）；
// API<31 无 RenderEffect 时自动跳过模糊、仅保留渐隐遮罩。
// ============================================================================

/** 录制修饰符：内容绘制的同时录进 [layer]，供其他绘制位置重放。 */
fun Modifier.captureTo(layer: GraphicsLayer): Modifier =
    drawWithContent {
        layer.record(
            size = IntSize(size.width.toInt(), size.height.toInt()),
        ) { this@drawWithContent.drawContent() }
        drawContent()
    }

/**
 * 顶栏毛玻璃表面：[enabled] 时原位重放 [captured] 录制的列表画面并整体高斯模糊，
 * 叠一层很淡的 surface 保证顶栏文字可读，模糊层在底缘向下渐隐（不叠白边），
 * 与下方清晰内容软衔接；未启用或 API<31（无 RenderEffect）时回退为不透明 surface 实底。
 */
@Composable
fun GlassBarSurface(
    captured: GraphicsLayer?,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val cs = MaterialTheme.colorScheme
    val density = androidx.compose.ui.platform.LocalDensity.current
    val blurPx = with(density) { 30.dp.toPx() }
    val fadePx = with(density) { 24.dp.toPx() }
    val canBlur = enabled && captured != null && Build.VERSION.SDK_INT >= 31
    Box(modifier.fillMaxWidth()) {
        if (canBlur) {
            // 背景：重放列表画面（原位，顶栏与列表同坐标系）+ RenderEffect 模糊 + 淡蒙版
            val layer = captured
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .graphicsLayer {
                        renderEffect = android.graphics.RenderEffect
                            .createBlurEffect(blurPx, blurPx, android.graphics.Shader.TileMode.CLAMP)
                            .asComposeRenderEffect()
                    }
                    .drawBehind {
                        if (layer == null) return@drawBehind
                        drawIntoCanvas { canvas ->
                            val nc = canvas.nativeCanvas
                            val w = size.width
                            val h = size.height
                            val sc = nc.saveLayer(null, null)
                            drawLayer(layer)
                            // 可读性蒙版：只做很淡的一层，避免顶栏发白
                            drawRect(cs.surface.copy(alpha = 0.32f))
                            // 底缘向下渐隐：模糊层整体淡出，不留硬边，也不叠白色带
                            val fadeTop = (h - fadePx).coerceAtLeast(0f)
                            val mask = android.graphics.Paint()
                            mask.shader = android.graphics.LinearGradient(
                                0f, fadeTop, 0f, h,
                                intArrayOf(android.graphics.Color.BLACK, android.graphics.Color.TRANSPARENT),
                                floatArrayOf(0f, 1f),
                                android.graphics.Shader.TileMode.CLAMP,
                            )
                            mask.xfermode = android.graphics.PorterDuffXfermode(
                                android.graphics.PorterDuff.Mode.DST_IN,
                            )
                            nc.drawRect(android.graphics.RectF(0f, fadeTop, w, h), mask)
                            nc.restoreToCount(sc)
                        }
                    },
            )
        } else {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .background(cs.surface),
            )
        }
        // 顶栏主体始终保持清晰。模糊只作用在背景层，避免搜索框、图标和文字被处理。
        content()
    }
}
@Composable
fun AlbumBlurBackground(
    coverUri: String?,
    seedColor: Long = 0L,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color(seedColor))
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(0.dp)),
    ) {
        if (!coverUri.isNullOrBlank()) {
            val request = remember(coverUri) {
                ImageRequest.Builder(context)
                    .data(coverUri)
                    .allowHardware(false)
                    .precision(Precision.EXACT)
                    .scale(Scale.FIT)
                    .crossfade(false)
                    .build()
            }
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        scaleX = 1.35f
                        scaleY = 1.35f
                        if (Build.VERSION.SDK_INT >= 31) {
                            renderEffect = android.graphics.RenderEffect.createBlurEffect(
                                128f, 128f, android.graphics.Shader.TileMode.CLAMP,
                            ).asComposeRenderEffect()
                        }
                    },
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    if (isSystemInDarkTheme()) Color.Black.copy(alpha = 0.32f)
                    else Color.White.copy(alpha = 0.20f),
                ),
        )
    }
}
