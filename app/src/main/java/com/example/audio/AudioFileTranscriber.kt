package com.example.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.example.model.AudioFileMetadata
import java.io.BufferedInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Decodificador nativo de archivos de audio (MP3, WAV, OGG, FLAC, M4A) mediante
 * [MediaExtractor] + [MediaCodec], respetando `KEY_PCM_ENCODING` (PCM 16-bit, 32-bit float y 8-bit),
 * con remuestreo a mono 22,050 Hz y cliente HTTP opcional para un servidor Demucs propio.
 */
object AudioFileTranscriber {

    private const val MAX_SEGMENT_SECONDS = 240f          // Límite seguro en RAM móvil (~4 minutos por fragmento)
    const val MAX_DEMUCS_UPLOAD_BYTES = 25L * 1024L * 1024L // 25 MB máximo para envío al servidor Demucs

    fun inspectMetadata(context: Context, uri: Uri): AudioFileMetadata {
        val displayName = resolveDisplayName(context, uri)
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = findAudioTrack(extractor)
            require(trackIndex >= 0) {
                "El archivo seleccionado no contiene una pista de audio compatible (MP3, WAV, OGG, FLAC o M4A)."
            }
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: "audio/unknown"
            val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }
            val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION)
            } else {
                0L
            }
            val durationSec = (durationUs / 1_000_000f).coerceAtLeast(0f)

            return AudioFileMetadata(
                uriString = uri.toString(),
                displayName = displayName,
                durationSec = durationSec,
                sampleRate = sampleRate,
                channelCount = channels,
                mimeType = mime
            )
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: Throwable) {
            throw IllegalStateException(
                "No se pudo leer el archivo de audio ($displayName): ${e.localizedMessage ?: "formato no soportado"}"
            )
        } finally {
            runCatching { extractor.release() }
        }
    }

    /**
     * Decodifica el fragmento [startSec]..[endSec] de un archivo de audio local a PCM mono 22,050 Hz.
     * Respeta [MediaFormat.KEY_PCM_ENCODING]: soporta PCM 16-bit, PCM float (32-bit) y PCM 8-bit;
     * si el códec devuelve un formato PCM no soportado, lanza un error claro en español.
     */
    fun decodeSegmentTo22kMono(
        context: Context,
        uri: Uri,
        startSec: Float,
        endSec: Float,
        onProgress: (Float) -> Unit
    ): FloatArray {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = findAudioTrack(extractor)
            require(trackIndex >= 0) {
                "No se encontró pista de audio decodificable en este archivo."
            }
            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalStateException("Tipo MIME de audio no disponible.")

            var srcSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            } else {
                44100
            }
            var srcChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            } else {
                2
            }
            var pcmEncoding = readPcmEncoding(format)

            val fileDurationSec = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION) / 1_000_000f
            } else {
                endSec.coerceAtLeast(30f)
            }

            val safeStart = startSec.coerceIn(0f, max(0f, fileDurationSec - 0.25f))
            val requestedEnd = if (endSec <= safeStart) fileDurationSec else endSec
            val safeEnd = min(requestedEnd, safeStart + MAX_SEGMENT_SECONDS)
                .coerceAtLeast(safeStart + 0.5f)
            val startUs = (safeStart * 1_000_000f).toLong()
            val endUs = (safeEnd * 1_000_000f).toLong()

            if (startUs > 0L) {
                extractor.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val targetRate = BasicPitchPostProcessor.SAMPLE_RATE
            val expectedSamples = ceil((safeEnd - safeStart + 1f) * targetRate).toInt().coerceAtLeast(targetRate)
            var outBuffer = FloatArray(expectedSamples)
            var outCount = 0

            val bufferInfo = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false

            var resamplePhase = 0.0
            var prevMono = 0f

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(
                                    inIdx,
                                    0,
                                    0,
                                    0L,
                                    MediaCodec.BUFFER_FLAG_END_OF_STREAM
                                )
                                inputDone = true
                            } else {
                                val ptsUs = extractor.sampleTime
                                codec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                                extractor.advance()
                                if (ptsUs > endUs + 500_000L) {
                                    inputDone = true
                                }
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(bufferInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            srcSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            srcChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                        pcmEncoding = readPcmEncoding(outFmt)
                    }
                    outIdx >= 0 -> {
                        val outByteBuf = codec.getOutputBuffer(outIdx)
                        val ptsUs = bufferInfo.presentationTimeUs
                        if (outByteBuf != null && bufferInfo.size > 0) {
                            val bytesPerSample = bytesPerSampleForEncoding(pcmEncoding)
                            val channels = max(1, srcChannels)
                            val frameCount = bufferInfo.size / (bytesPerSample * channels)
                            val chunkDurUs = (frameCount * 1_000_000L) / max(1, srcSampleRate)

                            if (ptsUs + chunkDurUs >= startUs && ptsUs <= endUs) {
                                outByteBuf.position(bufferInfo.offset)
                                outByteBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val slice = outByteBuf.slice().order(ByteOrder.LITTLE_ENDIAN)
                                val ratio = srcSampleRate.toDouble() / targetRate.toDouble()

                                val monoFrames = decodeBufferToMonoFloat(
                                    slice = slice,
                                    frameCount = frameCount,
                                    channels = channels,
                                    pcmEncoding = pcmEncoding
                                )

                                for (f in 0 until frameCount) {
                                    val frameTimeUs = ptsUs + (f * 1_000_000L) / max(1, srcSampleRate)
                                    val mono = monoFrames[f]

                                    if (frameTimeUs in startUs..endUs) {
                                        resamplePhase += 1.0
                                        while (resamplePhase >= ratio) {
                                            resamplePhase -= ratio
                                            val frac = (1.0 - (resamplePhase / ratio)).toFloat().coerceIn(0f, 1f)
                                            val interp = prevMono + (mono - prevMono) * frac
                                            if (outCount >= outBuffer.size) {
                                                outBuffer = outBuffer.copyOf(outBuffer.size + targetRate * 10)
                                            }
                                            outBuffer[outCount++] = interp
                                        }
                                    }
                                    prevMono = mono
                                }

                                val progress = ((ptsUs - startUs).toFloat() / max(1L, endUs - startUs).toFloat())
                                    .coerceIn(0f, 1f)
                                onProgress(progress)
                            }
                        }

                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 ||
                            ptsUs > endUs + 250_000L
                        ) {
                            outputDone = true
                        }
                    }
                }
            }

            if (outCount == 0) {
                throw IllegalStateException("No se pudo extraer audio en el rango seleccionado. Verifica el inicio y fin.")
            }
            return outBuffer.copyOf(outCount)
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Throwable) {
            throw IllegalStateException(
                "Error al decodificar el archivo de audio: ${e.localizedMessage ?: "códec no compatible"}"
            )
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    /**
     * Escribe un arreglo PCM mono float [-1f..1f] como archivo WAV PCM 16-bit estándar
     * para enviar únicamente el fragmento elegido al servidor Demucs.
     */
    fun writeMonoWavFile(pcmMono: FloatArray, sampleRate: Int, outFile: File) {
        val dataSize = pcmMono.size * 2
        val byteRate = sampleRate * 2
        FileOutputStream(outFile).use { fos ->
            val header = ByteArray(44)
            fun putAscii(offset: Int, text: String) {
                for (i in text.indices) header[offset + i] = text[i].code.toByte()
            }
            fun putIntLE(offset: Int, v: Int) {
                header[offset] = (v and 0xFF).toByte()
                header[offset + 1] = ((v ushr 8) and 0xFF).toByte()
                header[offset + 2] = ((v ushr 16) and 0xFF).toByte()
                header[offset + 3] = ((v ushr 24) and 0xFF).toByte()
            }
            fun putShortLE(offset: Int, v: Int) {
                header[offset] = (v and 0xFF).toByte()
                header[offset + 1] = ((v ushr 8) and 0xFF).toByte()
            }

            putAscii(0, "RIFF")
            putIntLE(4, 36 + dataSize)
            putAscii(8, "WAVE")
            putAscii(12, "fmt ")
            putIntLE(16, 16)          // Subchunk1Size (PCM)
            putShortLE(20, 1)         // AudioFormat = 1 (PCM)
            putShortLE(22, 1)         // NumChannels = 1 (Mono)
            putIntLE(24, sampleRate)
            putIntLE(28, byteRate)
            putShortLE(32, 2)         // BlockAlign
            putShortLE(34, 16)        // BitsPerSample
            putAscii(36, "data")
            putIntLE(40, dataSize)
            fos.write(header)

            val chunk = ByteArray(8192)
            var chunkPos = 0
            for (s in pcmMono) {
                val sampleInt = (s.coerceIn(-1f, 1f) * Short.MAX_VALUE).toInt().coerceIn(-32768, 32767)
                chunk[chunkPos++] = (sampleInt and 0xFF).toByte()
                chunk[chunkPos++] = ((sampleInt ushr 8) and 0xFF).toByte()
                if (chunkPos == chunk.size) {
                    fos.write(chunk, 0, chunkPos)
                    chunkPos = 0
                }
            }
            if (chunkPos > 0) {
                fos.write(chunk, 0, chunkPos)
            }
        }
    }

    /**
     * Envía un archivo de audio (idealmente solo el fragmento WAV recortado) al servidor Demucs propio.
     *
     * Contrato del servidor:
     * - `POST <url>` con `Content-Type: multipart/form-data` y campo de archivo `file`.
     * - Respuesta HTTP 200 con cuerpo binario de audio (`audio/wav`, `audio/mpeg`, `audio/flac`, `audio/ogg`).
     * - Valida tamaño máximo ([MAX_DEMUCS_UPLOAD_BYTES] = 25 MB) antes de subir y nunca simula la separación.
     */
    fun separateVocalsViaDemucsServer(
        context: Context,
        localFile: File,
        uploadFileName: String,
        serverUrl: String
    ): File {
        val trimmedUrl = serverUrl.trim()
        require(trimmedUrl.startsWith("https://") || trimmedUrl.startsWith("http://")) {
            "Configura una URL válida de servidor Demucs (se recomienda https://) en Ajustes, o sube un stem ya separado."
        }
        val fileBytes = localFile.length()
        if (fileBytes <= 0L) {
            throw IllegalStateException("El fragmento de audio a enviar al servidor Demucs está vacío.")
        }
        if (fileBytes > MAX_DEMUCS_UPLOAD_BYTES) {
            val mb = fileBytes / (1024f * 1024f)
            throw IllegalStateException(
                "El archivo/fragmento pesa ${String.format("%.1f", mb)} MB y supera el límite seguro de 25 MB para Demucs. Acorta el rango de inicio a fin."
            )
        }

        val boundary = "----NotaFlowDemucs${System.currentTimeMillis()}"
        val connection = (URL(trimmedUrl).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doInput = true
            doOutput = true
            connectTimeout = 15_000
            readTimeout = 180_000
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("Accept", "audio/*, application/octet-stream")
        }

        try {
            DataOutputStream(connection.outputStream).use { out ->
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$uploadFileName\"\r\n")
                out.writeBytes("Content-Type: audio/wav\r\n\r\n")
                FileInputStream(localFile).use { input ->
                    val chunk = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(chunk)
                        if (read <= 0) break
                        out.write(chunk, 0, read)
                    }
                }
                out.writeBytes("\r\n--$boundary--\r\n")
                out.flush()
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                val errBody = runCatching {
                    connection.errorStream?.bufferedReader()?.readText()?.take(200)
                }.getOrNull().orEmpty()
                throw IllegalStateException(
                    "El servidor Demucs respondió HTTP $code${if (errBody.isNotBlank()) ": $errBody" else ""}."
                )
            }

            val contentType = connection.contentType.orEmpty().lowercase()
            if (contentType.startsWith("text/") || contentType.contains("json")) {
                val textResp = runCatching {
                    connection.inputStream.bufferedReader().readText().take(180)
                }.getOrNull().orEmpty()
                throw IllegalStateException(
                    "El servidor Demucs devolvió $contentType en lugar de audio binario${if (textResp.isNotBlank()) ": $textResp" else ""}."
                )
            }

            val ext = when {
                contentType.contains("mpeg") || contentType.contains("mp3") -> "mp3"
                contentType.contains("flac") -> "flac"
                contentType.contains("ogg") -> "ogg"
                else -> "wav"
            }
            val outFile = File(context.cacheDir, "demucs_stem_${System.currentTimeMillis()}.$ext")
            BufferedInputStream(connection.inputStream).use { input ->
                FileOutputStream(outFile).use { fos ->
                    val buf = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buf)
                        if (read <= 0) break
                        fos.write(buf, 0, read)
                    }
                }
            }
            if (outFile.length() < 1024L) {
                outFile.delete()
                throw IllegalStateException("El servidor Demucs devolvió una respuesta vacía o corrupta.")
            }
            return outFile
        } catch (e: IllegalArgumentException) {
            throw e
        } catch (e: IllegalStateException) {
            throw e
        } catch (e: Throwable) {
            throw IllegalStateException(
                "No se pudo conectar al servidor Demucs ($trimmedUrl): ${e.localizedMessage ?: "sin conexión"}"
            )
        } finally {
            connection.disconnect()
        }
    }

    internal fun readPcmEncoding(format: MediaFormat): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
            format.containsKey(MediaFormat.KEY_PCM_ENCODING)
        ) {
            format.getInteger(MediaFormat.KEY_PCM_ENCODING)
        } else {
            AudioFormat.ENCODING_PCM_16BIT
        }
    }

    internal fun bytesPerSampleForEncoding(pcmEncoding: Int): Int {
        return when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_16BIT -> 2
            AudioFormat.ENCODING_PCM_FLOAT -> 4
            AudioFormat.ENCODING_PCM_8BIT -> 1
            else -> throw IllegalStateException(
                "Codificación PCM no soportada por el decodificador (código $pcmEncoding). Convierte el archivo a WAV/MP3/FLAC PCM 16-bit o Float 32-bit."
            )
        }
    }

    internal fun decodeBufferToMonoFloat(
        slice: java.nio.ByteBuffer,
        frameCount: Int,
        channels: Int,
        pcmEncoding: Int
    ): FloatArray {
        val out = FloatArray(frameCount)
        val chCount = max(1, channels)
        when (pcmEncoding) {
            AudioFormat.ENCODING_PCM_16BIT -> {
                val sb = slice.asShortBuffer()
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until chCount) {
                        if (sb.hasRemaining()) sum += sb.get() / 32768f
                    }
                    out[f] = (sum / chCount.toFloat()).coerceIn(-1f, 1f)
                }
            }
            AudioFormat.ENCODING_PCM_FLOAT -> {
                val fb = slice.asFloatBuffer()
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until chCount) {
                        if (fb.hasRemaining()) {
                            val v = fb.get()
                            sum += if (v.isFinite()) v.coerceIn(-1f, 1f) else 0f
                        }
                    }
                    out[f] = (sum / chCount.toFloat()).coerceIn(-1f, 1f)
                }
            }
            AudioFormat.ENCODING_PCM_8BIT -> {
                for (f in 0 until frameCount) {
                    var sum = 0f
                    for (c in 0 until chCount) {
                        if (slice.hasRemaining()) {
                            val unsigned = slice.get().toInt() and 0xFF
                            sum += (unsigned - 128) / 128f
                        }
                    }
                    out[f] = (sum / chCount.toFloat()).coerceIn(-1f, 1f)
                }
            }
            else -> throw IllegalStateException(
                "Formato PCM no soportado (código $pcmEncoding). Usa PCM 16-bit o PCM Float 32-bit."
            )
        }
        return out
    }

    private fun findAudioTrack(extractor: MediaExtractor): Int {
        for (i in 0 until extractor.trackCount) {
            val mime = extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)
            if (mime != null && mime.startsWith("audio/")) return i
        }
        return -1
    }

    private fun resolveDisplayName(context: Context, uri: Uri): String {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) {
                        val name = cursor.getString(idx)
                        if (!name.isNullOrBlank()) return name
                    }
                }
            }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "audio_piano"
    }
}
