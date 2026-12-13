/*
 * Sudoic (2026) | Modified work by MuwMix
 * ArchiveTune (2026) | Original work by © Rukamori
 * GPL-3.0 License | Contributors: see git history
 */

package moe.rukamori.archivetune.download

import android.content.ContentValues
import android.content.Context
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.media3.datasource.DataSourceInputStream
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.GetAudio
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.Parse
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import moe.rukamori.archivetune.constants.SudoicDownloadFormat
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

internal object SudoicAudioExporter {

    private data class ExportTarget(
        val fileName: String,
        val mimeType: String,
        val usedFormat: SudoicDownloadFormat,
        val passthroughRaw: Boolean = false,
    )

    private enum class DetectedSourceFormat(
        val ext: String,
        val mime: String,
        val isLossless: Boolean,
    ) {
        FLAC("flac", "audio/flac", true),
        WAV("wav", "audio/x-wav", true),
        OPUS("opus", "audio/ogg", false),
        MP3("mp3", "audio/mpeg", false),
        M4A("m4a", "audio/mp4", false),
    }

    fun exportFromCache(
        context: Context,
        downloadCache: Cache,
        mediaId: String,
        title: String,
        artist: String,
        album: String,
        desiredFormat: SudoicDownloadFormat,
        preventFakeLossless: Boolean = true,
    ): String? {
        val safeTitle = sanitizeFileName(title.ifBlank { mediaId })
        val safeArtist = sanitizeFileName(artist.ifBlank { "Unknown Artist" })
        val safeAlbum = sanitizeFileName(album.ifBlank { "Singles" })
        val relPath = "${Environment.DIRECTORY_MUSIC}/Sudoic/$safeArtist/$safeAlbum"

        val workDir = File(context.cacheDir, "sudoic_export_work").apply { mkdirs() }
        val rawTemp = File.createTempFile("raw_", ".bin", workDir)
        var encodedTemp: File? = null

        try {
            val candidateKeys =
                listOf(
                    mediaId,
                    "stream_v2_FLAC_$mediaId",
                    "stream_v2_YT_MUSIC_$mediaId",
                )
            val cacheKey =
                candidateKeys.firstOrNull { key ->
                    runCatching { downloadCache.getCachedSpans(key).isNotEmpty() }.getOrDefault(false)
                } ?: mediaId

            val readDataSource = CacheDataSource.Factory()
                .setCache(downloadCache)
                .setUpstreamDataSourceFactory(null)
                .createDataSource()
            val spec = DataSpec.Builder().setUri(mediaId.toUri()).setKey(cacheKey).build()

            rawTemp.outputStream().use { out ->
                DataSourceInputStream(readDataSource, spec).use { input ->
                    val buf = ByteArray(65_536)
                    while (true) {
                        val n = input.read(buf)
                        if (n == -1) break
                        out.write(buf, 0, n)
                    }
                    out.flush()
                }
            }
            if (!rawTemp.exists() || rawTemp.length() <= 0L) return null

            val target = resolveExportTarget(
                rawFile = rawTemp,
                safeTitle = safeTitle,
                desiredFormat = desiredFormat,
                preventFakeLossless = preventFakeLossless,
            )

            val sourceFile: File =
                if (target.passthroughRaw) {
                    rawTemp
                } else {
                    when (target.usedFormat) {
                        SudoicDownloadFormat.ORIGINAL, SudoicDownloadFormat.M4A -> rawTemp
                        SudoicDownloadFormat.WAV -> {
                            val outWav = File.createTempFile("out_", ".wav", workDir)
                            encodeWav(rawTemp, outWav)
                            encodedTemp = outWav
                            outWav
                        }
                        SudoicDownloadFormat.FLAC -> {
                            val outFlac = File.createTempFile("out_", ".flac", workDir)
                            encodeFlac(rawTemp, outFlac, title, artist, album)
                            encodedTemp = outFlac
                            outFlac
                        }
                        SudoicDownloadFormat.MP3 -> {
                            val outMp3 = File.createTempFile("out_", ".mp3", workDir)
                            encodeMp3(rawTemp, outMp3, bitrateKbps = 256, title = title, artist = artist, album = album)
                            encodedTemp = outMp3
                            outMp3
                        }
                    }
                }

            val resolver = context.contentResolver
            val existing = resolver.query(
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Audio.Media._ID),
                "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.ARTIST}=?",
                arrayOf(target.fileName, artist),
                null,
            )
            if (existing?.use { it.count > 0 } == true) {
                return target.fileName
            }

            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, target.fileName)
                put(MediaStore.MediaColumns.MIME_TYPE, target.mimeType)
                put(MediaStore.Audio.Media.TITLE, title)
                put(MediaStore.Audio.Media.ARTIST, artist)
                put(MediaStore.Audio.Media.ALBUM, album)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
            }

            val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values) ?: return null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    sourceFile.inputStream().use { input ->
                        val buf = ByteArray(65_536)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            out.write(buf, 0, n)
                        }
                        out.flush()
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    resolver.update(
                        uri,
                        ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                        null,
                        null,
                    )
                }
                return target.fileName
            } catch (t: Throwable) {
                resolver.delete(uri, null, null)
                throw t
            }
        } finally {
            rawTemp.delete()
            encodedTemp?.delete()
        }
    }

    private fun detectSourceFormat(rawFile: File): DetectedSourceFormat {
        val header = ByteArray(12)
        val read = runCatching { rawFile.inputStream().use { it.read(header) } }.getOrDefault(0)
        if (read >= 4) {
            if (header[0] == 'f'.code.toByte() && header[1] == 'L'.code.toByte() &&
                header[2] == 'a'.code.toByte() && header[3] == 'C'.code.toByte()
            ) {
                return DetectedSourceFormat.FLAC
            }
            if (header[0] == 'R'.code.toByte() && header[1] == 'I'.code.toByte() &&
                header[2] == 'F'.code.toByte() && header[3] == 'F'.code.toByte()
            ) {
                return DetectedSourceFormat.WAV
            }
            if (header[0] == 'O'.code.toByte() && header[1] == 'g'.code.toByte() &&
                header[2] == 'g'.code.toByte() && header[3] == 'S'.code.toByte()
            ) {
                return DetectedSourceFormat.OPUS
            }
            if ((header[0] == 'I'.code.toByte() && header[1] == 'D'.code.toByte() && header[2] == '3'.code.toByte()) ||
                ((header[0].toInt() and 0xFF) == 0xFF && (header[1].toInt() and 0xE0) == 0xE0)
            ) {
                return DetectedSourceFormat.MP3
            }
            if (read >= 8 && header[4] == 'f'.code.toByte() && header[5] == 't'.code.toByte() &&
                header[6] == 'y'.code.toByte() && header[7] == 'p'.code.toByte()
            ) {
                return DetectedSourceFormat.M4A
            }
        }
        val mime = detectMimeFromExtractor(rawFile).orEmpty().lowercase()
        return when {
            mime.contains("flac") -> DetectedSourceFormat.FLAC
            mime.contains("wav") || mime.contains("raw") -> DetectedSourceFormat.WAV
            mime.contains("opus") || mime.contains("ogg") || mime.contains("vorbis") -> DetectedSourceFormat.OPUS
            mime.contains("mpeg") || mime.contains("mp3") -> DetectedSourceFormat.MP3
            else -> DetectedSourceFormat.M4A
        }
    }

    private fun resolveExportTarget(
        rawFile: File,
        safeTitle: String,
        desiredFormat: SudoicDownloadFormat,
        preventFakeLossless: Boolean,
    ): ExportTarget {
        val source = detectSourceFormat(rawFile)

        // Never inflate a lossy stream (e.g. YouTube Music Opus/AAC) into a huge fake FLAC/WAV
        // when fake-lossless protection is enabled.
        val effectiveFormat =
            if (preventFakeLossless && !source.isLossless &&
                (desiredFormat == SudoicDownloadFormat.FLAC || desiredFormat == SudoicDownloadFormat.WAV)
            ) {
                SudoicDownloadFormat.ORIGINAL
            } else {
                desiredFormat
            }

        return when (effectiveFormat) {
            SudoicDownloadFormat.ORIGINAL ->
                ExportTarget(
                    fileName = "$safeTitle.${source.ext}",
                    mimeType = source.mime,
                    usedFormat = SudoicDownloadFormat.ORIGINAL,
                    passthroughRaw = true,
                )

            SudoicDownloadFormat.M4A -> {
                if (source == DetectedSourceFormat.M4A) {
                    ExportTarget("$safeTitle.m4a", "audio/mp4", SudoicDownloadFormat.M4A, passthroughRaw = true)
                } else {
                    val tempM4a = File.createTempFile("aac_", ".m4a", rawFile.parentFile)
                    try {
                        encodeMediaCodecAac(rawFile, tempM4a, bitrateBps = 192_000)
                        tempM4a.copyTo(rawFile, overwrite = true)
                    } finally {
                        tempM4a.delete()
                    }
                    ExportTarget("$safeTitle.m4a", "audio/mp4", SudoicDownloadFormat.M4A, passthroughRaw = true)
                }
            }

            SudoicDownloadFormat.WAV ->
                ExportTarget(
                    fileName = "$safeTitle.wav",
                    mimeType = "audio/x-wav",
                    usedFormat = SudoicDownloadFormat.WAV,
                    passthroughRaw = (source == DetectedSourceFormat.WAV),
                )

            SudoicDownloadFormat.FLAC ->
                ExportTarget(
                    fileName = "$safeTitle.flac",
                    mimeType = "audio/flac",
                    usedFormat = SudoicDownloadFormat.FLAC,
                    // Bit-for-bit passthrough when the downloaded stream is already true FLAC!
                    passthroughRaw = (source == DetectedSourceFormat.FLAC),
                )

            SudoicDownloadFormat.MP3 ->
                ExportTarget(
                    fileName = "$safeTitle.mp3",
                    mimeType = "audio/mpeg",
                    usedFormat = SudoicDownloadFormat.MP3,
                    passthroughRaw = (source == DetectedSourceFormat.MP3),
                )
        }
    }

    private fun detectMimeFromExtractor(file: File): String? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(file.absolutePath)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME)
                if (mime != null && mime.startsWith("audio/")) {
                    return mime
                }
            }
            null
        } catch (_: Throwable) {
            null
        } finally {
            extractor.release()
        }
    }

    private fun decodeToPcm16(
        sourceFile: File,
        onPcmChunk: (pcmBytes: ByteArray, sampleRate: Int, channels: Int) -> Unit,
    ) {
        val extractor = MediaExtractor()
        extractor.setDataSource(sourceFile.absolutePath)
        var trackIndex = -1
        var inputFormat: MediaFormat? = null
        for (i in 0 until extractor.trackCount) {
            val fmt = extractor.getTrackFormat(i)
            val mime = fmt.getString(MediaFormat.KEY_MIME) ?: continue
            if (mime.startsWith("audio/")) {
                trackIndex = i
                inputFormat = fmt
                break
            }
        }
        val format = inputFormat ?: run {
            extractor.release()
            throw IOException("No audio track found in cached file")
        }
        val mime = format.getString(MediaFormat.KEY_MIME)!!
        extractor.selectTrack(trackIndex)

        val codec = MediaCodec.createDecoderByType(mime)
        codec.configure(format, null, null, 0)
        codec.start()

        val info = MediaCodec.BufferInfo()
        var sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
        var inputDone = false
        var outputDone = false

        try {
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val readSize = extractor.readSampleData(inBuf, 0)
                        if (readSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            val pts = extractor.sampleTime
                            codec.queueInputBuffer(inIdx, 0, readSize, pts, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        if (info.size > 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)!!
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            outBuf.get(chunk)
                            onPcmChunk(chunk, sampleRate, channels)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            sampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            channels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
            extractor.release()
        }
    }

    private fun encodeWav(sourceFile: File, outFile: File) {
        var sr = 48000
        var ch = 2
        var dataBytes = 0L

        RandomAccessFile(outFile, "rw").use { raf ->
            raf.write(ByteArray(44))
            decodeToPcm16(sourceFile) { chunk, rate, channels ->
                sr = rate
                ch = channels
                raf.write(chunk)
                dataBytes += chunk.size
            }
            val byteRate = sr * ch * 2
            val blockAlign = ch * 2
            val totalSize = 36L + dataBytes
            val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray(Charsets.US_ASCII))
                putInt(totalSize.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
                put("WAVE".toByteArray(Charsets.US_ASCII))
                put("fmt ".toByteArray(Charsets.US_ASCII))
                putInt(16)
                putShort(1) // PCM
                putShort(ch.toShort())
                putInt(sr)
                putInt(byteRate)
                putShort(blockAlign.toShort())
                putShort(16) // 16-bit PCM
                put("data".toByteArray(Charsets.US_ASCII))
                putInt(dataBytes.coerceAtMost(Int.MAX_VALUE.toLong()).toInt())
            }
            raf.seek(0L)
            raf.write(header.array())
        }
    }

    private fun encodeFlac(
        sourceFile: File,
        outFile: File,
        title: String,
        artist: String,
        album: String,
    ) {
        // Uncompressed FLAC frames (verbatim PCM blocks) with STREAMINFO + Vorbis comment tags
        var sr = 48000
        var ch = 2
        var totalSamples = 0L
        val md5 = MessageDigest.getInstance("MD5")
        val pcmRaw = File.createTempFile("flac_pcm_", ".raw", outFile.parentFile)

        try {
            BufferedOutputStream(FileOutputStream(pcmRaw), 65_536).use { pcmOut ->
                decodeToPcm16(sourceFile) { chunk, rate, channels ->
                    sr = rate
                    ch = channels
                    pcmOut.write(chunk)
                    md5.update(chunk)
                    val bytesPerSample = ch * 2
                    totalSamples += chunk.size / bytesPerSample
                }
            }

            FileOutputStream(outFile).use { fos ->
                val bos = BufferedOutputStream(fos, 65_536)
                bos.write("fLaC".toByteArray(Charsets.US_ASCII))

                val comments = listOf(
                    "TITLE=$title",
                    "ARTIST=$artist",
                    "ALBUM=$album",
                    "ENCODER=Sudoic Player",
                )
                val vorbisPayload = buildVorbisCommentPayload(comments)
                val hasVorbis = vorbisPayload.isNotEmpty()

                // STREAMINFO block (34 bytes)
                val blockSize = 4096
                val streamInfo = ByteBuffer.allocate(34).order(ByteOrder.BIG_ENDIAN).apply {
                    putShort(blockSize.toShort())
                    putShort(blockSize.toShort())
                    put(ByteArray(3))
                    put(ByteArray(3))
                    val srCapped = sr and 0xFFFFF
                    val chMinus1 = (ch - 1) and 0x7
                    val bpsMinus1 = 15 // 16-bit
                    val hiSamples = ((totalSamples ushr 32) and 0xF).toInt()
                    val word1 = (srCapped shl 12) or (chMinus1 shl 9) or (bpsMinus1 shl 4) or hiSamples
                    putInt(word1)
                    putInt((totalSamples and 0xFFFFFFFFL).toInt())
                    put(md5.digest())
                }
                val isLastAfterStreamInfo = if (hasVorbis) 0x00 else 0x80
                bos.write(isLastAfterStreamInfo or 0x00)
                writeInt24BigEndian(bos, 34)
                bos.write(streamInfo.array())

                if (hasVorbis) {
                    bos.write(0x84) // last block + type 4 (VORBIS_COMMENT)
                    writeInt24BigEndian(bos, vorbisPayload.size)
                    bos.write(vorbisPayload)
                }

                // Write uncompressed FLAC blocks
                pcmRaw.inputStream().buffered(65_536).use { pcmIn ->
                    val bytesPerFrame = blockSize * ch * 2
                    val buf = ByteArray(bytesPerFrame)
                    var frameNumber = 0L
                    while (true) {
                        var offset = 0
                        while (offset < bytesPerFrame) {
                            val r = pcmIn.read(buf, offset, bytesPerFrame - offset)
                            if (r == -1) break
                            offset += r
                        }
                        if (offset == 0) break
                        val samplesInBlock = offset / (ch * 2)
                        writeUncompressedFlacFrame(bos, buf, samplesInBlock, sr, ch, frameNumber++)
                    }
                }
                bos.flush()
            }
        } finally {
            pcmRaw.delete()
        }
    }

    private fun buildVorbisCommentPayload(comments: List<String>): ByteArray {
        val vendor = "Sudoic".toByteArray(Charsets.UTF_8)
        val encodedItems = comments.map { it.toByteArray(Charsets.UTF_8) }
        var total = 4 + vendor.size + 4
        for (item in encodedItems) total += 4 + item.size
        val buf = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN)
        buf.putInt(vendor.size)
        buf.put(vendor)
        buf.putInt(encodedItems.size)
        for (item in encodedItems) {
            buf.putInt(item.size)
            buf.put(item)
        }
        return buf.array()
    }

    private fun writeInt24BigEndian(out: BufferedOutputStream, value: Int) {
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeUncompressedFlacFrame(
        out: BufferedOutputStream,
        pcmLe: ByteArray,
        samples: Int,
        sampleRate: Int,
        channels: Int,
        frameNumber: Long,
    ) {
        val headerBuf = ByteArrayOutputStream(24)
        headerBuf.write(0xFF)
        headerBuf.write(0xF8) // fixed/unconstrained blocksize + variable/fixed frame
        val bsCode = when (samples) {
            192 -> 0x10
            576 -> 0x20
            1152 -> 0x30
            2304 -> 0x40
            4096 -> 0x60
            else -> 0x60
        }
        val srCode = when (sampleRate) {
            8000 -> 0x04
            16000 -> 0x05
            22050 -> 0x06
            24000 -> 0x07
            32000 -> 0x08
            44100 -> 0x09
            48000 -> 0x0A
            96000 -> 0x0B
            else -> 0x00
        }
        headerBuf.write(bsCode or srCode)
        val chanAssignment = if (channels == 2) 0x10 else ((channels - 1) shl 4)
        headerBuf.write(chanAssignment or 0x08) // 16-bit sample size
        writeUtf8SampleOrFrameNumber(headerBuf, frameNumber)
        if (bsCode == 0x60) {
            val v = samples - 1
            headerBuf.write((v ushr 8) and 0xFF)
            headerBuf.write(v and 0xFF)
        }
        if (srCode == 0x00) {
            val khz = sampleRate / 1000
            headerBuf.write((khz ushr 8) and 0xFF)
            headerBuf.write(khz and 0xFF)
        }
        val hdrBytes = headerBuf.toByteArray()
        val crc8 = crc8Flac(hdrBytes)

        // Subframe header: verbatim = 0x02 (shifted by 1 -> 0x02)
        val subSampleBytes = samples * 2
        val frameBody = ByteArrayOutputStream(hdrBytes.size + 1 + channels * (1 + subSampleBytes) + 2)
        frameBody.write(hdrBytes)
        frameBody.write(crc8)

        val leBuf = ByteBuffer.wrap(pcmLe).order(ByteOrder.LITTLE_ENDIAN)
        val totalPcmSamples = samples * channels
        val channelSamples = Array(channels) { ShortArray(samples) }
        for (s in 0 until samples) {
            for (c in 0 until channels) {
                channelSamples[c][s] = if (s * channels + c < totalPcmSamples) leBuf.short else 0
            }
        }
        for (c in 0 until channels) {
            frameBody.write(0x02) // verbatim subframe
            val chBuf = ByteBuffer.allocate(subSampleBytes).order(ByteOrder.BIG_ENDIAN)
            for (s in 0 until samples) {
                chBuf.putShort(channelSamples[c][s])
            }
            frameBody.write(chBuf.array())
        }

        val fullFrame = frameBody.toByteArray()
        val crc16 = crc16Flac(fullFrame)
        out.write(fullFrame)
        out.write((crc16 ushr 8) and 0xFF)
        out.write(crc16 and 0xFF)
    }

    private fun writeUtf8SampleOrFrameNumber(out: ByteArrayOutputStream, num: Long) {
        if (num < 0x80) {
            out.write(num.toInt())
            return
        }
        val bytes = ArrayList<Int>(7)
        var v = num
        while (v > 0) {
            bytes.add((0x80 or (v and 0x3F).toInt()))
            v = v ushr 6
        }
        bytes.reverse()
        val prefixBits = bytes.size + 1
        val mask = ((1 shl (8 - prefixBits)) - 1)
        val first = ((0xFF shl (8 - prefixBits)) and 0xFF) or (bytes[0] and mask)
        out.write(first)
        for (i in 1 until bytes.size) {
            out.write(bytes[i])
        }
    }

    private fun crc8Flac(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor (b.toInt() and 0xFF)
            for (i in 0 until 8) {
                crc = if ((crc and 0x80) != 0) ((crc shl 1) xor 0x07) else (crc shl 1)
                crc = crc and 0xFF
            }
        }
        return crc
    }

    private fun crc16Flac(data: ByteArray): Int {
        var crc = 0
        for (b in data) {
            crc = crc xor ((b.toInt() and 0xFF) shl 8)
            for (i in 0 until 8) {
                crc = if ((crc and 0x8000) != 0) ((crc shl 1) xor 0x8005) else (crc shl 1)
                crc = crc and 0xFFFF
            }
        }
        return crc
    }

    private fun buildId3v23Tag(title: String, artist: String, album: String): ByteArray {
        fun textFrame(id: String, value: String): ByteArray {
            val clean = value.replace('\u0000', ' ')
            val (enc, textBytes) = if (clean.all { it.code <= 0xFF }) {
                0 to clean.toByteArray(Charsets.ISO_8859_1)
            } else {
                1 to (byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + clean.toByteArray(Charsets.UTF_16LE))
            }
            val body = byteArrayOf(enc.toByte()) + textBytes
            val out = ByteArrayOutputStream(10 + body.size)
            out.write(id.toByteArray(Charsets.ISO_8859_1))
            out.write((body.size ushr 24) and 0xFF)
            out.write((body.size ushr 16) and 0xFF)
            out.write((body.size ushr 8) and 0xFF)
            out.write(body.size and 0xFF)
            out.write(0)
            out.write(0)
            out.write(body)
            return out.toByteArray()
        }
        val frames = ByteArrayOutputStream().apply {
            write(textFrame("TIT2", title))
            if (artist.isNotBlank()) write(textFrame("TPE1", artist))
            if (album.isNotBlank()) write(textFrame("TALB", album))
        }.toByteArray()
        val size = frames.size
        val out = ByteArrayOutputStream(10 + size)
        out.write("ID3".toByteArray(Charsets.ISO_8859_1))
        out.write(3)
        out.write(0)
        out.write(0)
        out.write((size shr 21) and 0x7F)
        out.write((size shr 14) and 0x7F)
        out.write((size shr 7) and 0x7F)
        out.write(size and 0x7F)
        out.write(frames)
        return out.toByteArray()
    }

    private fun encodeMp3(
        sourceFile: File,
        outFile: File,
        bitrateKbps: Int,
        title: String,
        artist: String,
        album: String,
    ) {
        val lame = Lame()
        val getAudio = GetAudio()
        val gain = GainAnalysis()
        val bitStream = BitStream()
        val presets = Presets()
        val quantizePvt = QuantizePVT()
        val quantize = Quantize()
        val vbr = VBRTag()
        val version = Version()
        val id3 = ID3Tag()
        val reservoir = Reservoir()
        val takehiro = Takehiro()
        val parse = Parse()
        val mpg = MPGLib()
        val decoder = Interface()
        val common = Common()
        lame.setModules(gain, bitStream, presets, quantizePvt, quantize, vbr, version, id3, mpg)
        bitStream.setModules(gain, mpg, version, vbr)
        id3.setModules(bitStream, version)
        presets.setModules(lame)
        quantize.setModules(bitStream, reservoir, quantizePvt, takehiro)
        quantizePvt.setModules(takehiro, reservoir, lame.enc.psy)
        reservoir.setModules(bitStream)
        takehiro.setModules(quantizePvt)
        vbr.setModules(lame, bitStream, version)
        getAudio.setModules(parse, mpg)
        parse.setModules(version, id3, presets)
        mpg.setModules(decoder, common)
        decoder.setModules(vbr, common)

        val flags = lame.lame_init()
        var configured = false
        var left = IntArray(0)
        var right = IntArray(0)
        var mp3Buf = ByteArray(16_384)
        val tagBytes = buildId3v23Tag(title, artist, album)

        try {
            BufferedOutputStream(FileOutputStream(outFile), 65_536).use { mp3Out ->
                mp3Out.write(tagBytes)
                decodeToPcm16(sourceFile) { chunk, sampleRate, channels ->
                    val chSafe = channels.coerceIn(1, 2)
                    val frames = chunk.size / (chSafe * 2)
                    if (frames <= 0) return@decodeToPcm16
                    if (!configured) {
                        flags.num_channels = chSafe
                        flags.in_samplerate = sampleRate
                        flags.brate = bitrateKbps
                        flags.quality = 3
                        flags.bWriteVbrTag = true
                        id3.id3tag_init(flags)
                        flags.write_id3tag_automatic = false
                        flags.findReplayGain = false
                        val res = lame.lame_init_params(flags)
                        if (res < 0) throw IOException("LAME refused $bitrateKbps kbps at $sampleRate Hz ($res)")
                        configured = true
                    }
                    if (left.size < frames) {
                        left = IntArray(frames)
                        right = if (chSafe == 2) IntArray(frames) else left
                    }
                    val bb = ByteBuffer.wrap(chunk).order(ByteOrder.LITTLE_ENDIAN)
                    if (chSafe == 2) {
                        for (i in 0 until frames) {
                            left[i] = bb.short.toInt() shl 16
                            right[i] = bb.short.toInt() shl 16
                        }
                    } else {
                        for (i in 0 until frames) {
                            left[i] = bb.short.toInt() shl 16
                        }
                    }
                    val room = (1.25 * frames + 7200).toInt()
                    if (mp3Buf.size < room) mp3Buf = ByteArray(room)
                    val written = lame.lame_encode_buffer_int(flags, left, right, frames, mp3Buf, 0, mp3Buf.size)
                    if (written < 0) throw IOException("LAME encode failed ($written)")
                    if (written > 0) mp3Out.write(mp3Buf, 0, written)
                }
                if (configured) {
                    if (mp3Buf.size < 16_384) mp3Buf = ByteArray(16_384)
                    val flushed = lame.lame_encode_flush(flags, mp3Buf, 0, mp3Buf.size)
                    if (flushed < 0) throw IOException("LAME flush failed ($flushed)")
                    if (flushed > 0) mp3Out.write(mp3Buf, 0, flushed)
                }
                mp3Out.flush()
            }
            if (configured) {
                val vbrFrame = ByteArray(VBRTag.MAXFRAMESIZE)
                val vbrSize = vbr.getLameTagFrame(flags, vbrFrame)
                if (vbrSize in 1..vbrFrame.size) {
                    RandomAccessFile(outFile, "rw").use { raf ->
                        raf.seek(tagBytes.size.toLong())
                        raf.write(vbrFrame, 0, vbrSize)
                    }
                }
            }
        } finally {
            runCatching { lame.lame_close(flags) }
        }
    }

    private fun encodeMediaCodecAac(sourceFile: File, outFile: File, bitrateBps: Int) {
        val outWav = File.createTempFile("aac_src_", ".wav", outFile.parentFile)
        try {
            encodeWav(sourceFile, outWav)
            val muxer = android.media.MediaMuxer(outFile.absolutePath, android.media.MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, 48000, 2).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 32_768)
            }
            val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            encoder.start()
            val info = MediaCodec.BufferInfo()
            var trackIdx = -1
            var muxerStarted = false
            try {
                outWav.inputStream().buffered(65_536).use { wavIn ->
                    wavIn.skip(44)
                    val pcmBuf = ByteArray(16_384)
                    var eof = false
                    while (!eof) {
                        val inIdx = encoder.dequeueInputBuffer(10_000)
                        if (inIdx >= 0) {
                            val read = wavIn.read(pcmBuf)
                            val inBuf = encoder.getInputBuffer(inIdx)!!
                            if (read <= 0) {
                                encoder.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                eof = true
                            } else {
                                inBuf.clear()
                                inBuf.put(pcmBuf, 0, read)
                                encoder.queueInputBuffer(inIdx, 0, read, 0L, 0)
                            }
                        }
                        val outIdx = encoder.dequeueOutputBuffer(info, 10_000)
                        if (outIdx >= 0) {
                            if (info.size > 0 && muxerStarted) {
                                val outBuf = encoder.getOutputBuffer(outIdx)!!
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                muxer.writeSampleData(trackIdx, outBuf, info)
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        } else if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            trackIdx = muxer.addTrack(encoder.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                }
            } finally {
                runCatching { encoder.stop() }
                runCatching { encoder.release() }
                if (muxerStarted) runCatching { muxer.stop() }
                runCatching { muxer.release() }
            }
        } finally {
            outWav.delete()
        }
    }
}
