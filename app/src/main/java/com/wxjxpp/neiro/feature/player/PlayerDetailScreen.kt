package com.wxjxpp.neiro.feature.player

import android.content.res.Configuration
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsIgnoringVisibility
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import android.os.Build
import com.wxjxpp.neiro.core.model.Lyrics
import com.wxjxpp.neiro.core.model.MediaLocation
import com.wxjxpp.neiro.core.model.PlaybackState
import com.wxjxpp.neiro.core.model.Quality
import com.wxjxpp.neiro.core.model.RepeatMode
import com.wxjxpp.neiro.core.model.Song
import com.wxjxpp.neiro.ui.components.AlbumBlurBackground
import com.wxjxpp.neiro.ui.components.HyperOsBackground
import com.wxjxpp.neiro.ui.components.SongCover
import com.wxjxpp.neiro.ui.theme.AppTheme
import kotlinx.coroutines.delay
import kotlin.math.abs

/** 长按播放键切换纯净模式所需的按住时长：0.29 秒。 */
private const val PURE_MODE_LONG_PRESS_MS = 290L

@OptIn(
    ExperimentalMaterial3Api::class,
    ExperimentalMaterial3ExpressiveApi::class,
    ExperimentalFoundationApi::class,
    ExperimentalLayoutApi::class,
)
@Composable
fun PlayerDetailScreen(
    state: PlaybackState,
    lyrics: Lyrics,
    showTranslation: Boolean,
    lyricsOffsetMs: Long,
    ambientGlow: Boolean,
    topBarBlurEnabled: Boolean = true,
    queue: List<Song>,
    lyricsFontScale: Float = 1f,
    lyricsGapScale: Float = 1f,
    pureModeDefault: Boolean = false,
    onPureModeChange: (Boolean) -> Unit = {},
    sheetProgress: Float = 1f,
    onCollapseToPlayer: () -> Unit = {},
    onExpandLyrics: () -> Unit = {},
    onDrag: (Float) -> Unit = {},
    onDragEnd: () -> Unit = {},
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeekFraction: (Float) -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onPickQueueItem: (Int) -> Unit,
    onLyricsOffsetChange: (Long) -> Unit,
    onMatchLyrics: () -> Unit = {},
    onToggleTranslation: () -> Unit = {},
    onSpeedChange: (Float) -> Unit = {},
    currentQuality: Quality = Quality.Standard,
    onQualityChange: (Quality) -> Unit = {},
    eqEnabled: Boolean = false,
    eqGains: FloatArray = FloatArray(10),
    eqCustomPresetsJson: String = "[]",
    onToggleEqualizer: (Boolean) -> Unit = {},
    onEqGainsChange: (FloatArray) -> Unit = {},
    isFavorite: Boolean = false,
    onToggleFavorite: (() -> Unit)? = null,
    isDownloading: Boolean = false,
    onDownload: (() -> Unit)? = null,
) {
    val song = state.current ?: return
    val dimens = AppTheme.dimens
    var translationOn by remember(showTranslation) { mutableStateOf(showTranslation) }
    val pureMode = pureModeDefault
    var showQueue by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var showAudioFxSheet by remember { mutableStateOf(false) }
    var mainAreaTopPx by remember { mutableFloatStateOf(0f) }
    val isRemoteSong = song.location is MediaLocation.Remote
    // 用 IgnoringVisibility：隐藏状态栏后顶部安全区仍按有状态栏时保留，视图不上移
    val statusBarPadding = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues()
    val configuration = LocalConfiguration.current
    // 平板（最小宽度 >= 600dp）或横屏：固定双栏，左栏恒为大封面，右栏恒为歌词。
    val isWidePlayer = configuration.smallestScreenWidthDp >= 600 ||
        configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    val lyricPhase = ((sheetProgress - 1f) / 1f).coerceIn(0f, 1f)
    val lyricsMode = lyricPhase > 0.5f

    val context = androidx.compose.ui.platform.LocalContext.current
    val coverBitmapForPalette by androidx.compose.runtime.produceState<android.graphics.Bitmap?>(
        initialValue = null,
        key1 = song.coverUri,
    ) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching {
                val uri = song.coverUri?.takeIf { it.isNotBlank() }
                    ?: return@runCatching null
                val opts = android.graphics.BitmapFactory.Options().apply { inSampleSize = 24 }
                when {
                    uri.startsWith("content://") ->
                        context.contentResolver.openInputStream(android.net.Uri.parse(uri))
                            ?.use { android.graphics.BitmapFactory.decodeStream(it, null, opts) }
                    uri.startsWith("file://") ->
                        // 内嵌封面抽取后落在缓存目录，以 file:// 地址保存
                        android.net.Uri.parse(uri).path
                            ?.let { android.graphics.BitmapFactory.decodeFile(it, opts) }
                    uri.startsWith("http") -> {
                        val req = coil.request.ImageRequest.Builder(context)
                            .data(uri)
                            .allowHardware(false)
                            .build()
                        (coil.Coil.imageLoader(context).execute(req) as? coil.request.SuccessResult)
                            ?.let { it.drawable as? android.graphics.drawable.BitmapDrawable }
                            ?.bitmap
                    }
                    else -> android.graphics.BitmapFactory.decodeFile(uri, opts)
                }
            }.getOrNull()
        }
    }
    val isDarkTheme = MaterialTheme.colorScheme.surface.luminance() < 0.5f
    val vividMode = !isDarkTheme
    val vividPalette by androidx.compose.runtime.produceState(
        initialValue = emptyList<Color>(),
        key1 = coverBitmapForPalette,
    ) {
        val bmp = coverBitmapForPalette
        value = if (bmp == null) {
            emptyList()
        } else {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                runCatching { bmp.extractVividPalette().map { Color(it) } }.getOrDefault(emptyList())
            }
        }
    }
    // 背景主色：由澎湃背景在解析完封面后回传（与背景着色器同一套配色）。
    // 未启用澎湃背景时回退到本屏自己提取的封面主色——背景本身就是模糊封面，同色系依然成立。
    var backgroundPalette by remember(song.id) { mutableStateOf<List<Int>>(emptyList()) }

    val immersiveScheme = remember(vividPalette, song.id, isDarkTheme, vividMode) {
        var dark = darkColorScheme(
            primary = Color(song.coverSeedColor),
            onPrimary = Color.White,
            background = Color(0xFF101014),
            onBackground = Color.White.copy(alpha = 0.92f),
            surface = Color(0xFF16161B),
            onSurface = Color.White.copy(alpha = 0.90f),
            onSurfaceVariant = Color.White.copy(alpha = 0.62f),
            surfaceVariant = Color.White.copy(alpha = 0.08f),
            outline = Color.White.copy(alpha = 0.35f),
        )
        vividPalette.takeIf { it.isNotEmpty() }?.let { pal ->
            val palette = pal.map { it.toArgb() }
            val c = palette.firstOrNull() ?: return@let
            if (vividMode) {
                val vividPrimary = palette.maxByOrNull { p ->
                    val hsv = FloatArray(3)
                    android.graphics.Color.colorToHSV(p, hsv)
                    hsv[1] * (0.4f + hsv[2])
                } ?: c
                dark = dark.copy(
                    primary = Color(vividPrimary),
                    onPrimary = Color(0xFF14141A),
                    background = Color(
                        androidx.core.graphics.ColorUtils.blendARGB(vividPrimary, Color.White.toArgb(), 0.68f),
                    ),
                    surface = Color(
                        androidx.core.graphics.ColorUtils.blendARGB(palette.last(), Color.White.toArgb(), 0.78f),
                    ),
                    onBackground = Color(0xFF14141A).copy(alpha = 0.95f),
                    onSurface = Color(0xFF14141A).copy(alpha = 0.93f),
                    onSurfaceVariant = Color(0xFF14141A).copy(alpha = 0.62f),
                    surfaceVariant = Color(0xFF14141A).copy(alpha = 0.07f),
                    outline = Color(0xFF14141A).copy(alpha = 0.35f),
                )
                return@let
            }
            val coverLum = androidx.core.graphics.ColorUtils.calculateLuminance(c)
            val lightCanvas = !isDarkTheme && coverLum > 0.42
            val bgArgb: Int
            val sfArgb: Int
            if (lightCanvas) {
                bgArgb = androidx.core.graphics.ColorUtils.blendARGB(c, Color.White.toArgb(), 0.55f)
                sfArgb = androidx.core.graphics.ColorUtils.blendARGB(c, Color.White.toArgb(), 0.38f)
            } else {
                val bgMix = if (isDarkTheme) 0.34f else 0.52f
                val sfMix = if (isDarkTheme) 0.22f else 0.40f
                bgArgb = androidx.core.graphics.ColorUtils.blendARGB(Color.Black.toArgb(), c, bgMix)
                sfArgb = androidx.core.graphics.ColorUtils.blendARGB(Color.Black.toArgb(), c, sfMix)
            }
            val fg = if (androidx.core.graphics.ColorUtils.calculateLuminance(bgArgb) > 0.35) {
                Color(0xFF14141A)
            } else {
                Color.White
            }
            dark = dark.copy(
                primary = Color(c),
                background = Color(bgArgb),
                surface = Color(sfArgb),
                onBackground = fg.copy(alpha = 0.94f),
                onSurface = fg.copy(alpha = 0.92f),
                onSurfaceVariant = fg.copy(alpha = 0.66f),
                surfaceVariant = fg.copy(alpha = 0.10f),
                outline = fg.copy(alpha = 0.38f),
                onPrimary = if (coverLum > 0.42) Color(0xFF14141A) else Color.White,
            )
        }
        dark
    }
    val canvasLum = androidx.core.graphics.ColorUtils.calculateLuminance(immersiveScheme.background.toArgb())
    val accentColor = remember(vividPalette, song.id, isDarkTheme, canvasLum) {
        fun lum(argb: Int) = androidx.core.graphics.ColorUtils.calculateLuminance(argb)
        data class Cand(val hsv: FloatArray, val score: Float)
        val best: Cand? = vividPalette.mapNotNull { col ->
            val argb = col.toArgb()
            val hsv = FloatArray(3).also { android.graphics.Color.colorToHSV(argb, it) }
            if (hsv[1] < 0.18f) return@mapNotNull null
            val contrast = kotlin.math.abs((lum(argb) - canvasLum).toDouble()).toFloat()
            Cand(hsv, (contrast * (0.35f + hsv[1])).toFloat())
        }.maxByOrNull { it.score }
        if (best == null) {
            if (canvasLum < 0.5f) Color(0xFFE8EAF0) else Color(0xFF2A2C33)
        } else {
            val hsv = floatArrayOf(best.hsv[0], best.hsv[1], best.hsv[2])
            if (canvasLum < 0.5f && hsv[2] < 0.72f) hsv[2] = 0.72f
            if (canvasLum >= 0.5f && hsv[2] > 0.55f) hsv[2] = 0.55f
            Color(android.graphics.Color.HSVToColor(hsv))
        }
    }
    val finalScheme = remember(immersiveScheme, accentColor) {
        val onAcc = if (androidx.core.graphics.ColorUtils.calculateLuminance(accentColor.toArgb()) > 0.4f) {
            Color(0xFF14141A)
        } else Color.White
        immersiveScheme.copy(
            primary = accentColor,
            onPrimary = onAcc,
            secondaryContainer = accentColor.copy(alpha = 0.16f),
            onSecondaryContainer = accentColor,
            tertiary = accentColor,
        )
    }
    // 按钮取色：与背景同色系——直接用背景那套封面主色，不再单独挑"对比强调色"。
    // 底色在主色上做轻微提亮/压暗，保证按钮在同色背景上仍然可辨；图标色按亮度取反差。
    val buttonContainer = remember(backgroundPalette, vividPalette, isDarkTheme) {
        val base = backgroundPalette.firstOrNull()
            ?: vividPalette.firstOrNull()?.toArgb()
        if (base == null) {
            if (isDarkTheme) Color(0xFF2A2C33) else Color(0xFFE9ECF2)
        } else {
            Color(
                androidx.core.graphics.ColorUtils.blendARGB(
                    base,
                    if (isDarkTheme) android.graphics.Color.WHITE else android.graphics.Color.BLACK,
                    if (isDarkTheme) 0.14f else 0.10f,
                ),
            )
        }
    }
    val buttonContent = remember(buttonContainer) {
        if (androidx.core.graphics.ColorUtils.calculateLuminance(buttonContainer.toArgb()) > 0.42f) {
            Color(0xFF14141A)
        } else {
            Color.White
        }
    }
    androidx.compose.material3.MaterialTheme(colorScheme = finalScheme) {
    Box(modifier = Modifier.fillMaxSize()) {
        // 播放页与歌词页共用同一背景：澎湃流光；关闭流光或系统低于 Android 13 时用高斯模糊专辑图。
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface),
        )
        if (ambientGlow && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            HyperOsBackground(
                coverUri = song.coverUri,
                seedColor = Color(song.coverSeedColor),
                embeddedArtUri = (song.location as? MediaLocation.Local)?.uri,
                paused = !state.isPlaying,
                modifier = Modifier.fillMaxSize(),
                onPalette = { backgroundPalette = it },
            )
        } else {
            AlbumBlurBackground(
                coverUri = song.coverUri,
                seedColor = song.coverSeedColor,
                modifier = Modifier.fillMaxSize(),
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .height(statusBarPadding.calculateTopPadding() + 88.dp)
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.30f),
                        1f to Color.Transparent,
                    ),
                )
                .pointerInput(Unit) {
                    detectVerticalDragGestures(
                        onDragEnd = onDragEnd,
                        onDragCancel = onDragEnd,
                    ) { change, dragAmount ->
                        change.consume()
                        if (dragAmount > 0f) onDrag(dragAmount)
                    }
                },
        )
        if (isWidePlayer) {
            // ===== 横屏 / 平板：固定双栏，不做封面↔歌词变形 =====
            // 左栏恒为大专辑图 + 进度与播放控制；右栏恒为歌词。
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusBarPadding.calculateTopPadding()),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(horizontal = dimens.spaceXl)
                        // 横屏高度有限：底部留出安全边距，播放控件不再贴底
                        .padding(bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    // 封面按左栏剩余空间取正方形最大值，不再用固定扣减把封面压小
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth()
                            .pointerInput(Unit) {
                                detectVerticalDragGestures(
                                    onDragEnd = onDragEnd,
                                    onDragCancel = onDragEnd,
                                ) { change, dragAmount ->
                                    change.consume()
                                    onDrag(dragAmount)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        BoxWithConstraints {
                            val side = minOf(maxWidth, maxHeight)
                            TransitioningSongCover(
                                song = song,
                                size = side,
                                radius = dimens.detailCoverRadius,
                            )
                        }
                    }
                    PlayerSeekSection(
                        state = state,
                        onSeekFraction = onSeekFraction,
                        horizontalPadding = 0.dp,
                    )
                    PlayerTransportRow(
                        state = state,
                        pureMode = pureMode,
                        buttonContainer = buttonContainer,
                        buttonContent = buttonContent,
                        onTogglePlay = onTogglePlay,
                        onNext = onNext,
                        onPrevious = onPrevious,
                        onToggleShuffle = onToggleShuffle,
                        onCycleRepeat = onCycleRepeat,
                        onQueueClick = { showQueue = true },
                        onPureModeChange = onPureModeChange,
                        horizontalPadding = 0.dp,
                        verticalPadding = 0.dp,
                    )
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .padding(end = dimens.spaceXl)
                        .padding(bottom = 24.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = dimens.spaceLg, vertical = dimens.spaceSm),
                    ) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song.artistName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                    ) {
                        LyricsArea(
                            lyrics = lyrics,
                            state = state,
                            song = song,
                            translationOn = translationOn,
                            lyricsOffsetMs = lyricsOffsetMs,
                            lyricsFontScale = lyricsFontScale,
                            lyricsGapScale = lyricsGapScale,
                            // 横屏歌词区高度只有两百多 dp：聚焦行不能再按竖屏的 150dp 下移，
                            // 否则当前句几乎贴到功能区，改成靠上居中
                            focusOffset = 56.dp,
                            onSeekTo = onSeekTo,
                            onMatchLyrics = onMatchLyrics,
                        )
                    }
                    // 功能区始终保留原有高度：纯净模式只隐藏图标，控件不下沉
                    Box(
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (!pureMode) {
                            PlayerFunctionRow(
                                hasTranslation = lyrics.hasTranslation,
                                lyricsMode = true,
                                translationOn = translationOn,
                                isFavorite = isFavorite,
                                onToggleFavorite = onToggleFavorite,
                                onToggleLyrics = null,
                                onToggleTranslation = {
                                    translationOn = !translationOn
                                    onToggleTranslation()
                                },
                                onOpenAudioFx = { showAudioFxSheet = true },
                                onOpenMore = { showMoreMenu = true },
                            )
                        }
                    }
                }
            }
        } else {
            // ===== 竖屏：封面 ↔ 歌词连续过渡 =====
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = statusBarPadding.calculateTopPadding()),
            ) {
                Spacer(Modifier.height(dimens.spaceSm))
                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = dimens.spaceXl, vertical = dimens.spaceSm)
                            .graphicsLayer {
                                alpha = 1f - (lyricPhase * 2.2f).coerceIn(0f, 1f)
                                val sc = 1f - 0.12f * lyricPhase
                                scaleX = sc; scaleY = sc
                                cameraDistance = 8f * density
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = song.title,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = song.artistName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            modifier = Modifier.marqueeIfLong(),
                        )
                    }
                    Row(
                        modifier = Modifier
                            .matchParentSize()
                            .graphicsLayer {
                                alpha = ((lyricPhase - 0.55f) * 3f).coerceIn(0f, 1f)
                                translationY = (1f - ((lyricPhase - 0.55f) * 3f).coerceIn(0f, 1f)) * 14.dp.toPx()
                            }
                            .padding(start = 12.dp, end = dimens.spaceXl, top = 4.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Spacer(modifier = Modifier.size(52.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(start = 12.dp),
                        ) {
                            Text(
                                text = song.title,
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = song.artistName,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            androidx.compose.material3.TextButton(onClick = onMatchLyrics) {
                                Text("从网络匹配歌词")
                            }
                        }
                    } else {
                        // Expr 实验：Accompanist 歌词渲染（黏滞弹簧行切换动画）
                        AccompanistLyricsPane(
                            lyrics = lyrics,
                            positionMs = state.positionMs,
                            title = song.title,
                            artistName = song.artistName,
                            isPlaying = state.isPlaying,
                            showTranslation = translationOn,
                            offsetMs = lyricsOffsetMs,
                            fontScale = lyricsFontScale,
                            gapScale = lyricsGapScale,
                            onSeekTo = onSeekTo,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                }
            }
        }
        // 变形封面（根层）：单一实例在「播放页大图」与「歌词页头部小图」之间做矩形插值。
        // 纯位移 + 尺寸变化：无淡入淡出、无实例切换；拖拽全量转发保证跟手，点击进入歌词页。
        run {
            val tMorph = lyricPhase.coerceIn(0f, 1f)
            val density = LocalDensity.current
            val screenWpx = with(density) { configuration.screenWidthDp.dp.toPx() }
            val screenHpx = with(density) { configuration.screenHeightDp.dp.toPx() }
            val statusBarPx = with(density) { statusBarPadding.calculateTopPadding().toPx() }
            val spaceSmPx = with(density) { dimens.spaceSm.toPx() }
            val coverTarget = dimens.detailCoverSize * 1.10f
            // 横屏左栏可用高度较小，封面按视口缩放，避免压住底部控制台。
            val effectiveCoverTarget = if (isWidePlayer) {
                coverTarget.coerceAtMost((configuration.screenHeightDp * 0.36f).dp)
            } else {
                coverTarget
            }
            val bigSizePx = with(density) { effectiveCoverTarget.toPx() }
            val smallLeftPx = with(density) { 12.dp.toPx() }
            val leftPanelWidthPx = if (isWidePlayer) screenWpx * 0.5f else screenWpx
            val bigLeft = (leftPanelWidthPx - bigSizePx) / 2f
            val bigTop = if (isWidePlayer) {
                statusBarPx + with(density) { 88.dp.toPx() }
            } else {
                mainAreaTopPx + screenHpx * 0.25f - statusBarPx - spaceSmPx
            }
            val smallTop = statusBarPx + spaceSmPx + with(density) { 4.dp.toPx() }
            SongCover(
                song = song,
                size = with(density) { androidx.compose.ui.unit.lerp(coverTarget, 52.dp, tMorph) },
                radius = with(density) {
                    androidx.compose.ui.unit.lerp(dimens.detailCoverRadius, 9.dp, tMorph)
                },
                // 详情页大图走独立全清缓存键：歌词页往返不再命中低清缓存
                fullQuality = true,
                // 解码尺寸钉在大图最大端：歌词页阶段也按大图解码，
                // 回到大图时直接命中同一张高清位图（避免小图放大复用→发糊）
                fullQualitySize = effectiveCoverTarget,
                modifier = Modifier
                    .offset(
                        x = with(density) { (bigLeft + (smallLeftPx - bigLeft) * tMorph).toDp() },
                        y = with(density) { (bigTop + (smallTop - bigTop) * tMorph).toDp() },
                    )
                    // 注意：不加 shadowElevation——graphicsLayer 阴影是矩形轮廓，
                    // 不跟随圆角，会在封面背后露出方形阴影边角
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = onDragEnd,
                            onDragCancel = onDragEnd,
                        ) { change, dragAmount ->
                            change.consume()
                            onDrag(dragAmount)
                        }
                    }
                }
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .onGloballyPositioned { mainAreaTopPx = it.positionInParent().y }
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = onDragEnd,
                                onDragCancel = onDragEnd,
                            ) { change, dragAmount ->
                                change.consume()
                                onDrag(dragAmount)
                            }
                        },
                ) {
                    val t = lyricPhase.coerceIn(0f, 1f)
                    if (sheetProgress > 0.5f) {
                        Box(
                            modifier = Modifier
                                .matchParentSize()
                                .graphicsLayer {
                                    translationY = (1f - ((t - 0.25f) / 0.75f).coerceIn(0f, 1f)) * size.height
                                    alpha = ((t - 0.15f) / 0.35f).coerceIn(0f, 1f)
                                },
                        ) {
                            LyricsArea(
                                lyrics = lyrics,
                                state = state,
                                song = song,
                                translationOn = translationOn,
                                lyricsOffsetMs = lyricsOffsetMs,
                                lyricsFontScale = lyricsFontScale,
                                lyricsGapScale = lyricsGapScale,
                                onSeekTo = onSeekTo,
                                onMatchLyrics = onMatchLyrics,
                            )
                        }
                    }
                }
            }
            run {
                val tMorph = lyricPhase.coerceIn(0f, 1f)
                val density = LocalDensity.current
                val screenWpx = with(density) { configuration.screenWidthDp.dp.toPx() }
                val screenHpx = with(density) { configuration.screenHeightDp.dp.toPx() }
                val statusBarPx = with(density) { statusBarPadding.calculateTopPadding().toPx() }
                val spaceSmPx = with(density) { dimens.spaceSm.toPx() }
                val coverTarget = dimens.detailCoverSize * 1.10f
                val bigSizePx = with(density) { coverTarget.toPx() }
                val smallLeftPx = with(density) { 12.dp.toPx() }
                val bigLeft = (screenWpx - bigSizePx) / 2f
                val bigTop = mainAreaTopPx + screenHpx * 0.25f - statusBarPx - spaceSmPx
                val smallTop = statusBarPx + spaceSmPx + with(density) { 4.dp.toPx() }
                TransitioningSongCover(
                    song = song,
                    size = with(density) { lerp(coverTarget, 52.dp, tMorph) },
                    radius = with(density) { lerp(dimens.detailCoverRadius, 9.dp, tMorph) },
                    modifier = Modifier
                        .offset(
                            x = with(density) { (bigLeft + (smallLeftPx - bigLeft) * tMorph).toDp() },
                            y = with(density) { (bigTop + (smallTop - bigTop) * tMorph).toDp() },
                        )
                        .pointerInput(Unit) {
                            detectVerticalDragGestures(
                                onDragEnd = onDragEnd,
                                onDragCancel = onDragEnd,
                            ) { change, dragAmount ->
                                change.consume()
                                onDrag(dragAmount)
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(onTap = {
                                if (lyricsMode) onCollapseToPlayer() else onExpandLyrics()
                            })
                        },
                )
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            ) {
                if (!lyrics.isEmpty) {
                    CoverLyricsBanner(
                        lyrics = lyrics,
                        positionMs = state.positionMs,
                        isPlaying = state.isPlaying,
                        active = sheetProgress > 0.05f && lyricPhase < 0.62f,
                        title = song.title,
                        artistName = song.artistName,
                        showTranslation = showTranslation,
                        onClick = onExpandLyrics,
                        modifier = Modifier
                            .fillMaxWidth()
                            .graphicsLayer {
                                alpha = (1f - lyricPhase / 0.62f).coerceIn(0f, 1f)
                            },
                    )
                }
                PlayerSeekSection(
                    state = state,
                    onSeekFraction = onSeekFraction,
                    horizontalPadding = dimens.spaceXl,
                )
                PlayerTransportRow(
                    state = state,
                    pureMode = pureMode,
                    buttonContainer = buttonContainer,
                    buttonContent = buttonContent,
                    onTogglePlay = onTogglePlay,
                    onNext = onNext,
                    onPrevious = onPrevious,
                    onToggleShuffle = onToggleShuffle,
                    onCycleRepeat = onCycleRepeat,
                    onQueueClick = { showQueue = true },
                    onPureModeChange = onPureModeChange,
                    horizontalPadding = dimens.spaceLg,
                    verticalPadding = dimens.spaceSm,
                )
                Box(
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!pureMode) {
                        PlayerFunctionRow(
                            hasTranslation = lyrics.hasTranslation,
                            lyricsMode = lyricsMode,
                            translationOn = translationOn,
                            isFavorite = isFavorite,
                            onToggleFavorite = onToggleFavorite,
                            onToggleLyrics = {
                                if (lyricsMode) onCollapseToPlayer() else onExpandLyrics()
                            },
                            onToggleTranslation = {
                                translationOn = !translationOn
                                onToggleTranslation()
                            },
                            onOpenAudioFx = { showAudioFxSheet = true },
                            onOpenMore = { showMoreMenu = true },
                        )
                    }
                }
            }
        }
    }
    if (showQueue && !pureMode) {
        QueueSheet(
            queue = queue,
            currentSongId = song.id,
            onDismiss = { showQueue = false },
            onPick = { index ->
                onPickQueueItem(index)
                showQueue = false
            },
        )
    }
    if (showMoreMenu && !pureMode) {
        ModalBottomSheet(
            onDismissRequest = { showMoreMenu = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text(
                    text = "更多操作",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
                )
                if (isRemoteSong && onDownload != null) {
                    SheetActionRow(
                        icon = Icons.Rounded.Download,
                        label = if (isDownloading) "正在下载…" else "下载歌曲",
                        enabled = !isDownloading,
                        onClick = {
                            showMoreMenu = false
                            onDownload?.invoke()
                        },
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.width(16.dp))
                        Text("歌词偏移", style = MaterialTheme.typography.bodyLarge)
                        Spacer(Modifier.weight(1f))
                        Text(
                            text = "%+d ms".format(lyricsOffsetMs),
                            style = MaterialTheme.typography.labelLarge,
                            color = if (lyricsOffsetMs != 0L) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Slider(
                        value = lyricsOffsetMs.toFloat().coerceIn(-5000f, 5000f),
                        onValueChange = { onLyricsOffsetChange(it.toLong()) },
                        valueRange = -5000f..5000f,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("-5s", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Spacer(Modifier.weight(1f))
                        TextButton(onClick = { onLyricsOffsetChange(lyricsOffsetMs - 100) }) {
                            Text("-100ms", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = { onLyricsOffsetChange(0L) }) {
                            Text("重置", style = MaterialTheme.typography.labelMedium)
                        }
                        TextButton(onClick = { onLyricsOffsetChange(lyricsOffsetMs + 100) }) {
                            Text("+100ms", style = MaterialTheme.typography.labelMedium)
                        }
                        Spacer(Modifier.weight(1f))
                        Text("+5s", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (lyrics.hasTranslation) {
                    SheetActionRow(
                        icon = Icons.Rounded.Translate,
                        label = "歌词翻译",
                        checked = translationOn,
                        onClick = {
                            translationOn = !translationOn
                            onToggleTranslation()
                        },
                    )
                }
            }
        }
    }
    if (showAudioFxSheet && !pureMode) {
        ModalBottomSheet(
            onDismissRequest = { showAudioFxSheet = false },
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
        ) {
            Column(modifier = Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
                Text("音质与音效", style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp))
                Text(
                    text = "倍速播放",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 24.dp),
                ) {
                    listOf(1f, 1.25f, 1.5f, 2f).forEach { sp ->
                        val selected = abs(state.speed - sp) < 0.01f
                        Button(
                            onClick = { onSpeedChange(sp) },
                            colors = if (selected) ButtonDefaults.buttonColors()
                                     else ButtonDefaults.buttonColors().copy(
                                         containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                         contentColor = MaterialTheme.colorScheme.onSurface),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp),
                        ) {
                            Text(if (sp == 1f) "1x" else "${sp}x", fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (isRemoteSong) {
                    Text(
                        text = "音质",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 6.dp),
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 24.dp),
                    ) {
                        listOf(
                            Quality.Low to "低",
                            Quality.Standard to "标",
                            Quality.High to "高",
                            Quality.Lossless to "无损",
                            Quality.HiRes to "Hi-Res",
                        ).forEach { (q, label) ->
                            val selQ = currentQuality == q
                            Button(
                                onClick = { if (!selQ) onQualityChange(q) },
                                colors = if (selQ) ButtonDefaults.buttonColors()
                                         else ButtonDefaults.buttonColors().copy(
                                             containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                             contentColor = MaterialTheme.colorScheme.onSurface),
                                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(label, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                EqualizerSection(
                    enabled = eqEnabled,
                    gains = eqGains,
                    customPresetsJson = eqCustomPresetsJson,
                    onToggle = onToggleEqualizer,
                    onGainsChange = onEqGainsChange,
                )
            }
        }
    }
    }
}

/** 进度条 + 当前/总时长。横竖屏共用，仅左右内边距不同。 */
@Composable
private fun PlayerSeekSection(
    state: PlaybackState,
    onSeekFraction: (Float) -> Unit,
    horizontalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    var dragging by remember { mutableStateOf(false) }
    var draggingProgress by remember(state.current?.id) { mutableFloatStateOf(state.progress) }
    val shownProgress = if (dragging) draggingProgress else state.progress
    Column(modifier = modifier.fillMaxWidth()) {
        WavySeekBar(
            progress = shownProgress,
            animated = state.isPlaying && !dragging,
            onValueChange = {
                draggingProgress = it
                dragging = true
            },
            onValueChangeFinished = {
                onSeekFraction(draggingProgress)
                dragging = false
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = horizontalPadding),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = formatDuration(
                    if (dragging) (state.durationMs * shownProgress).toLong() else state.positionMs,
                ),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = formatDuration(state.durationMs),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 随机/上一首/播放/下一首/播放列表。纯净模式只隐藏两侧图标，播放键保持原位。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerTransportRow(
    state: PlaybackState,
    pureMode: Boolean,
    buttonContainer: Color,
    buttonContent: Color,
    onTogglePlay: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleShuffle: () -> Unit,
    onCycleRepeat: () -> Unit,
    onQueueClick: () -> Unit,
    onPureModeChange: (Boolean) -> Unit,
    horizontalPadding: Dp,
    verticalPadding: Dp,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = horizontalPadding, vertical = verticalPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            if (!pureMode) {
                IconButton(
                    onClick = onToggleShuffle,
                    modifier = Modifier.pointerInput(Unit) {
                        detectTapGestures(
                            onTap = { onToggleShuffle() },
                            onLongPress = { onCycleRepeat() },
                        )
                    },
                ) {
                    Icon(
                        imageVector = if (state.shuffle) Icons.Rounded.Shuffle else when (state.repeatMode) {
                            RepeatMode.One -> Icons.Rounded.RepeatOne
                            RepeatMode.All -> Icons.Rounded.Repeat
                            RepeatMode.Off -> Icons.Rounded.Shuffle
                        },
                        contentDescription = "随机/循环（长按切循环）",
                        tint = if (state.shuffle || state.repeatMode != RepeatMode.Off) {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.95f)
                        } else {
                            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                        },
                    )
                }
            }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppTheme.dimens.spaceSm),
        ) {
            // 两侧按钮：与播放键同一套背景色，半透明叠在背景上（同色系、不抢视线）
            val sideColors = IconButtonDefaults.filledIconButtonColors(
                containerColor = buttonContainer.copy(alpha = 0.55f),
                contentColor = buttonContent,
            )
            FilledIconButton(
                onClick = onPrevious,
                shapes = IconButtonDefaults.shapes(
                    shape = IconButtonDefaults.mediumRoundShape,
                    pressedShape = IconButtonDefaults.mediumPressedShape,
                ),
                modifier = Modifier.size(
                    IconButtonDefaults.mediumContainerSize(
                        IconButtonDefaults.IconButtonWidthOption.Uniform,
                    ),
                ),
                colors = sideColors,
            ) {
                Icon(
                    Icons.Rounded.SkipPrevious,
                    contentDescription = "上一首",
                    modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                )
            }
            val playInteraction = remember { MutableInteractionSource() }
            val playPressed by playInteraction.collectIsPressedAsState()
            val haptic = LocalHapticFeedback.current
            var pureToggleConsumed by remember { mutableStateOf(false) }
            LaunchedEffect(playPressed) {
                if (!playPressed) return@LaunchedEffect
                pureToggleConsumed = false
                delay(PURE_MODE_LONG_PRESS_MS)
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onPureModeChange(!pureMode)
                pureToggleConsumed = true
            }
            FilledIconButton(
                onClick = {
                    if (pureToggleConsumed) {
                        pureToggleConsumed = false
                    } else {
                        onTogglePlay()
                    }
                },
                shapes = IconButtonDefaults.shapes(
                    shape = IconButtonDefaults.mediumRoundShape,
                    pressedShape = IconButtonDefaults.mediumPressedShape,
                ),
                modifier = Modifier.size(
                    IconButtonDefaults.mediumContainerSize(
                        IconButtonDefaults.IconButtonWidthOption.Wide,
                    ),
                ),
                interactionSource = playInteraction,
                colors = IconButtonDefaults.filledIconButtonColors(
                    containerColor = buttonContainer,
                    contentColor = buttonContent,
                ),
            ) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (state.isPlaying) {
                        "暂停（长按 0.29 秒切换纯净模式）"
                    } else {
                        "播放（长按 0.29 秒切换纯净模式）"
                    },
                    modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                )
            }
            FilledIconButton(
                onClick = onNext,
                shapes = IconButtonDefaults.shapes(
                    shape = IconButtonDefaults.mediumRoundShape,
                    pressedShape = IconButtonDefaults.mediumPressedShape,
                ),
                modifier = Modifier.size(
                    IconButtonDefaults.mediumContainerSize(
                        IconButtonDefaults.IconButtonWidthOption.Uniform,
                    ),
                ),
                colors = sideColors,
            ) {
                Icon(
                    Icons.Rounded.SkipNext,
                    contentDescription = "下一首",
                    modifier = Modifier.size(IconButtonDefaults.mediumIconSize),
                )
            }
        }
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            if (!pureMode) {
                IconButton(onClick = onQueueClick) {
                    Icon(
                        Icons.Rounded.QueueMusic,
                        contentDescription = "播放列表",
                        tint = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

/**
 * 功能区图标行：收藏 / 歌词切换 / 音质音效 / 翻译 / 更多。
 * [onToggleLyrics] 为 null 时不显示歌词切换（横屏歌词常驻，无需切换）。
 */
@Composable
private fun PlayerFunctionRow(
    hasTranslation: Boolean,
    lyricsMode: Boolean,
    translationOn: Boolean,
    isFavorite: Boolean,
    onToggleFavorite: (() -> Unit)?,
    onToggleLyrics: (() -> Unit)?,
    onToggleTranslation: () -> Unit,
    onOpenAudioFx: () -> Unit,
    onOpenMore: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onToggleFavorite != null) {
            IconButton(onClick = onToggleFavorite) {
                Icon(
                    if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                    contentDescription = if (isFavorite) "取消收藏" else "收藏",
                    tint = if (isFavorite) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.60f)
                    },
                )
            }
        }
        if (onToggleLyrics != null) {
            IconButton(onClick = onToggleLyrics) {
                Icon(
                    Icons.Rounded.Lyrics,
                    contentDescription = "显示歌词",
                    tint = if (lyricsMode) {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.95f)
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    },
                )
            }
        }
        IconButton(onClick = onOpenAudioFx) {
            Icon(
                Icons.Rounded.Equalizer,
                contentDescription = "音质与音效",
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.75f),
            )
        }
        if (hasTranslation) {
            IconButton(onClick = onToggleTranslation) {
                Icon(
                    Icons.Rounded.Translate,
                    contentDescription = if (translationOn) "关闭歌词翻译" else "显示歌词翻译",
                    tint = if (translationOn) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f)
                    },
                )
            }
        }
        IconButton(onClick = onOpenMore) {
            Icon(
                Icons.Rounded.MoreVert,
                contentDescription = "更多",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

/** 歌词区：有歌词走逐字渲染，没有歌词给出网络匹配入口。 */
@Composable
private fun LyricsArea(
    lyrics: Lyrics,
    state: PlaybackState,
    song: Song,
    translationOn: Boolean,
    lyricsOffsetMs: Long,
    lyricsFontScale: Float,
    lyricsGapScale: Float,
    focusOffset: Dp = 150.dp,
    onSeekTo: (Long) -> Unit,
    onMatchLyrics: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (lyrics.isEmpty) {
        Column(
            modifier = modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = "没有找到歌词",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            androidx.compose.material3.TextButton(onClick = onMatchLyrics) {
                Text("从网络匹配歌词")
            }
        }
    } else {
        AccompanistLyricsPane(
            lyrics = lyrics,
            positionMs = state.positionMs,
            title = song.title,
            artistName = song.artistName,
            isPlaying = state.isPlaying,
            showTranslation = translationOn,
            offsetMs = lyricsOffsetMs,
            fontScale = lyricsFontScale,
            gapScale = lyricsGapScale,
            focusOffset = focusOffset,
            onSeekTo = onSeekTo,
            modifier = modifier.fillMaxSize(),
        )
    }
}

@Composable
private fun SheetActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    checked: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 14.dp),
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.85f else 0.35f),
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurface.copy(alpha = if (enabled) 0.92f else 0.38f),
            modifier = Modifier.padding(start = 16.dp).weight(1f),
        )
        if (checked) {
            Icon(Icons.Rounded.Check, contentDescription = "已选",
                tint = MaterialTheme.colorScheme.primary)
        }
    }
}

internal fun qualityLabel(q: Quality): String = when (q) {
    Quality.Low -> "低"
    Quality.Standard -> "标"
    Quality.High -> "高"
    Quality.Lossless -> "无"
    Quality.HiRes -> "Hi"
}

fun android.graphics.Bitmap.extractVividPalette(): List<Int> {
    val pts = listOf(
        0.5f to 0.5f,
        0.25f to 0.25f,
        0.75f to 0.28f,
        0.22f to 0.72f,
        0.78f to 0.74f,
        0.5f to 0.9f,
    )
    val win = maxOf(4, minOf(width, height) / 10)
    val out = mutableListOf<Int>()
    val pixels = IntArray(width * height)
    getPixels(pixels, 0, width, 0, 0, width, height)
    for ((fx, fy) in pts) {
        val cx = (fx * width).toInt().coerceIn(1, width - 2)
        val cy = (fy * height).toInt().coerceIn(1, height - 2)
        var r = 0L; var g = 0L; var b = 0L; var wsum = 0L
        val x0 = (cx - win).coerceAtLeast(0); val x1 = (cx + win).coerceAtMost(width - 1)
        val y0 = (cy - win).coerceAtLeast(0); val y1 = (cy + win).coerceAtMost(height - 1)
        val stride = maxOf(1, win / 4)
        for (y in y0..y1 step stride) {
            val rowBase = y * width
            for (x in x0..x1 step stride) {
                val px = pixels[rowBase + x]
                val pr = (px shr 16) and 0xFF; val pg = (px shr 8) and 0xFF; val pb = px and 0xFF
                val mx = maxOf(pr, pg, pb); val mn = minOf(pr, pg, pb)
                val sat = mx - mn
                val lum = (pr * 3 + pg * 6 + pb) / 10
                val w = (sat.toLong() * sat + 64L) * (60L + lum)
                r += pr * w; g += pg * w; b += pb * w; wsum += w
            }
        }
        if (wsum == 0L) continue
        var c = android.graphics.Color.rgb(
            (r / wsum).toInt().coerceIn(0, 255),
            (g / wsum).toInt().coerceIn(0, 255),
            (b / wsum).toInt().coerceIn(0, 255),
        )
        c = brightenVivid(c)
        if (out.none { androidx.core.graphics.ColorUtils.calculateLuminance(it) > 0 && colorDistSq(it, c) < 3000 }) {
            out.add(c)
        }
    }
    if (out.isEmpty()) out.add(android.graphics.Color.rgb(120, 160, 255))
    return out
}

private fun brightenVivid(argb: Int): Int {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(argb, hsv)
    val neutral = hsv[1] < 0.15f
    if (!neutral) {
        hsv[1] = hsv[1].coerceIn(0.30f, 0.90f)
    }
    hsv[2] = hsv[2].coerceAtLeast(if (neutral) 0.55f else 0.62f)
    return android.graphics.Color.HSVToColor(hsv)
}

private fun colorDistSq(a: Int, b: Int): Int {
    val dr = ((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)
    val dg = ((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)
    val db = (a and 0xFF) - (b and 0xFF)
    return dr * dr + dg * dg + db * db
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private fun Modifier.marqueeIfLong(): Modifier =
    this.then(Modifier.basicMarquee(iterations = Int.MAX_VALUE))

/** 切歌时交叉淡化新旧封面，并在过渡中段加入短暂高斯模糊。 */
@Composable
private fun TransitioningSongCover(
    song: Song,
    size: Dp,
    radius: Dp,
    modifier: Modifier = Modifier,
) {
    val blurRadius = remember { Animatable(0f) }
    var previousSongId by remember { mutableStateOf(song.id) }
    LaunchedEffect(song.id) {
        if (previousSongId == song.id) return@LaunchedEffect
        previousSongId = song.id
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            blurRadius.snapTo(0f)
            blurRadius.animateTo(24f, tween(durationMillis = 140))
            blurRadius.animateTo(0f, tween(durationMillis = 280))
        }
    }
    Crossfade(
        targetState = song,
        animationSpec = tween(durationMillis = 420),
        label = "songCoverChange",
        modifier = modifier.graphicsLayer {
            clip = true
            shape = RoundedCornerShape(radius)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && blurRadius.value > 0.1f) {
                renderEffect = android.graphics.RenderEffect.createBlurEffect(
                    blurRadius.value,
                    blurRadius.value,
                    android.graphics.Shader.TileMode.CLAMP,
                ).asComposeRenderEffect()
            }
        },
    ) { targetSong ->
        SongCover(
            song = targetSong,
            size = size,
            radius = radius,
            fullQuality = true,
        )
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = (ms / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return "%d:%02d".format(minutes, seconds)
}

@Composable
private fun EqualizerSection(
    enabled: Boolean,
    gains: FloatArray,
    customPresetsJson: String,
    onToggle: (Boolean) -> Unit,
    onGainsChange: (FloatArray) -> Unit,
) {
    val bandFreqs = remember {
        listOf("31", "62", "124", "249", "498", "996", "2k", "4k", "8k", "16k")
    }
    val presets: List<Pair<String, FloatArray>> = remember(customPresetsJson) {
        val builtin = listOf(
            "平直" to FloatArray(10),
            "摇滚" to floatArrayOf(5f, 4f, 3f, 1f, -1f, -1f, 1f, 3f, 4f, 5f),
            "流行" to floatArrayOf(-1f, 2f, 4f, 5f, 3f, 0f, -1f, -1f, 1f, 2f),
            "舞曲" to floatArrayOf(6f, 5f, 2f, 0f, 0f, 3f, 4f, 4f, 3f, 1f),
            "电子" to floatArrayOf(5f, 4f, 1f, 0f, -2f, 2f, 1f, 2f, 5f, 6f),
            "古典" to floatArrayOf(3f, 2f, 0f, 0f, 0f, 0f, -1f, 0f, 2f, 3f),
            "低音增强" to floatArrayOf(8f, 7f, 5f, 2f, 0f, 0f, 0f, 0f, 0f, 0f),
            "人声" to floatArrayOf(-3f, -2f, 0f, 3f, 5f, 5f, 4f, 2f, 0f, -1f),
        )
        val custom = runCatching {
            val arr = org.json.JSONArray(customPresetsJson)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ga = o.optJSONArray("gains") ?: return@mapNotNull null
                o.optString("name") to FloatArray(ga.length()) { j -> ga.optDouble(j).toFloat() }
            }
        }.getOrDefault(emptyList())
        builtin + custom
    }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("均衡器", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.weight(1f))
            Switch(checked = enabled, onCheckedChange = onToggle)
        }
        if (enabled) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                presets.forEach { (name, pgains) ->
                    val selP = gains.contentEquals(pgains)
                    Button(
                        onClick = { onGainsChange(pgains.copyOf()) },
                        colors = if (selP) ButtonDefaults.buttonColors()
                                 else ButtonDefaults.buttonColors().copy(
                                     containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                     contentColor = MaterialTheme.colorScheme.onSurface),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    ) {
                        Text(name, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                gains.forEachIndexed { i, g ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.width(34.dp),
                    ) {
                        Text(
                            text = if (g.toInt() == 0) "0" else "%+d".format(g.toInt()),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (g != 0f) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Box(
                            modifier = Modifier.height(184.dp).fillMaxWidth(),
                            contentAlignment = Alignment.Center,
                        ) {
                            Slider(
                                value = g,
                                onValueChange = { v ->
                                    val next = gains.copyOf(); next[i] = v; onGainsChange(next)
                                },
                                valueRange = -12f..12f,
                                modifier = Modifier
                                    .width(184.dp)
                                    .graphicsLayer {
                                        rotationZ = 270f
                                        transformOrigin = androidx.compose.ui.graphics.TransformOrigin.Center
                                    },
                            )
                        }
                        Text(bandFreqs[i], style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
