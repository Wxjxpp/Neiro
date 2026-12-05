package com.wxjxpp.neiro.ui.components

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.Canvas
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.sqrt

/**
 * HyperOS（澎湃）风格的流动渐变背景。
 *
 * 移植自 https://github.com/leset0ng/hyperos-bg 的 OS3 着色器与预设
 * （其本身来自 miuix 的 BgEffectBackground.kt），用 AGSL RuntimeShader 实现，
 * 仅 Android 13（API 33）及以上可用；低版本调用方应改用 [AmbientGlowBackground]。
 *
 * 与原库的差异：色板不是写死的粉彩 / 蓝紫，而是从专辑封面提取主色后，
 * 按亮 / 暗主题映射成同风格的 3 套配色（见 [CoverPalette]），切歌时平滑过渡。
 *
 * @param coverUri       封面地址（Coil 可加载的任意地址）
 * @param embeddedArtUri 本地歌曲文件地址；coverUri 加载失败时读取文件内嵌封面
 * @param seedColor      封面还没加载出来 / 没有封面时使用的种子色
 * @param paused         true 时冻结动画（暂停播放时省电），颜色过渡仍会走完
 * @param onPalette      封面主色（ARGB，按显著度排序）解析完成时回调；供上层让按钮等
 *                       控件取"与背景同色系"的颜色，避免各算一套配色
 */
@Composable
fun HyperOsBackground(
    coverUri: String?,
    seedColor: Color,
    modifier: Modifier = Modifier,
    embeddedArtUri: String? = null,
    paused: Boolean = false,
    onPalette: ((List<Int>) -> Unit)? = null,
) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    HyperOsBackgroundImpl(coverUri, seedColor, modifier, embeddedArtUri, paused, onPalette)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
@Composable
private fun HyperOsBackgroundImpl(
    coverUri: String?,
    seedColor: Color,
    modifier: Modifier,
    embeddedArtUri: String?,
    paused: Boolean,
    onPalette: ((List<Int>) -> Unit)?,
) {
    val context = LocalContext.current
    val surface = MaterialTheme.colorScheme.background
    val dark = surface.luminance() < 0.5f
    val isPad = LocalConfiguration.current.smallestScreenWidthDp >= 600
    val preset = remember(dark, isPad) { presetFor(dark, isPad) }

    // 封面主色：IO 线程取色；加载中先用种子色，加载完平滑过渡
    val palette by produceState<List<Int>?>(initialValue = null, coverUri, embeddedArtUri) {
        value = withContext(Dispatchers.IO) {
            CoverPalette.loadBitmap(context, coverUri, embeddedArtUri)
                ?.let { runCatching { CoverPalette.extract(it) }.getOrNull() }
        }
    }
    // 主色解析完成后通知上层（按钮等控件据此取"与背景同色系"的颜色）
    LaunchedEffect(palette) {
        palette?.let { onPalette?.invoke(it) }
    }
    val targetColors = remember(palette, dark, seedColor, coverUri, embeddedArtUri) {
        val fallback = if (coverUri.isNullOrBlank() && embeddedArtUri.isNullOrBlank()) {
            CoverPalette.fromSeed(seedColor.toArgb())
        } else {
            // 封面加载期间不展示由 ID 散列得到的随机彩色，避免白封面前先闪出蓝色。
            listOf(0xFFF4F4F4.toInt(), 0xFFDADADA.toInt(), 0xFFBDBDBD.toInt(), 0xFFE8E8E8.toInt())
        }
        CoverPalette.stageColors(palette ?: fallback, dark)
    }

    val shader = remember { RuntimeShader(HYPEROS_OS3_AGSL) }
    val anim = remember { AnimState(targetColors) }
    var tick by remember { mutableLongStateOf(0L) }

    // 帧循环：暂停且颜色已收敛时退出，不空转
    LaunchedEffect(paused, targetColors, preset) {
        var last = withFrameNanos { it }
        while (true) {
            val now = withFrameNanos { it }
            val dt = ((now - last) / 1_000_000_000f).coerceIn(0f, 0.1f)
            last = now
            if (!paused) anim.advance(dt, preset.stageInterval)
            val converged = anim.easeColors(targetColors, dt)
            tick++
            if (paused && converged) break
        }
    }

    Canvas(modifier = modifier) {
        if (tick < 0L) return@Canvas // 读取 tick 以订阅：每帧只重绘，不重组
        drawRect(surface)

        val w = size.width
        val h = size.height
        if (w <= 0f || h <= 0f) return@Canvas
        val bound = boundFor(w, h)
        val frame = anim.frameColors(FloatArray(16))

        shader.setFloatUniform("uResolution", w, h)
        shader.setFloatUniform("uAnimTime", anim.time)
        shader.setFloatUniform("uBound", bound[0], bound[1], bound[2], bound[3])
        shader.setFloatUniform("uTranslateY", 0f)
        shader.setFloatUniform("uPoints", POINTS)
        shader.setFloatUniform("uColors", frame)
        shader.setFloatUniform("uAlphaMulti", 1f)
        shader.setFloatUniform("uNoiseScale", 1.5f)
        shader.setFloatUniform("uPointOffset", preset.pointOffset)
        shader.setFloatUniform("uPointRadiusMulti", 1f)
        shader.setFloatUniform("uSaturateOffset", preset.saturateOffset)
        shader.setFloatUniform("uLightOffset", preset.lightOffset)
        drawRect(ShaderBrush(shader))
    }
}

