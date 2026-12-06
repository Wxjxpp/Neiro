package com.wxjxpp.neiro.feature.player

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextMotion
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mocharealm.accompanist.lyrics.ui.composable.lyrics.KaraokeLyricsView
import com.wxjxpp.neiro.core.model.Lyrics
import kotlin.math.abs

/**
 * Expr 实验分支：Accompanist 歌词渲染包装器。
 *
 * 核心卖点：行切换时 [springPlacement] 的 ApproachLayout 弹簧动画——
 * 行位置变化不是瞬间跳变，而是带阻尼的"拉扯/挤压后复位"，产生黏滞感。
 *
 * 职责：
 * - 把领域模型 [Lyrics] 经 [toSyncedLyrics] 转为库所需的 SyncedLyrics；
 * - 沿用播放页沉浸配色（primary 高亮 / onSurface 正文）；
 * - 字号跟随用户设置（fontScale 映射到 normalLineTextStyle）；
 * - 关闭库内置 BlendMode.Plus 发光（与我们的深色画布叠加会过曝）。
 */
@Composable
fun AccompanistLyricsPane(
    lyrics: Lyrics,
    positionMs: Long,
    title: String,
    artistName: String,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    showTranslation: Boolean = true,
    offsetMs: Long = 0L,
    fontScale: Float = 1f,
    gapScale: Float = 1f,
    /** 聚焦行（当前句）距离歌词区顶部的偏移：竖屏 150dp；横屏歌词区矮，需要更小。 */
    focusOffset: Dp = 150.dp,
    onSeekTo: (Long) -> Unit = {},
) {
    val synced = remember(lyrics, title, artistName, offsetMs) {
        lyrics.toSyncedLyrics(title, artistName)
    }
    val listState = rememberLazyListState()
    val cs = MaterialTheme.colorScheme
    // 关键桥接：库内部用 derivedStateOf 调用 currentPosition()，
    // 必须让它读到 Compose State 才会在进度变化时重新求值——
    // 直接捕获普通参数会导致闭包冻结，歌词不滚动不高亮不响应跳转
    val positionState = androidx.compose.runtime.rememberUpdatedState(positionMs.toInt())
    val playingState = androidx.compose.runtime.rememberUpdatedState(isPlaying)
    // 帧级插值时钟：播放进度源的采样频率低（数百毫秒级），直接喂给逐字染色会卡顿；
    // 这里锚定最近一次外部进度，按真实流逝时间每帧外推，卡拉OK才能丝滑走字
    val smoothPosition = androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableLongStateOf(positionMs)
    }
    LaunchedEffect(Unit) {
        var anchorPos = positionState.value.toLong()
        var anchorNanos = withFrameNanos { it }
        var lastExternal = anchorPos
        // 上一帧是否在播放：用于识别"播放↔暂停"的切换瞬间
        var wasPlaying = playingState.value
        while (true) {
            withFrameNanos { frame ->
                val external = positionState.value.toLong()
                val playing = playingState.value
                if (external != lastExternal) {
                    lastExternal = external
                    val shown = smoothPosition.longValue
                    val drift = shown - external
                    if (abs(drift) > 300 || !playing) {
                        // 大偏差（seek / 起播 / 卡顿缓冲）：硬锚定
                        anchorPos = external
                        anchorNanos = frame
                        smoothPosition.longValue = external
                    } else {
                        // 小漂移（低频采样滞后）：渐进吸收——原实现硬重置导致
                        // 每次采样都回跳一次（锯齿），卡拉OK抖动、句尾提前切换、闪烁
                        anchorPos -= drift / 8
                    }
                }
                if (playing) {
                    if (!wasPlaying) {
                        // 暂停→恢复：锚点时间重置到当前帧，否则暂停时长会被算进外推，
                        // 恢复瞬间歌词直接往前跳一大段
                        anchorPos = smoothPosition.longValue
                        anchorNanos = frame
                    }
                    smoothPosition.longValue = anchorPos + (frame - anchorNanos) / 1_000_000L
                } else if (wasPlaying) {
                    // 播放→暂停的瞬间：把锚点对齐到**当前显示值**而不是回退到旧锚点。
                    // 原实现暂停时直接 smoothPosition = anchorPos，丢掉了"锚点之后已流逝的时间"，
                    // 高亮行因此回滚到锚点所在的那一句（表现为"暂停后歌词倒回去几句"）。
                    // 暂停期间外部进度仍会随 seek / 采样推进，上面 external != lastExternal
                    // 分支会硬锚定，所以这里只在切换瞬间对齐一次即可。
                    anchorPos = smoothPosition.longValue
                    anchorNanos = frame
                }
                wasPlaying = playing
            }
        }
    }
    val normalStyle = remember(cs.onSurface, fontScale) {
        TextStyle(
            fontSize = 30.sp * fontScale,
            fontWeight = FontWeight.Bold,
            textMotion = TextMotion.Animated,
            color = cs.onSurface,
        )
    }
    val accompanimentStyle = remember(cs.onSurfaceVariant, fontScale) {
        TextStyle(
            fontSize = 18.sp * fontScale,
            fontWeight = FontWeight.Bold,
            textMotion = TextMotion.Animated,
            color = cs.onSurfaceVariant,
        )
    }
    KaraokeLyricsView(
        listState = listState,
        lyrics = synced,
        currentPosition = { smoothPosition.longValue.toInt() },
        onLineClicked = { line -> onSeekTo(line.start.toLong()) },
        onLinePressed = {},
        showTranslation = showTranslation,
        showPhonetic = true,
        normalLineTextStyle = normalStyle,
        accompanimentLineTextStyle = accompanimentStyle,
        textColor = cs.onSurface,
        // 关闭 Plus 发光：深色画布上白字叠加会过曝，用普通绘制
        blendMode = BlendMode.SrcOver,
        // 距离渐变模糊（用户要求恢复）：距聚焦行越远模糊越重，梯度加大更明显
        useBlurEffect = true,
        blurDelta = 6f,
        // 聚焦行位置：行顶对齐到歌词区顶部往下 focusOffset 处（竖屏约 35%~40% 高度）
        offset = focusOffset,
        gapScale = gapScale,
        modifier = modifier.graphicsLayer {
            compositingStrategy = CompositingStrategy.Auto
        },
    )
}
