package com.wxjxpp.neiro.core.player

import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import java.util.concurrent.CopyOnWriteArraySet

/**
 * 提供给 MediaSession（通知栏 / 控制中心 / 锁屏 / 耳机）的“对外播放器”。
 *
 * ## 为什么需要它
 *
 * 本应用的队列由 [Media3PlayerController] 自己维护，ExoPlayer 里始终只有**一首** MediaItem。
 * 系统媒体通知的按钮完全由会话里 Player 的可用命令决定：
 * - ExoPlayer 没有“下一首”（时间线里只有一项）→ 通知里没有下一首按钮；
 * - “上一首”对单曲 ExoPlayer 来说只是“回到开头”，并不会切到队列里的上一首。
 *
 * 这里把上一首 / 下一首相关命令声明为始终可用，并转交给应用自己的队列逻辑；
 * 其它命令（播放 / 暂停 / 拖动进度 …）原样透传给 ExoPlayer。
 *
 * ## 歌词
 *
 * 系统媒体控件没有标准的“歌词”字段，业界通行做法是把当前歌词行放进元数据的歌手栏。
 * [setLyricLine] 设置后，[getMediaMetadata] 会把歌手栏替换为该行歌词（原歌手挪到 albumArtist），
 * 并主动通知会话刷新。传 null 即还原。
 *
 * 所有方法都在会话的应用线程（主线程）上调用。
 */
@UnstableApi
class NotificationSessionPlayer(
    player: Player,
    private val onNext: () -> Unit,
    private val onPrevious: () -> Unit,
) : ForwardingPlayer(player) {

    private var lyricLine: String? = null
    private val trackedListeners = CopyOnWriteArraySet<Player.Listener>()

    // ---- 命令：始终声明上/下一首可用 ----

    override fun getAvailableCommands(): Player.Commands =
        super.getAvailableCommands().buildUpon()
            .addAll(
                Player.COMMAND_SEEK_TO_NEXT,
                Player.COMMAND_SEEK_TO_NEXT_MEDIA_ITEM,
                Player.COMMAND_SEEK_TO_PREVIOUS,
                Player.COMMAND_SEEK_TO_PREVIOUS_MEDIA_ITEM,
            )
            .build()

    override fun isCommandAvailable(command: Int): Boolean = availableCommands.contains(command)

    override fun hasNextMediaItem(): Boolean = true

    override fun hasPreviousMediaItem(): Boolean = true

    // ---- 上/下一首：交给应用自己的队列 ----

    override fun seekToNext() = onNext()

    override fun seekToNextMediaItem() = onNext()

    override fun seekToPrevious() = onPrevious()

    override fun seekToPreviousMediaItem() = onPrevious()

    // ---- 歌词 ----

    override fun addListener(listener: Player.Listener) {
        trackedListeners += listener
        super.addListener(listener)
    }

    override fun removeListener(listener: Player.Listener) {
        trackedListeners -= listener
        super.removeListener(listener)
    }

    override fun getMediaMetadata(): MediaMetadata = withLyric(super.getMediaMetadata())

    /** 设置当前歌词行（null / 空白 = 不显示歌词，歌手栏恢复为歌手）。行没变化时不重复刷新。 */
    fun setLyricLine(line: String?) {
        val normalized = line?.trim()?.takeIf { it.isNotEmpty() }
        if (normalized == lyricLine) return
        lyricLine = normalized
        val metadata = mediaMetadata
        trackedListeners.forEach { it.onMediaMetadataChanged(metadata) }
    }

    private fun withLyric(base: MediaMetadata): MediaMetadata {
        val line = lyricLine ?: return base
        return base.buildUpon()
            .setArtist(line)
            .setSubtitle(line)
            .setAlbumArtist(base.artist ?: base.albumArtist)
            .build()
    }
}
