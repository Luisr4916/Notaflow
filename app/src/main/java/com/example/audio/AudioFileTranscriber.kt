package com.example.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import com.example.model.AudioFileMetadata
import java.io.BufferedInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Decodificador nativo de archivos de audio (MP3, WAV, OGG, FLAC, M4A) mediante
 * [MediaExtractor] + [MediaCodec], con remuestreo a mono 22,050 Hz y cliente HTTP opcional
 * para un servidor Demucs propio (nunca simula la eliminación de voces).
 */
object AudioFileTranscriber {

    private const val MAX_SEGMENT_SECONDS = 240f // Límite seguro en RAM móvil (~4 minutos por fragmento)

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

            val targetRate = PolyphonicPianoTranscriber.TARGET_SAMPLE_RATE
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
                    }
                    outIdx >= 0 -> {
                        val outByteBuf = codec.getOutputBuffer(outIdx)
                        val ptsUs = bufferInfo.presentationTimeUs
                        if (outByteBuf != null && bufferInfo.size > 0) {
                            val ratio = srcSampleRate.toDouble() / targetRate.toDouble()
                            val frameCount = bufferInfo.size / (2 * max(1, srcChannels))
                            val chunkDurUs = (frameCount * 1_000_000L) / max(1, srcSampleRate)

                            if (ptsUs + chunkDurUs >= startUs && ptsUs <= endUs) {
                                outByteBuf.position(bufferInfo.offset)
                                outByteBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val shortBuf = outByteBuf.slice().order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                val channels = max(1, srcChannels)

                                for (f in 0 until frameCount) {
                                    val frameTimeUs = ptsUs + (f * 1_000_000L) / max(1, srcSampleRate)
                                    var monoSum = 0f
                                    for (ch in 0 until channels) {
                                        if (shortBuf.hasRemaining()) {
                                            monoSum += shortBuf.get() / 32768f
                                        }
                                    }
                                    val mono = monoSum / channels.toFloat()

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
     * Envía el archivo de audio real a un servidor Demucs configurado por el usuario mediante
     * multipart/form-data y guarda el audio separado devuelto en un archivo temporal local.
     * Nunca simula la separación si el servidor no responde o la URL es inválida.
     */
    fun separateVocalsViaDemucsServer(
        context: Context,
        uri: Uri,
        fileName: String,
        serverUrl: String
    ): File {
        val trimmedUrl = serverUrl.trim()
        require(trimmedUrl.startsWith("http://") || trimmedUrl.startsWith("https://")) {
            "Configura una URL válida de servidor Demucs (http:// o https://) en Ajustes, o sube un stem ya separado."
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
            val inputStream = context.contentResolver.openInputStream(uri)
                ?: throw IllegalStateException("No se pudo abrir el archivo de audio para enviarlo a Demucs.")

            DataOutputStream(connection.outputStream).use { out ->
                out.writeBytes("--$boundary\r\n")
                out.writeBytes("Content-Disposition: form-data; name=\"file\"; filename=\"$fileName\"\r\n")
                out.writeBytes("Content-Type: application/octet-stream\r\n\r\n")
                inputStream.use { input ->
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
                throw IllegalStateException("El servidor Demucs devolvió una respuesta vacía o no válida.")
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
