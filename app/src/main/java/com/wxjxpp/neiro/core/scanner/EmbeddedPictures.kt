package com.wxjxpp.neiro.core.scanner

import android.content.Context
import android.net.Uri
import java.io.File
import java.io.InputStream

/**
 * 音频文件内嵌图片。
 *
 * [type] 是 FLAC / ID3v2 统一的图片类型编号：
 * 3 = 封面（正面）、4 = 封面（背面）、8 = 歌手/表演者、7 = 主唱、10 = 乐队……
 *
 * 同一首歌里可能同时存在"专辑封面"和"歌手图"（实测 FLAC 就有），
 * 而系统读取器（MediaMetadataRetriever.embeddedPicture）只返回其中一张，
 * MediaStore 的 albumart 缓存也可能把歌手图当封面。这里按类型自己解析，
 * 保证专辑封面永远取封面类图片，歌手图只用于歌手头像。
 */
class EmbeddedPicture(
    val type: Int,
    val mimeType: String,
    val data: ByteArray,
)

object EmbeddedPictures {

    /** 封面类图片的优先级：正面 > 背面 > 插画 > 其他；人物类永远不做专辑封面。 */
    private val COVER_PRIORITY = intArrayOf(3, 4, 18, 17, 0, 6, 5, 16, 2, 1)

    /** 人物类图片（歌手 / 主唱 / 乐队 / 指挥 / 作曲 / 标志）。 */
    private val ARTIST_TYPES = intArrayOf(8, 7, 10, 9, 19, 20)

    private const val MAX_PICTURES = 8
    private const val MAX_PICTURE_BYTES = 24 * 1024 * 1024

    /**
     * 读取文件里的全部内嵌图片。
     *
     * 只解析文件头部的元数据块（FLAC metadata block / ID3v2 tag），不读音频数据。
     * 解析失败或格式不支持时返回空列表，调用方应回退到原有逻辑。
     */
    fun read(context: Context?, uri: String, filePath: String? = null): List<EmbeddedPicture> {
        val stream = openStream(context, uri, filePath) ?: return emptyList()
        return stream.use { input ->
            runCatching { parse(input) }.getOrDefault(emptyList())
        }
    }

    /** 专辑封面：按 [COVER_PRIORITY] 取第一张；只有人物类图片时返回 null（不当封面）。 */
    fun albumCover(pictures: List<EmbeddedPicture>): EmbeddedPicture? {
        for (type in COVER_PRIORITY) {
            val hit = pictures.firstOrNull { it.type == type }
            if (hit != null) return hit
        }
        return null
    }

    /** 歌手图：按 [ARTIST_TYPES] 取第一张。 */
    fun artistPicture(pictures: List<EmbeddedPicture>): EmbeddedPicture? {
        for (type in ARTIST_TYPES) {
            val hit = pictures.firstOrNull { it.type == type }
            if (hit != null) return hit
        }
        return null
    }

    // ------------------------------------------------------------------
    // 读取入口
    // ------------------------------------------------------------------

    private fun openStream(context: Context?, uri: String, filePath: String?): InputStream? = runCatching {
        if (!filePath.isNullOrBlank()) {
            val file = File(filePath)
            if (file.canRead()) return@runCatching file.inputStream().buffered()
        }
        val parsed = Uri.parse(uri)
        when (parsed.scheme) {
            "content" -> if (context != null) {
                context.contentResolver.openInputStream(parsed)?.buffered()
            } else {
                null
            }
            "file" -> parsed.path?.let { File(it).inputStream().buffered() }
            else -> null
        }
    }.getOrNull()

    private fun parse(input: InputStream): List<EmbeddedPicture> {
        val magic = ByteArray(4)
        if (!readFully(input, magic, 4)) return emptyList()
        return when {
            isFlac(magic) -> parseFlac(input)
            isId3(magic) -> parseId3(input, magic)
            else -> emptyList()
        }
    }

    private fun isFlac(magic: ByteArray): Boolean =
        magic[0] == 'f'.code.toByte() && magic[1] == 'L'.code.toByte() &&
            magic[2] == 'a'.code.toByte() && magic[3] == 'C'.code.toByte()

