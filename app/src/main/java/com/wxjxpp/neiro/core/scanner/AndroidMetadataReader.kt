package com.wxjxpp.neiro.core.scanner

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import com.wxjxpp.neiro.core.model.Album
import com.wxjxpp.neiro.core.model.Artist
import com.wxjxpp.neiro.core.model.MediaLocation
import com.wxjxpp.neiro.core.model.Song
import java.io.File

/**
 * Android 内置元数据读取器。
 *
 * MediaMetadataRetriever 能读取常见音频标签、封面、时长和部分技术参数。
 * ReplayGain 由 ReplayGainReader 从 FLAC/Vorbis/ID3 常见文本标签补齐；内嵌歌词由歌词读取器处理。
 *
 * 封面单独处理：系统读取器只返回一张内嵌图，文件里同时有"专辑封面"和"歌手图"时
 * 可能把歌手图当封面（MediaStore 的 albumart 缓存同样会踩这个坑）。
 * 这里用 [EmbeddedPictures] 按图片类型解析，专辑封面只取封面类图片。
 */
class AndroidMetadataReader(
    private val replayGainReader: ReplayGainReader? = null,
    private val context: Context? = null,
) : MetadataReader {

    override suspend fun readMetadata(song: Song): Song {
        val local = song.location as? MediaLocation.Local ?: return song
        val retriever = MediaMetadataRetriever()
        return runCatching {
            val uri = Uri.parse(local.uri)
            if (uri.scheme == "content" && context != null) {
                retriever.setDataSource(context, uri)
            } else {
                retriever.setDataSource(local.uri)
            }
            val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                ?: song.title
            val artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                ?: song.artistName
            val album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM)
                ?: song.albumTitle
            val duration = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                ?.toLongOrNull()
                ?: song.durationMs
            val bitrate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)
                ?.toIntOrNull()?.div(1000)
            val sampleRate = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)
                ?.toIntOrNull()
            val replayGain = replayGainReader?.read(local.uri) ?: song.replayGain
            val mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)

            // 内嵌图片按类型解析：封面归专辑，歌手图归歌手。
            val pictures = EmbeddedPictures.read(context, local.uri, local.filePath)
            val coverUri = when {
                EmbeddedPictures.albumCover(pictures) != null ->
                    cachePicture(song.id, "cover", EmbeddedPictures.albumCover(pictures)!!)
                        ?: song.coverUri
                // 文件里有内嵌图但没有封面类图片（只有歌手图等）：宁可不要封面，也不用歌手图冒充
                pictures.isNotEmpty() -> null
                // 文件完全没有内嵌图：保留 MediaStore 的 albumart（可能来自同专辑其他歌曲）
                else -> song.coverUri
            }
            val artistCoverUri = EmbeddedPictures.artistPicture(pictures)
                ?.let { cachePicture(song.id, "artist", it) }

            song.copy(
                title = title,
                artists = listOf(Artist("artist:$artist", artist, coverUri = artistCoverUri)),
                album = Album("album:$album", album, artist, coverUri = coverUri),
                durationMs = duration,
                coverUri = coverUri,
                format = song.format.copy(
                    mimeType = mime ?: song.format.mimeType,
                    bitrateKbps = bitrate ?: song.format.bitrateKbps,
                    sampleRateHz = sampleRate ?: song.format.sampleRateHz,
                ),
                replayGain = replayGain,
                metadataComplete = true,
            )
        }.getOrElse { song }.also { retriever.release() }
    }

    override suspend fun readArtwork(song: Song): ByteArray? {
        val local = song.location as? MediaLocation.Local ?: return null
        val pictures = EmbeddedPictures.read(context, local.uri, local.filePath)
        return EmbeddedPictures.albumCover(pictures)?.data
    }

    /** 把内嵌图落到缓存目录，返回 file:// 地址（Coil / Media3 都能直接加载）。 */
    private fun cachePicture(songId: String, kind: String, picture: EmbeddedPicture): String? {
        val ctx = context ?: return null
        return runCatching {
            val dir = File(ctx.cacheDir, "covers").apply { mkdirs() }
            val extension = when {
                picture.mimeType.contains("png", ignoreCase = true) -> "png"
                picture.mimeType.contains("jpeg", ignoreCase = true) ||
                    picture.mimeType.contains("jpg", ignoreCase = true) -> "jpg"
                else -> "img"
            }
            val safeId = songId.replace(Regex("[^A-Za-z0-9_.-]"), "_")
            val file = File(dir, "${safeId}_$kind.$extension")
            if (!file.exists() || file.length() != picture.data.size.toLong()) {
                file.writeBytes(picture.data)
            }
            Uri.fromFile(file).toString()
        }.getOrNull()
    }
}