// ---------------------------------------------------------------------------
// 动画状态：时间 + 色阶弹簧 + 颜色缓动。对应 hyperos-bg 的 render loop。
// ---------------------------------------------------------------------------

private class AnimState(initial: FloatArray) {
    /** 动画时钟（秒）。暂停时不增长，恢复后接着走，不会跳变。 */
    var time = 0f
        private set

    private var stage = 0f
    private var velocity = 0f
    private var targetStage = 0
    private var nextStageTime = -1f

    /** 当前显示的 3 套颜色（缓动中）。 */
    private val shown = initial.copyOf()

    fun advance(dt: Float, interval: Float) {
        if (nextStageTime < 0f) nextStageTime = interval
        time += dt
        while (time >= nextStageTime) {
            targetStage += 1
            nextStageTime += interval
        }
        // 弹簧：stiffness=35, dampingRatio=0.9（与原库 stepSpring 一致）
        val safeDt = dt.coerceIn(0f, 1f / 15f)
        val damping = 2f * 0.9f * sqrt(35f)
        val accel = (targetStage - stage) * 35f - velocity * damping
        val nextVel = velocity + accel * safeDt
        val nextVal = stage + nextVel * safeDt
        if (kotlin.math.abs(targetStage - nextVal) < 0.001f && kotlin.math.abs(nextVel) < 0.001f) {
            stage = targetStage.toFloat()
            velocity = 0f
        } else {
            stage = nextVal
            velocity = nextVel
        }
    }

    /** 把显示色向目标色指数缓动；返回是否已收敛。 */
    fun easeColors(target: FloatArray, dt: Float): Boolean {
        val k = 1f - exp(-dt * 5f)
        var maxDiff = 0f
        for (i in shown.indices) {
            val d = target[i] - shown[i]
            shown[i] += d * k
            if (kotlin.math.abs(d) > maxDiff) maxDiff = kotlin.math.abs(d)
        }
        return maxDiff < 0.002f
    }

    /** 当前帧的 4 点 RGBA：在相邻两个色阶（colors2→colors1→colors2→colors3）之间插值。 */
    fun frameColors(out: FloatArray): FloatArray {
        val base = floor(stage).toInt()
        val frac = stage - base
        val a = setIndex(base)
        val b = setIndex(base + 1)
        for (i in 0 until 16) {
            val s = shown[a * 16 + i]
            val e = shown[b * 16 + i]
            out[i] = s + (e - s) * frac
        }
        return out
    }

    /** 原库 getColorsByStage：index % 4 → 0:colors2 1:colors1 2:colors2 3:colors3 */
    private fun setIndex(stageIndex: Int): Int = when (Math.floorMod(stageIndex, 4)) {
        1 -> 0
        3 -> 2
        else -> 1
    }
}

// ---------------------------------------------------------------------------
// 预设 / 几何
// ---------------------------------------------------------------------------

private class Preset(
    /** 色阶切换间隔（秒）= colorInterpPeriod / 2。 */
    val stageInterval: Float,
    val lightOffset: Float,
    val saturateOffset: Float,
    val pointOffset: Float,
)

/** hyperos-bg OS3 预设里的非颜色参数（颜色改由封面生成）。 */
private fun presetFor(dark: Boolean, pad: Boolean): Preset = when {
    !pad && !dark -> Preset(stageInterval = 5f * 0.5f, lightOffset = 0.1f, saturateOffset = 0.2f, pointOffset = 0.2f)
    !pad && dark -> Preset(stageInterval = 8f * 0.5f, lightOffset = 0f, saturateOffset = 0.17f, pointOffset = 0.4f)
    pad && !dark -> Preset(stageInterval = 7f * 0.5f, lightOffset = 0.1f, saturateOffset = 0.2f, pointOffset = 0.2f)
    else -> Preset(stageInterval = 7f * 0.5f, lightOffset = 0f, saturateOffset = 0f, pointOffset = 0.2f)
}