    private fun isId3(magic: ByteArray): Boolean =
        magic[0] == 'I'.code.toByte() && magic[1] == 'D'.code.toByte() && magic[2] == '3'.code.toByte()

    // ------------------------------------------------------------------
    // FLAC：fLaC + 若干 metadata block，type 6 = PICTURE
    // ------------------------------------------------------------------

    private fun parseFlac(input: InputStream): List<EmbeddedPicture> {
        val out = ArrayList<EmbeddedPicture>()
        while (out.size < MAX_PICTURES) {
            val header = input.read()
            if (header < 0) break
            val isLast = (header and 0x80) != 0
            val blockType = header and 0x7F
            val length = readInt24(input)
            if (length < 0) break
            if (blockType == 6) {
                val picture = parseFlacPicture(input)
                if (picture != null) out += picture
            } else if (!skipFully(input, length.toLong())) {
                break
            }
            if (isLast) break
        }
        return out
    }

    private fun parseFlacPicture(input: InputStream): EmbeddedPicture? {
        val type = readInt32(input)
        if (type < 0) return null
        val mimeLength = readInt32(input)
        if (mimeLength < 0 || mimeLength > 256) return null
        val mime = readAscii(input, mimeLength) ?: return null
        val descriptionLength = readInt32(input)
        if (descriptionLength < 0 || descriptionLength > 8192) return null
        if (!skipFully(input, descriptionLength.toLong())) return null
        // width / height / depth / colors：各 4 字节，用不到
        if (!skipFully(input, 16L)) return null
        val dataLength = readInt32(input)
        if (dataLength <= 0 || dataLength > MAX_PICTURE_BYTES) return null
        val data = readBytes(input, dataLength) ?: return null
        return EmbeddedPicture(type, mime, data)
    }

    // ------------------------------------------------------------------
    // ID3v2（MP3 等）：APIC（2.3/2.4）/ PIC（2.2）
    // ------------------------------------------------------------------

    private fun parseId3(input: InputStream, magic: ByteArray): List<EmbeddedPicture> {
        val majorVersion = magic[3].toInt()
        val flags = input.read()
        if (flags < 0) return emptyList()
        val size = readSyncSafeInt(input)
        if (size <= 0 || size > MAX_PICTURE_BYTES) return emptyList()
        val tag = readBytes(input, size) ?: return emptyList()
        return parseId3Frames(tag, majorVersion)
    }

    private fun parseId3Frames(tag: ByteArray, majorVersion: Int): List<EmbeddedPicture> {
        val out = ArrayList<EmbeddedPicture>()
        var offset = 0
        while (out.size < MAX_PICTURES) {
            if (majorVersion == 2) {
                if (offset + 6 > tag.size) break
                val id = String(tag, offset, 3, Charsets.ISO_8859_1)
                if (id[0] == '\u0000') break
                val size = ((tag[offset + 3].toInt() and 0xFF) shl 16) or
                    ((tag[offset + 4].toInt() and 0xFF) shl 8) or
                    (tag[offset + 5].toInt() and 0xFF)
                val bodyStart = offset + 6
                if (size <= 0 || bodyStart + size > tag.size) break
                if (id == "PIC") {
                    parseId3Picture(tag, bodyStart, size, isV22 = true)?.let { out += it }
                }
                offset = bodyStart + size
            } else {
                if (offset + 10 > tag.size) break
                val id = String(tag, offset, 4, Charsets.ISO_8859_1)
                if (id[0] == '\u0000') break
                val size = if (majorVersion >= 4) {
                    readSyncSafeInt(tag, offset + 4)
                } else {
                    readInt32(tag, offset + 4)
                }
                val bodyStart = offset + 10
                if (size <= 0 || bodyStart + size > tag.size) break
                if (id == "APIC") {
                    parseId3Picture(tag, bodyStart, size, isV22 = false)?.let { out += it }
                }
                offset = bodyStart + size
            }
        }
        return out
    }

