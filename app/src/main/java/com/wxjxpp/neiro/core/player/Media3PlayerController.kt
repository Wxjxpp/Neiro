package com.wxjxpp.neiro.core.player
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Looper
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import com.wxjxpp.neiro.core.model.MediaLocation
import com.wxjxpp.neiro.core.model.PlaybackState
import com.wxjxpp.neiro.core.model.RepeatMode
import com.wxjxpp.neiro.core.model.ShuffleMode
import com.wxjxpp.neiro.core.model.Song
import com.wxjxpp.neiro.core.player.PlaybackService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random
import kotlin.math.pow

/**
 * Media3 播放控制器。
 *
 * 两个关键约束：
 * 1. ExoPlayer 的所有 API 必须在创建它的线程（这里是主线程）调用，
 *    否则会抛 IllegalStateException 直接崩溃。因此对外方法一律经 [onPlayer] 派发。
 * 2. 队列顺序由本类维护，ExoPlayer 只负责单曲解码，
 *    这样真随机 / 伪随机策略完全可控。
 */
@OptIn(UnstableApi::class)
class Media3PlayerController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val progressIntervalMs: Long = 250L,
) : PlayerController {

    /** 拔出耳机自动暂停（含蓝牙断开）。默认开。 */
    @Volatile
    override var pauseOnHeadphoneDisconnect: Boolean = true
        set(value) {
            field = value
            updateNoisyReceiver()
        }


    /** 其他应用抢占音频焦点时暂停。默认开。 */
    @Volatile
    override var pauseOnAudioFocusLoss: Boolean = true

    /**
     * 系统媒体通知（MediaSession）。
     *
     * 惰性创建：第一次真正开始播放时挂到共享会话上，
     * 之后系统媒体通知/锁屏/耳机按钮都通过这个会话控制播放器。
     */
    fun ensureMediaSession() {
        onPlayer { p ->
            // 会话里挂的是包装播放器：上一首 / 下一首走应用自己的队列（ExoPlayer 里只有单曲）
            val wrapper = sessionPlayer ?: NotificationSessionPlayer(
                player = p,
                onNext = { next() },
                onPrevious = { previous() },
            ).also { created -> sessionPlayer = created }
            PlaybackSessionHolder.getOrCreate(context, wrapper)
        }
        runCatching {
            val intent = Intent(context, PlaybackService::class.java)
            try {
                context.startService(intent)
            } catch (e: IllegalStateException) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    throw e
                }
            }
            context.sendBroadcast(Intent(PlaybackService.ACTION_PLAYER_READY))
        }.onFailure {
            Log.w("Media3PlayerController", "启动播放前台服务失败", it)
        }
    }

    /** 对外（MediaSession）的包装播放器；首次建会话时创建。 */
    private var sessionPlayer: NotificationSessionPlayer? = null

    /**
     * 把当前歌词行显示到系统媒体通知 / 控制中心 / 锁屏（替换歌手栏）。
     * null 或空白 = 还原为歌手。
     */
    override fun setMediaLyricLine(line: String?) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            sessionPlayer?.setLyricLine(line)
        } else {
            scope.launch(Dispatchers.Main.immediate) { sessionPlayer?.setLyricLine(line) }
        }
    }

    /** AUDIO_BECOMING_NOISY 广播接收器：拔出耳机/断开蓝牙时系统会发此广播。 */
    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY &&
                pauseOnHeadphoneDisconnect
            ) {
                onPlayer { p -> p.pause() }
            }
        }
    }
    private var noisyReceiverRegistered = false

    /** 按设置开关注册/注销耳机拔出广播。仅在播放中才有必要监听。 */
    private fun updateNoisyReceiver() {
        if (pauseOnHeadphoneDisconnect && !noisyReceiverRegistered) {
            ContextCompat.registerReceiver(
                context,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED,
            )
            noisyReceiverRegistered = true
        } else if (!pauseOnHeadphoneDisconnect && noisyReceiverRegistered) {
            context.unregisterReceiver(becomingNoisyReceiver)
            noisyReceiverRegistered = false
        }
    }

    /**
     * 在线歌曲取流回调。
     *
     * 在线音源的播放地址是临时的，必须播放前解析。这里用回调注入而不是
     * 直接依赖音源注册表，播放层因此不必知道"音源"这个概念。
     * 返回 null 表示取流失败，[onPlaybackError] 会收到原因。
     */
    var remoteUrlResolver: (suspend (Song) -> RemoteUrl)? = null

    /**
     * 在线随机续播选曲回调。
     *
     * 随机播放（shuffle）开启时，当前歌曲播完后**跳过播放列表**，
     * 由该回调从在线曲库（榜单等）里随机挑一首不在 [excludeIds] 中的歌返回。
     * 返回 null（无在线音源 / 拉取失败）时回退到队列内推进，行为与原来一致。
     *
     * 与 [remoteUrlResolver] 一样用回调注入，播放层不必知道"发现页/音源"这些概念。
     */
    var onlineRandomProvider: (suspend (excludeIds: Set<String>) -> Song?)? = null

    /** 播放相关的可展示错误（取流失败、解码失败）。 */
    var onPlaybackError: ((String) -> Unit)? = null

    /** 取流结果。 */
    sealed interface RemoteUrl {
        data class Success(val url: String) : RemoteUrl
        data class Failure(val reason: String) : RemoteUrl
    }

    /** 懒初始化：必须在主线程创建。 */
    private var player: ExoPlayer? = null
    @Volatile private var replayGainEnabled = false

    override fun setReplayGainEnabled(enabled: Boolean) {
        replayGainEnabled = enabled
        applyReplayGain(_state.value.current)
    }

    private fun replayGainFactor(song: Song?): Float {
        if (!replayGainEnabled || song == null) return 1f
        val db = song.replayGain.trackGainDb ?: song.replayGain.albumGainDb ?: 0f
        // ReplayGain 正值/负值均保持在安全范围，避免标签异常造成静音或过载。
        return 10.0.pow(db / 20.0).toFloat().coerceIn(0.1f, 1f)
    }

    private fun applyReplayGain(song: Song?) {
        val base = _state.value.volume
        onPlayer { it.volume = (base * replayGainFactor(song)).coerceIn(0f, 1f) }
    }
    /** 实验室音效：8-bit 量化。 */
    private val eightBitProcessor = EightBitAudioProcessor()
    /** 实验室音效：80 倍速（PCM 帧复制）。 */
    private val turboProcessor = TurboSpeedAudioProcessor(80)
    /** Expr：10 段图形均衡器。 */
    private val eqProcessor = EqualizerAudioProcessor()
    override fun setEqualizer(enabled: Boolean, gainsDb: FloatArray, preampDb: Float) {
        eqProcessor.setBandGains(gainsDb)
        eqProcessor.setPreamplification(preampDb)
        eqProcessor.setEnabledMode(enabled)
    }

    override fun setEightBitMode(enabled: Boolean) {
        _state.update { it.copy(eightBitMode = enabled) }
        eightBitProcessor.setEnabledMode(enabled)
    }

    override fun setTurboSpeedMode(enabled: Boolean) {
        _state.update { it.copy(turboSpeedMode = enabled) }
        turboProcessor.setEnabledMode(enabled)
    }

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private val _queue = MutableStateFlow<List<Song>>(emptyList())
    override val queue: StateFlow<List<Song>> = _queue.asStateFlow()

    /**
     * 播放页/歌词页 Sheet 进度（拖拽跟手）。
     *
     * 0f = 收起（仅播放栏）→ 1f = 播放页完全展开 → 2f = 歌词页完全展开。
     * 手指拖动时由 UI 实时写入，松手后由动画收敛到 0/1/2；
     * 播放页始终渲染在这条连续进度上，而不是"手势结束后才弹出"。
     */
    private val _sheetProgress = MutableStateFlow(0f)
    override val sheetProgress: StateFlow<Float> = _sheetProgress.asStateFlow()

    override fun setSheetProgress(value: Float) {
        _sheetProgress.value = value.coerceIn(0f, 2f)
    }

    private var shuffleOrder: List<Int> = emptyList()
    private var shuffleCursor: Int = 0
    private var progressJob: Job? = null

    /** 正在进行的取流任务；切歌时取消，避免旧结果覆盖新歌。 */
    /** 搜索页预解析的直链缓存（songId → url）：点击播放时零等待复用。 */
    private val preResolvedUrls = mutableMapOf<String, String>()
    private var resolveJob: Job? = null
    /** 同一首在线歌曲只做一次自动重试，避免临时直链瞬时失效就直接跳歌。 */
    private var retriedSongId: String? = null
    /** 在主线程执行播放器操作；已在主线程则直接跑，避免多余调度。 */
    private fun onPlayer(block: (ExoPlayer) -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block(ensurePlayer())
        } else {
            scope.launch(Dispatchers.Main.immediate) { block(ensurePlayer()) }
        }
    }

    private fun ensurePlayer(): ExoPlayer = player ?: createPlayer().also { player = it }

    private fun createPlayer(): ExoPlayer {
        // 注入实验室音效处理器：覆写 buildAudioSink 把自定义 AudioProcessor
        // 插到链首（官方 chain 保留在后）
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink =
                // media3 1.8+ 已移除带 processors 的 4 参重载，
                // 这里用 Builder 重建 sink，自定义处理器插链首
                DefaultAudioSink.Builder(context)
                    .setAudioProcessors(
                        arrayOf<AudioProcessor>(eqProcessor, eightBitProcessor, turboProcessor),
                    )
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .build()
        }
        return ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true,
            )
            .setHandleAudioBecomingNoisy(false)
            .build()
            .apply {
            addListener(object : Player.Listener {
                /** 系统音频焦点回调：按用户设置决定是否真的暂停。 */
                override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                    if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS &&
                        !pauseOnAudioFocusLoss && playWhenReady == false
                    ) {
                        // 用户关闭了"他源发声暂停"：焦点丢了也继续放
                        onPlayer { p -> p.play() }
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _state.update { it.copy(isPlaying = isPlaying) }
                    if (isPlaying) startProgressTicker() else stopProgressTicker()
                }

                override fun onPlaybackStateChanged(playbackState: Int) {
                    when (playbackState) {
                        Player.STATE_READY -> _state.update {
                            it.copy(durationMs = duration.coerceAtLeast(0L), isBuffering = false)
                        }

                        Player.STATE_BUFFERING -> _state.update { it.copy(isBuffering = true) }
                        Player.STATE_ENDED -> {
                            _state.update { it.copy(isBuffering = false) }
                            onTrackFinished()
                        }
                    }
                }

                /** 单曲解码失败不能让整个应用崩，跳下一首并上报原因。 */
                override fun onPlayerError(error: PlaybackException) {
                    val failed = _state.value.current
                    if (failed?.location is MediaLocation.Remote && retriedSongId != failed.id) {
                        retriedSongId = failed.id
                        // 临时直链可能过期；重新解析一次，失败后再正常进入下一首。
                        resolveJob?.cancel()
                        resolveAndPlay(failed, playWhenReady = true)
                        return
                    }
                    _state.update { it.copy(isPlaying = false, isBuffering = false) }
                    onPlaybackError?.invoke("播放失败：${error.errorCodeName}")
                    advance(forward = true, userTriggered = false)
                }
            })
        }
    }

    override fun setQueue(songs: List<Song>, startIndex: Int, autoPlay: Boolean) {
        retriedSongId = null
        _queue.value = songs
        rebuildShuffleOrder()
        val target = songs.getOrNull(startIndex) ?: songs.firstOrNull()
        if (target == null) {
            _state.value = PlaybackState()
            return
        }
        _state.update { it.copy(current = target, durationMs = target.durationMs, positionMs = 0L) }
        prepare(target, playWhenReady = autoPlay)
    }

    override fun play(song: Song) {
        if (_queue.value.none { it.id == song.id }) {
            _queue.update { it + song }
            rebuildShuffleOrder()
        }
        // 搜索页预解析过直链的在线歌曲：直接复用，跳过取流等待（用户指定播放提速）
        preResolvedUrls.remove(song.id)?.let { url ->
            _state.update { it.copy(current = song, durationMs = song.durationMs, positionMs = 0L) }
            ensureMediaSession()
            playUri(song, url, playWhenReady = true)
            return
        }
        _state.update { it.copy(current = song, durationMs = song.durationMs, positionMs = 0L) }
        ensureMediaSession()
        prepare(song, playWhenReady = true)
    }

    /** 从队列里指定索引开始播放（播放列表面板点击用）。 */
    fun playAt(index: Int) {
        val song = _queue.value.getOrNull(index) ?: return
        play(song)
    }

    override fun togglePlay() {
        if (_state.value.current == null) return
        onPlayer { p -> if (p.isPlaying) p.pause() else p.play() }
    }

    override fun pause() = onPlayer { it.pause() }

    override fun resume() {
        if (_state.value.current == null) return
        onPlayer { it.play() }
    }

    override fun next() = advance(forward = true, userTriggered = true)

    override fun previous() = advance(forward = false, userTriggered = true)

    override fun seekTo(positionMs: Long) {
        val duration = _state.value.durationMs
        val target = positionMs.coerceIn(0L, if (duration > 0) duration else Long.MAX_VALUE)
        _state.update { it.copy(positionMs = target) }
        onPlayer { it.seekTo(target) }
    }

    override fun toggleShuffle() {
        _state.update { it.copy(shuffle = !it.shuffle) }
        rebuildShuffleOrder()
    }

    fun setShuffleMode(mode: ShuffleMode) {
        _state.update { it.copy(shuffleMode = mode) }
        rebuildShuffleOrder()
    }

    override fun cycleRepeatMode() {
        _state.update {
            it.copy(
                repeatMode = when (it.repeatMode) {
                    RepeatMode.Off -> RepeatMode.All
                    RepeatMode.All -> RepeatMode.One
                    RepeatMode.One -> RepeatMode.Off
                }
            )
        }
    }

    override fun setSpeed(speed: Float) {
        val clamped = speed.coerceIn(0.25f, 4f)
        _state.update { it.copy(speed = clamped) }
        onPlayer { it.setPlaybackSpeed(clamped) }
    }

    override fun setVolume(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        _state.update { it.copy(volume = clamped) }
        onPlayer { it.volume = (clamped * replayGainFactor(_state.value.current)).coerceIn(0f, 1f) }
    }

    override fun addToQueue(songs: List<Song>) {
        _queue.update { current -> current + songs.filter { s -> current.none { it.id == s.id } } }
        rebuildShuffleOrder()
    }

    override fun playNext(songs: List<Song>) {
        val list = _queue.value.toMutableList()
        val index = list.indexOfFirst { it.id == _state.value.current?.id }
        list.addAll(if (index < 0) 0 else index + 1, songs.filter { s -> list.none { it.id == s.id } })
        _queue.value = list
        rebuildShuffleOrder()
    }

    override fun removeFromQueue(songId: String) {
        _queue.update { list -> list.filterNot { it.id == songId } }
        rebuildShuffleOrder()
    }

    override fun clearQueue() {
        _queue.value = emptyList()
        _state.value = PlaybackState()
        stopProgressTicker()
        onPlayer { p ->
            p.stop()
            p.clearMediaItems()
        }
    }

    override fun release() {
        stopProgressTicker()
        if (noisyReceiverRegistered) {
            runCatching { context.unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        onPlayer { it.release() }
    }

    // ---- 内部实现 ----

    private fun prepare(song: Song, playWhenReady: Boolean) {
        resolveJob?.cancel()
        when (val loc = song.location) {
            is MediaLocation.Local -> playUri(song, loc.uri, playWhenReady)
            is MediaLocation.WebDav -> playUri(song, loc.remotePath, playWhenReady)
            // 在线源要先换取临时播放地址
            is MediaLocation.Remote -> resolveAndPlay(song, playWhenReady)
        }
    }

    /** 后台预解析直链（搜索页预加载）：成功缓存供 [play] 复用，失败静默。 */
    override fun prefetch(song: Song) {
        if (song.location !is MediaLocation.Remote) return
        if (preResolvedUrls.containsKey(song.id)) return
        val resolver = remoteUrlResolver ?: return
        scope.launch {
            val result = runCatching { resolver(song) }.getOrNull() ?: return@launch
            if (result is RemoteUrl.Success) {
                preResolvedUrls[song.id] = result.url
                // 简单 FIFO 上限，防止长会话内存增长
                if (preResolvedUrls.size > 12) {
                    preResolvedUrls.remove(preResolvedUrls.keys.first())
                }
            }
        }
    }

    /** 在线歌曲：异步取流后再交给 ExoPlayer。 */
    private fun resolveAndPlay(song: Song, playWhenReady: Boolean) {
        val resolver = remoteUrlResolver
        if (resolver == null) {
            onPlaybackError?.invoke("未配置在线取流能力")
            return
        }
        // 取消上一次未完成的取流，并立即静默播放器：
        // 否则取流期间旧歌继续出声，取流失败时界面显示 A 却一直在放 B
        resolveJob?.cancel()
        onPlayer { p ->
            p.stop()
            p.clearMediaItems()
        }
        val generation = ++resolveGeneration
        _state.update { it.copy(isBuffering = true) }
        resolveJob = scope.launch {
            val result = runCatching { resolver(song) }.getOrElse { error ->
                RemoteUrl.Failure(error.message ?: "取流失败")
            }
            // 期间用户已经切歌，过期结果直接丢弃
            if (generation != resolveGeneration || _state.value.current?.id != song.id) return@launch
            _state.update { it.copy(isBuffering = false) }
            when (result) {
                is RemoteUrl.Success -> playUri(song, result.url, playWhenReady)
                is RemoteUrl.Failure -> {
                    _state.update { it.copy(isPlaying = false) }
                    onPlaybackError?.invoke("「${song.title}」取流失败：${result.reason}")
                }
            }
        }
    }

    /** 取流代际计数：每次切歌 +1，过期回调据此丢弃。 */
    private var resolveGeneration = 0

    /**
     * 重新解析当前在线歌曲（音质变化后调用）。
     *
     * 保持当前进度：记住位置 → 重新取流 → 恢复播放状态与进度。
     * 本地歌曲或没有当前歌曲时是空操作。
     */
    fun reloadCurrent() {
        val song = _state.value.current ?: return
        if (song.location !is MediaLocation.Remote) return
        val resumePosition = _state.value.positionMs
        val wasPlaying = _state.value.isPlaying
        resolveJob?.cancel()
        onPlayer { p ->
            p.stop()
            p.clearMediaItems()
        }
        val generation = ++resolveGeneration
        _state.update { it.copy(isBuffering = true, positionMs = resumePosition) }
        resolveJob = scope.launch {
            val resolver = remoteUrlResolver
            val result = if (resolver == null) {
                RemoteUrl.Failure("未配置在线取流能力")
            } else {
                runCatching { resolver(song) }.getOrElse { error ->
                    RemoteUrl.Failure(error.message ?: "取流失败")
                }
            }
            if (generation != resolveGeneration || _state.value.current?.id != song.id) return@launch
            _state.update { it.copy(isBuffering = false) }
            when (result) {
                is RemoteUrl.Success -> playUri(song, result.url, wasPlaying, startAtMs = resumePosition)
                is RemoteUrl.Failure -> {
                    _state.update { it.copy(isPlaying = false) }
                    onPlaybackError?.invoke("「${song.title}」取流失败：${result.reason}")
                }
            }
        }
    }

    private fun playUri(song: Song, uri: String, playWhenReady: Boolean, startAtMs: Long = 0L) {
        // 所有播放路径（setQueue / 上一首 / 下一首 / 自动切歌）都经过这里；
        // 以前只有 play(song) 会建会话，从列表播放时系统通知根本没有会话
        ensureMediaSession()
        val item = MediaItem.Builder()
            .setUri(Uri.parse(uri))
            .setMediaId(song.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title)
                    .setArtist(song.artistName)
                    .setAlbumTitle(song.albumTitle)
                    // 时长兜底：部分流媒体拿不到时长时，系统控件仍能显示并允许拖动进度条
                    .apply { if (song.durationMs > 0L) setDurationMs(song.durationMs) }
                    .apply { song.coverUri?.let { setArtworkUri(Uri.parse(it)) } }
                    .build()
            )
            .build()
        onPlayer { p ->
            p.setMediaItem(item, startAtMs)
            p.prepare()
            p.playWhenReady = playWhenReady
            p.volume = (_state.value.volume * replayGainFactor(song)).coerceIn(0f, 1f)
        }
    }

    private fun advance(forward: Boolean, userTriggered: Boolean) {
        val list = _queue.value
        if (list.isEmpty()) return

        if (!userTriggered && _state.value.repeatMode == RepeatMode.One) {
            seekTo(0L)
            onPlayer { it.play() }
            return
        }

        // 在线优先：队列由本地歌曲与在线歌曲混合时（例如搜索后点播了在线歌曲 F），
        // 下一首只从在线歌曲中选——用户点播在线歌曲的意图是"接着听在线内容"，
        // 不应被本地列表 ABCDE 截断。纯本地或纯在线队列行为不变。
        val currentId = _state.value.current?.id
        val currentIndex = list.indexOfFirst { it.id == currentId }.coerceAtLeast(0)
        val onlineIds = list.withIndex()
            .filter { it.value.location is MediaLocation.Remote }
            .map { it.index }
            .toSet()
        val targetIndex = when {
            _state.value.shuffle -> nextShuffleIndex(list.size, currentIndex, forward)
            // 在线优先：当前是在线歌，且队列里还有其他在线歌曲 → 只在在线歌曲间推进
            currentId?.let { id -> list.getOrNull(currentIndex)?.location is MediaLocation.Remote } == true &&
                onlineIds.size > 1 -> {
                val sortedOnline = onlineIds.sorted()
                val pos = sortedOnline.indexOfFirst { list[it].id == currentId }
                val nextPos = if (forward) {
                    (pos + 1).mod(sortedOnline.size)
                } else {
                    (pos - 1 + sortedOnline.size).mod(sortedOnline.size)
                }
                sortedOnline[nextPos]
            }
            forward -> (currentIndex + 1) % list.size
            else -> (currentIndex - 1 + list.size) % list.size
        }
        val song = list.getOrNull(targetIndex) ?: return
        _state.update { it.copy(current = song, durationMs = song.durationMs, positionMs = 0L) }
        prepare(song, playWhenReady = true)
    }

    private fun nextShuffleIndex(size: Int, currentIndex: Int, forward: Boolean): Int {
        if (size <= 1) return 0
        return when (_state.value.shuffleMode) {
            // 真随机：每次独立掷骰，允许重复
            ShuffleMode.True -> Random.nextInt(size)
            // 伪随机：走预洗牌序列，一轮不重复
            ShuffleMode.Pseudo -> {
                if (shuffleOrder.size != size) rebuildShuffleOrder()
                if (shuffleOrder.isEmpty()) return currentIndex
                shuffleCursor = if (forward) {
                    (shuffleCursor + 1) % shuffleOrder.size
                } else {
                    (shuffleCursor - 1 + shuffleOrder.size) % shuffleOrder.size
                }
                if (shuffleCursor == 0 && forward) rebuildShuffleOrder()
                shuffleOrder.getOrElse(shuffleCursor) { currentIndex }
            }
        }
    }

    private fun rebuildShuffleOrder() {
        val size = _queue.value.size
        shuffleOrder = if (size == 0) emptyList() else (0 until size).shuffled()
        shuffleCursor = 0
    }

    private fun onTrackFinished() {
        when (_state.value.repeatMode) {
            RepeatMode.One -> {
                seekTo(0L)
                onPlayer { it.play() }
            }

            RepeatMode.All -> advanceOrOnlineRandom()

            RepeatMode.Off -> {
                val list = _queue.value
                val isLast = list.lastOrNull()?.id == _state.value.current?.id
                if (isLast && !_state.value.shuffle) {
                    _state.update { it.copy(isPlaying = false, positionMs = it.durationMs) }
                    stopProgressTicker()
                } else {
                    advanceOrOnlineRandom()
                }
            }
        }
    }

    /**
     * 自动续播：随机播放开启时**跳过播放列表**，改从在线曲库随机取一首。
     *
     * 用户诉求："歌曲随机播放只针对播放列表里的歌曲，无法针对在线随机播放"，
     * 期望播完后从在线歌曲里再选一首接着放。
     * 选中的在线歌曲**不写入播放列表**，避免列表被无限撑大；
     * 取不到（无在线音源 / 榜单拉取失败）时回退到队列内推进，行为与原来一致。
     */
    private fun advanceOrOnlineRandom() {
        val provider = onlineRandomProvider
        if (!_state.value.shuffle || provider == null) {
            advance(forward = true, userTriggered = false)
            return
        }
        // 取消上一次未完成的取流，避免旧结果覆盖新歌
        resolveJob?.cancel()
        val generation = ++resolveGeneration
        val exclude = buildSet {
            addAll(_queue.value.map { it.id })
            _state.value.current?.id?.let { add(it) }
        }
        _state.update { it.copy(isBuffering = true) }
        resolveJob = scope.launch {
            val picked = runCatching { provider(exclude) }.getOrNull()
            // 期间用户已手动切歌：过期结果直接丢弃
            if (generation != resolveGeneration) return@launch
            if (picked == null) {
                _state.update { it.copy(isBuffering = false) }
                // 同上：先清空，避免 advance → prepare 取消掉当前这个选曲协程
                resolveJob = null
                advance(forward = true, userTriggered = false)
                return@launch
            }
            retriedSongId = null
            // 先清空 resolveJob：prepare → resolveAndPlay 会 cancel 旧的取流任务，
            // 这里不能让"选曲任务"取消掉自己。
            resolveJob = null
            _state.update { it.copy(current = picked, durationMs = picked.durationMs, positionMs = 0L) }
            prepare(picked, playWhenReady = true)
        }
    }

    private fun startProgressTicker() {
        stopProgressTicker()
        progressJob = scope.launch(Dispatchers.Main.immediate) {
            while (isActive) {
                val p = player
                if (p != null) {
                    _state.update {
                        it.copy(
                            positionMs = p.currentPosition.coerceAtLeast(0L),
                            durationMs = p.duration.takeIf { d -> d > 0 } ?: it.durationMs,
                        )
                    }
                }
                delay(progressIntervalMs)
            }
        }
    }

    private fun stopProgressTicker() {
        progressJob?.cancel()
        progressJob = null
    }
}