/** 4 个光斑的 (x, y, 半径)，各预设共用。 */
private val POINTS = floatArrayOf(
    0.8f, 0.2f, 1.0f,
    0.8f, 0.9f, 1.0f,
    0.2f, 0.9f, 1.0f,
    0.2f, 0.2f, 1.0f,
)

/**
 * 对应原库 getBound（isFullSize = true）。
 * 竖屏：直接铺满；横屏：按宽高比拉伸 y 方向并居中，保证光斑在横屏下仍是圆的。
 */
private fun boundFor(width: Float, height: Float): FloatArray {
    if (width <= height) return floatArrayOf(0f, 0f, 1f, 1f)
    val aspect = width / height
    return floatArrayOf(0f, 0.5f - aspect / 2f, 1f, aspect)
}

// ---------------------------------------------------------------------------
// OS3 着色器：hyperos-bg 的 GLSL（WebGL）改写为 AGSL。
// 改动：vec→float 类型名；uv 直接取 fragCoord / uResolution（AGSL 原点在左上，
// 等价于原来的 normalizedUv）；color.a 做除零保护；入口改为 half4 main。
// ---------------------------------------------------------------------------

private const val HYPEROS_OS3_AGSL = """
uniform float2 uResolution;
uniform float uAnimTime;
uniform float4 uBound;
uniform float uTranslateY;
uniform float3 uPoints[4];
uniform float4 uColors[4];
uniform float uAlphaMulti;
uniform float uNoiseScale;
uniform float uPointOffset;
uniform float uPointRadiusMulti;
uniform float uSaturateOffset;
uniform float uLightOffset;

float3 rgb2hsv(float3 c) {
  float4 K = float4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
  float4 p = mix(float4(c.bg, K.wz), float4(c.gb, K.xy), step(c.b, c.g));
  float4 q = mix(float4(p.xyw, c.r), float4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  float e = 1.0e-10;
  return float3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

float3 hsv2rgb(float3 c) {
  float4 K = float4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
  float3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
  return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}

float hash21(float2 p) {
  float3 p3 = fract(float3(p.xyx) * 0.13);
  p3 += dot(p3, p3.yzx + 3.333);
  return fract((p3.x + p3.y) * p3.z);
}

float perlin(float2 x) {
  float2 i = floor(x);
  float2 f = fract(x);
  float a = hash21(i);
  float b = hash21(i + float2(1.0, 0.0));
  float c = hash21(i + float2(0.0, 1.0));
  float d = hash21(i + float2(1.0, 1.0));
  float2 u = f * f * (3.0 - 2.0 * f);
  return mix(a, b, u.x) + (c - a) * u.y * (1.0 - u.x) + (d - b) * u.x * u.y;
}

float gradientNoise(float2 uv) {
  return fract(52.9829189 * fract(dot(uv, float2(0.06711056, 0.00583715))));
}

half4 main(float2 fragCoord) {
  float2 normalizedUv = fragCoord / uResolution;
  float2 uv = normalizedUv;
  uv -= float2(0.0, uTranslateY);
  uv -= uBound.xy;
  uv /= uBound.zw;

  float4 color = float4(0.0);
  float noiseValue = perlin(normalizedUv * uNoiseScale + float2(-uAnimTime, -uAnimTime));

  for (int i = 0; i < 4; i++) {
    float4 pointColor = uColors[i];
    pointColor.rgb *= pointColor.a;
    float2 pt = uPoints[i].xy;
    float rad = uPoints[i].z * uPointRadiusMulti;

    pt.x += sin(uAnimTime + pt.y) * uPointOffset;
    pt.y += cos(uAnimTime + pt.x) * uPointOffset;

    float dist = distance(uv, pt);
    float pct = smoothstep(rad, 0.0, dist);
    color.rgb = mix(color.rgb, pointColor.rgb, pct);
    color.a = mix(color.a, pointColor.a, pct);
  }

  float oppositeNoise = smoothstep(0.0, 1.0, noiseValue);
  color.rgb /= max(color.a, 0.0001);

  float3 hsv = rgb2hsv(color.rgb);
  hsv.y = mix(hsv.y, 0.0, oppositeNoise * uSaturateOffset);
  color.rgb = hsv2rgb(hsv);
  color.rgb += oppositeNoise * uLightOffset;

  color.a = clamp(color.a, 0.0, 1.0);
  color.a *= uAlphaMulti;

  color += (1.0 / 255.0) * gradientNoise(fragCoord) - (0.5 / 255.0);

  return half4(half3(color.rgb * color.a), half(color.a));
}
"""