    /** APIC / PIC 帧体：encoding | mime/格式 | 图片类型 | 描述 | 图片数据。 */
    private fun parseId3Picture(tag: ByteArray, start: Int, size: Int, isV22: Boolean): EmbeddedPicture? {
        val end = start + size
        var cursor = start
        if (cursor >= end) return null
        val encoding = tag[cursor++].toInt() and 0xFF

        val mime: String
        if (isV22) {
            // PIC：3 字符图片格式（JPG / PNG）
            if (cursor + 3 > end) return null
            val format = String(tag, cursor, 3, Charsets.ISO_8859_1)
            cursor += 3
            mime = when (format.uppercase()) {
                "PNG" -> "image/png"
                else -> "image/jpeg"
            }
        } else {
            val mimeEnd = indexOfZero(tag, cursor, end)
            if (mimeEnd < 0) return null
            mime = String(tag, cursor, mimeEnd - cursor, Charsets.ISO_8859_1)
            cursor = mimeEnd + 1
        }

        if (cursor >= end) return null
        val type = tag[cursor++].toInt() and 0xFF

        // 描述：按编码找终止符（UTF-16 是双字节终止）
        val wide = encoding == 1 || encoding == 2
        val descriptionEnd = if (wide) indexOfDoubleZero(tag, cursor, end) else indexOfZero(tag, cursor, end)
        if (descriptionEnd < 0) return null
        cursor = if (wide) descriptionEnd + 2 else descriptionEnd + 1
        if (cursor >= end) return null

        val data = tag.copyOfRange(cursor, end)
        if (data.isEmpty() || data.size > MAX_PICTURE_BYTES) return null
        return EmbeddedPicture(type, mime, data)
    }

    // ------------------------------------------------------------------
    // 字节读取小工具
    // ------------------------------------------------------------------

    private fun readFully(input: InputStream, buffer: ByteArray, length: Int): Boolean {
        var read = 0
        while (read < length) {
            val n = input.read(buffer, read, length - read)
            if (n < 0) return false
            read += n
        }
        return true
    }

    private fun readBytes(input: InputStream, length: Int): ByteArray? {
        if (length <= 0) return null
        val buffer = ByteArray(length)
        return if (readFully(input, buffer, length)) buffer else null
    }

    private fun readAscii(input: InputStream, length: Int): String? {
        val bytes = readBytes(input, length) ?: return null
        return String(bytes, Charsets.ISO_8859_1)
    }

    private fun skipFully(input: InputStream, length: Long): Boolean {
        var remaining = length
        val scratch = ByteArray(8 * 1024)
        while (remaining > 0) {
            val want = minOf(remaining, scratch.size.toLong()).toInt()
            val n = input.read(scratch, 0, want)
            if (n < 0) return false
            remaining -= n
        }
        return true
    }

    private fun readInt24(input: InputStream): Int {
        val b0 = input.read()
        val b1 = input.read()
        val b2 = input.read()
        if (b0 < 0 || b1 < 0 || b2 < 0) return -1
        return (b0 shl 16) or (b1 shl 8) or b2
    }

    private fun readInt32(input: InputStream): Int {
        val b0 = input.read()
        val b1 = input.read()
        val b2 = input.read()
        val b3 = input.read()
        if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) return -1
        return (b0 shl 24) or (b1 shl 16) or (b2 shl 8) or b3
    }

    private fun readSyncSafeInt(input: InputStream): Int {
        val b0 = input.read()
        val b1 = input.read()
        val b2 = input.read()
        val b3 = input.read()
        if (b0 < 0 || b1 < 0 || b2 < 0 || b3 < 0) return -1
        return ((b0 and 0x7F) shl 21) or ((b1 and 0x7F) shl 14) or ((b2 and 0x7F) shl 7) or (b3 and 0x7F)
    }

    private fun readSyncSafeInt(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)

    private fun readInt32(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)

    private fun indexOfZero(bytes: ByteArray, from: Int, end: Int): Int {
        var i = from
        while (i < end) {
            if (bytes[i].toInt() == 0) return i
            i++
        }
        return -1
    }

    /** UTF-16 描述的终止符：双零，且必须落在双字节边界上。 */
    private fun indexOfDoubleZero(bytes: ByteArray, from: Int, end: Int): Int {
        var i = from
        while (i + 1 < end) {
            if (bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0) return i
            i += 2
        }
        return -1
    }
}
