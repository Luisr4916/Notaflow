package com.example.data

import com.example.model.CatalogGenre
import com.example.model.LessonCategory
import com.example.model.LessonNote
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
import com.example.model.PianoLesson
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.zip.ZipInputStream
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.math.roundToInt

data class ParsedScoreResult(
    val title: String,
    val artist: String,
    val bpm: Int,
    val sourceFormat: String,
    val notes: List<LessonNote>
)

/**
 * Parser multi-formato en Kotlin puro para importar partituras estándar de música:
 * - MusicXML (.musicxml, .xml) y MusicXML comprimido (.mxl)
 * - MEI (Music Encoding Initiative, .mei)
 * - Standard MIDI File (.mid, .midi)
 * - JSON musical (.json)
 */
object SheetMusicParser {

    private const val MAX_NOTES = 1200

    fun parseBytes(bytes: ByteArray, fileName: String = ""): Result<ParsedScoreResult> {
        if (bytes.isEmpty()) {
            return Result.failure(IllegalArgumentException("El archivo está vacío."))
        }
        val lowerName = fileName.lowercase(Locale.ROOT)
        return runCatching {
            when {
                isMidiHeader(bytes) || lowerName.endsWith(".mid") || lowerName.endsWith(".midi") -> {
                    parseMidi(bytes, fileName)
                }
                isZipHeader(bytes) || lowerName.endsWith(".mxl") -> {
                    val xmlBytes = extractXmlFromMxl(bytes)
                        ?: throw IllegalArgumentException("No se encontró un archivo MusicXML dentro del contenedor .mxl")
                    parseXmlText(String(xmlBytes, StandardCharsets.UTF_8), fileName, forceFormat = "MusicXML (.mxl)")
                }
                else -> {
                    val text = String(bytes, StandardCharsets.UTF_8).trimStart('\uFEFF').trim()
                    parseText(text, fileName).getOrThrow()
                }
            }
        }
    }

    fun parseText(rawText: String, fileName: String = ""): Result<ParsedScoreResult> {
        val text = rawText.trimStart('\uFEFF').trim()
        if (text.isEmpty()) {
            return Result.failure(IllegalArgumentException("El contenido de la partitura está vacío."))
        }
        val lowerName = fileName.lowercase(Locale.ROOT)
        return runCatching {
            when {
                text.startsWith("{") || text.startsWith("[") || lowerName.endsWith(".json") -> {
                    parseMusicJson(text, fileName)
                }
                text.startsWith("<") || lowerName.endsWith(".xml") || lowerName.endsWith(".musicxml") || lowerName.endsWith(".mei") -> {
                    parseXmlText(text, fileName, forceFormat = null)
                }
                else -> {
                    throw IllegalArgumentException(
                        "Formato no reconocido. Usa MusicXML (.musicxml/.xml/.mxl), MEI (.mei), MIDI (.mid) o JSON musical."
                    )
                }
            }
        }
    }

    fun buildPianoLesson(
        parsed: ParsedScoreResult,
        customTitle: String = parsed.title,
        customArtist: String = parsed.artist,
        customBpm: Int = parsed.bpm,
        idOverride: String? = null
    ): PianoLesson {
        val finalTitle = customTitle.trim().ifBlank { "Partitura importada" }
        val finalArtist = customArtist.trim().ifBlank { "Importada (${parsed.sourceFormat})" }
        val finalBpm = customBpm.coerceIn(40, 240)
        val safeNotes = parsed.notes
            .take(MAX_NOTES)
            .sortedWith(compareBy<LessonNote> { it.startBeat }.thenBy { it.midiNote })

        require(safeNotes.isNotEmpty()) { "La partitura no contiene notas reproducibles." }

        val minMidi = safeNotes.minOf { it.midiNote }
        val maxMidi = safeNotes.maxOf { it.midiNote }
        val startMidi = PianoLayoutMath.snapToWhiteKeyFloor((minMidi - 2).coerceAtLeast(MusicalNote.MIN_MIDI))
        val endMidi = PianoLayoutMath.snapToWhiteKeyCeil(
            maxOf(maxMidi + 2, startMidi + 12).coerceAtMost(MusicalNote.MAX_MIDI)
        )

        val slug = finalTitle
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .take(28)
            .ifBlank { "score" }
        val lessonId = idOverride ?: "import_${System.currentTimeMillis()}_$slug"

        return PianoLesson(
            id = lessonId,
            title = finalTitle,
            subtitle = "$finalArtist • ${parsed.sourceFormat} (${safeNotes.size} notas)",
            category = LessonCategory.CATALOG,
            difficulty = inferDifficulty(safeNotes, finalBpm),
            bpm = finalBpm,
            visibleStartMidi = startMidi,
            visibleEndMidi = endMidi,
            notes = safeNotes,
            artist = finalArtist,
            catalogGenre = CatalogGenre.IMPORTED,
            isFullArrangement = safeNotes.size >= 40,
            isImported = true,
            sourceFormat = parsed.sourceFormat
        )
    }

    // =========================================================================
    // 1. STANDARD MIDI FILE (.mid / .midi)
    // =========================================================================

    private fun isMidiHeader(bytes: ByteArray): Boolean {
        return bytes.size >= 14 &&
            bytes[0] == 'M'.code.toByte() &&
            bytes[1] == 'T'.code.toByte() &&
            bytes[2] == 'h'.code.toByte() &&
            bytes[3] == 'd'.code.toByte()
    }

    private fun parseMidi(bytes: ByteArray, fileName: String): ParsedScoreResult {
        if (!isMidiHeader(bytes)) {
            throw IllegalArgumentException("Encabezado MIDI inválido (se esperaba MThd).")
        }
        val headerLen = readInt32BE(bytes, 4)
        val numTracks = readUInt16BE(bytes, 10)
        val divisionRaw = readUInt16BE(bytes, 12)
        val ticksPerQuarter = if ((divisionRaw and 0x8000) == 0 && divisionRaw > 0) divisionRaw else 480

        var pos = 8 + headerLen
        var bpm = 100
        var trackTitle: String? = null
        val collected = mutableListOf<LessonNote>()

        for (t in 0 until numTracks) {
            if (pos + 8 > bytes.size) break
            val chunkTag = String(bytes, pos, 4, StandardCharsets.US_ASCII)
            val chunkLen = readInt32BE(bytes, pos + 4)
            pos += 8
            val chunkEnd = (pos + chunkLen).coerceAtMost(bytes.size)

            if (chunkTag != "MTrk") {
                pos = chunkEnd
                continue
            }

            var cursor = pos
            var tick = 0L
            var runningStatus = 0
            val activeNotes = HashMap<Int, Long>()

            while (cursor < chunkEnd) {
                val (delta, nextCursor) = readVarLen(bytes, cursor, chunkEnd)
                tick += delta
                cursor = nextCursor
                if (cursor >= chunkEnd) break

                val peek = bytes[cursor].toInt() and 0xFF
                val status: Int
                if (peek >= 0x80) {
                    status = peek
                    cursor++
                    if (status < 0xF0) runningStatus = status
                } else {
                    status = runningStatus
                }

                when {
                    status == 0xFF -> {
                        if (cursor >= chunkEnd) break
                        val metaType = bytes[cursor++].toInt() and 0xFF
                        val (lenLong, afterLen) = readVarLen(bytes, cursor, chunkEnd)
                        val len = lenLong.toInt().coerceAtLeast(0)
                        cursor = afterLen
                        if (metaType == 0x51 && len == 3 && cursor + 3 <= chunkEnd) {
                            val microsPerQuarter = ((bytes[cursor].toInt() and 0xFF) shl 16) or
                                ((bytes[cursor + 1].toInt() and 0xFF) shl 8) or
                                (bytes[cursor + 2].toInt() and 0xFF)
                            if (microsPerQuarter > 0) {
                                bpm = (60_000_000.0 / microsPerQuarter.toDouble()).roundToInt().coerceIn(40, 240)
                            }
                        } else if (metaType == 0x03 && len > 0 && cursor + len <= chunkEnd && trackTitle.isNullOrBlank()) {
                            val rawTitle = String(bytes, cursor, len, StandardCharsets.UTF_8).trim()
                            if (rawTitle.isNotBlank()) trackTitle = rawTitle
                        }
                        cursor = (cursor + len).coerceAtMost(chunkEnd)
                    }
                    status == 0xF0 || status == 0xF7 -> {
                        val (lenLong, afterLen) = readVarLen(bytes, cursor, chunkEnd)
                        val len = lenLong.toInt().coerceAtLeast(0)
                        cursor = (afterLen + len).coerceAtMost(chunkEnd)
                    }
                    (status and 0xF0) == 0x90 -> {
                        if (cursor + 2 > chunkEnd) break
                        val channel = status and 0x0F
                        val noteNum = bytes[cursor++].toInt() and 0x7F
                        val velocity = bytes[cursor++].toInt() and 0x7F
                        if (channel == 9) continue // Saltar canal de percusión GM
                        val key = (channel shl 8) or noteNum
                        if (velocity > 0) {
                            activeNotes[key] = tick
                        } else {
                            val startTick = activeNotes.remove(key)
                            if (startTick != null) {
                                appendMidiNote(collected, noteNum, startTick, tick, ticksPerQuarter)
                            }
                        }
                    }
                    (status and 0xF0) == 0x80 -> {
                        if (cursor + 2 > chunkEnd) break
                        val channel = status and 0x0F
                        val noteNum = bytes[cursor++].toInt() and 0x7F
                        cursor++ // release velocity
                        if (channel == 9) continue
                        val key = (channel shl 8) or noteNum
                        val startTick = activeNotes.remove(key)
                        if (startTick != null) {
                            appendMidiNote(collected, noteNum, startTick, tick, ticksPerQuarter)
                        }
                    }
                    (status and 0xF0) == 0xA0 || (status and 0xF0) == 0xB0 || (status and 0xF0) == 0xE0 -> {
                        cursor = (cursor + 2).coerceAtMost(chunkEnd)
                    }
                    (status and 0xF0) == 0xC0 || (status and 0xF0) == 0xD0 -> {
                        cursor = (cursor + 1).coerceAtMost(chunkEnd)
                    }
                    else -> {
                        cursor = chunkEnd
                    }
                }
            }

            // Cerrar notas que quedaron abiertas al final del track
            activeNotes.forEach { (key, startTick) ->
                val noteNum = key and 0x7F
                appendMidiNote(collected, noteNum, startTick, maxOf(tick, startTick + ticksPerQuarter / 2), ticksPerQuarter)
            }
            pos = chunkEnd
        }

        if (collected.isEmpty()) {
            throw IllegalArgumentException("El archivo MIDI no contiene notas melódicas válidas.")
        }

        val normalized = normalizeBeats(collected)
        return ParsedScoreResult(
            title = trackTitle ?: cleanFileName(fileName, "Partitura MIDI"),
            artist = "Archivo MIDI",
            bpm = bpm,
            sourceFormat = "MIDI",
            notes = normalized
        )
    }

    private fun appendMidiNote(
        out: MutableList<LessonNote>,
        rawMidi: Int,
        startTick: Long,
        endTick: Long,
        ticksPerQuarter: Int
    ) {
        if (out.size >= MAX_NOTES) return
        val startBeat = startTick.toFloat() / ticksPerQuarter.toFloat()
        val duration = ((endTick - startTick).toFloat() / ticksPerQuarter.toFloat()).coerceIn(0.25f, 4.0f)
        val foldedMidi = foldMidiToSupportedRange(rawMidi)
        out += LessonNote(
            midiNote = foldedMidi,
            startBeat = startBeat,
            durationBeats = duration,
            finger = inferFinger(foldedMidi)
        )
    }

    // =========================================================================
    // 2. MUSICXML (.musicxml / .xml / .mxl) & MEI (.mei)
    // =========================================================================

    private fun isZipHeader(bytes: ByteArray): Boolean {
        return bytes.size >= 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte() &&
            bytes[2] == 0x03.toByte() &&
            bytes[3] == 0x04.toByte()
    }

    private fun extractXmlFromMxl(bytes: ByteArray): ByteArray? {
        var containerTarget: String? = null
        val entries = LinkedHashMap<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val data = zis.readBytes()
                    entries[entry.name] = data
                    if (entry.name.equals("META-INF/container.xml", ignoreCase = true)) {
                        val content = String(data, StandardCharsets.UTF_8)
                        val match = Regex("""full-path\s*=\s*["']([^"']+)["']""").find(content)
                        containerTarget = match?.groupValues?.getOrNull(1)
                    }
                }
                entry = zis.nextEntry
            }
        }
        if (containerTarget != null && entries.containsKey(containerTarget)) {
            return entries[containerTarget]
        }
        return entries.entries.firstOrNull { (name, _) ->
            !name.startsWith("META-INF/", ignoreCase = true) &&
                (name.endsWith(".musicxml", ignoreCase = true) || name.endsWith(".xml", ignoreCase = true))
        }?.value
    }

    private fun parseXmlText(xmlText: String, fileName: String, forceFormat: String?): ParsedScoreResult {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = false
        runCatching { factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-general-entities", false) }
        runCatching { factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        runCatching { factory.isXIncludeAware = false }
        runCatching { factory.isExpandEntityReferences = false }

        // Eliminar declaración DOCTYPE externa que puede intentar abrir DTDs de red en Android/JVM
        val sanitizedXml = xmlText.replace(Regex("<!DOCTYPE[^>]*>", RegexOption.IGNORE_CASE), "")
        val doc = factory.newDocumentBuilder()
            .parse(ByteArrayInputStream(sanitizedXml.toByteArray(StandardCharsets.UTF_8)))

        val rootName = doc.documentElement?.tagName?.lowercase(Locale.ROOT).orEmpty()
        return when {
            rootName.contains("mei") || fileName.lowercase(Locale.ROOT).endsWith(".mei") -> {
                parseMeiDocument(doc, fileName)
            }
            else -> {
                parseMusicXmlDocument(doc, fileName, forceFormat ?: "MusicXML")
            }
        }
    }

    private fun parseMusicXmlDocument(doc: Document, fileName: String, formatLabel: String): ParsedScoreResult {
        val title = firstTagText(doc, "work-title")
            ?: firstTagText(doc, "movement-title")
            ?: cleanFileName(fileName, "Partitura MusicXML")
        val artist = firstTagText(doc, "creator") ?: "Partitura MusicXML"

        var bpm = 100
        val soundNodes = doc.getElementsByTagName("sound")
        for (i in 0 until soundNodes.length) {
            val el = soundNodes.item(i) as? Element ?: continue
            val tempoAttr = el.getAttribute("tempo").toDoubleOrNull()
            if (tempoAttr != null && tempoAttr in 30.0..260.0) {
                bpm = tempoAttr.roundToInt()
                break
            }
        }
        val perMin = firstTagText(doc, "per-minute")?.toDoubleOrNull()
        if (perMin != null && perMin in 30.0..260.0) {
            bpm = perMin.roundToInt()
        }

        // Elegir la primera <part> (o recorrer medidas en orden)
        val parts = doc.getElementsByTagName("part")
        val targetRoot: Element = if (parts.length > 0) parts.item(0) as Element else doc.documentElement

        var divisions = 1f
        var cursorBeat = 1.0f
        var lastNoteStartBeat = 1.0f
        val notes = mutableListOf<LessonNote>()

        val measures = targetRoot.getElementsByTagName("measure")
        val measureList = if (measures.length > 0) {
            (0 until measures.length).mapNotNull { measures.item(it) as? Element }
        } else {
            listOf(targetRoot)
        }

        for (measure in measureList) {
            var child: Node? = measure.firstChild
            while (child != null) {
                if (child is Element) {
                    when (child.tagName.lowercase(Locale.ROOT)) {
                        "attributes" -> {
                            val divText = directChildText(child, "divisions")?.toFloatOrNull()
                            if (divText != null && divText > 0f) divisions = divText
                        }
                        "backup" -> {
                            val dur = directChildText(child, "duration")?.toFloatOrNull() ?: 0f
                            cursorBeat = (cursorBeat - dur / divisions).coerceAtLeast(1.0f)
                        }
                        "forward" -> {
                            val dur = directChildText(child, "duration")?.toFloatOrNull() ?: 0f
                            cursorBeat += dur / divisions
                        }
                        "note" -> {
                            val isChord = hasChildTag(child, "chord")
                            val isRest = hasChildTag(child, "rest")
                            val isGrace = hasChildTag(child, "grace")
                            val durUnits = directChildText(child, "duration")?.toFloatOrNull()
                            val durBeats = if (durUnits != null && durUnits > 0f) {
                                (durUnits / divisions).coerceIn(0.2f, 6.0f)
                            } else {
                                musicXmlTypeToBeats(directChildText(child, "type"))
                            }

                            if (!isGrace) {
                                val noteStart = if (isChord) lastNoteStartBeat else cursorBeat
                                if (!isRest) {
                                    val pitchEl = directChildElement(child, "pitch")
                                    if (pitchEl != null && notes.size < MAX_NOTES) {
                                        val step = directChildText(pitchEl, "step")?.uppercase(Locale.ROOT)
                                        val alter = directChildText(pitchEl, "alter")?.toIntOrNull() ?: 0
                                        val octave = directChildText(pitchEl, "octave")?.toIntOrNull() ?: 4
                                        val midi = pitchStepToMidi(step, alter, octave)
                                        if (midi != null) {
                                            val folded = foldMidiToSupportedRange(midi)
                                            val finger = findFingering(child) ?: inferFinger(folded)
                                            notes += LessonNote(
                                                midiNote = folded,
                                                startBeat = noteStart,
                                                durationBeats = durBeats,
                                                finger = finger
                                            )
                                        }
                                    }
                                }
                                if (!isChord) {
                                    lastNoteStartBeat = cursorBeat
                                    cursorBeat += durBeats
                                }
                            }
                        }
                    }
                }
                child = child.nextSibling
            }
        }

        if (notes.isEmpty()) {
            throw IllegalArgumentException("No se encontraron notas con <pitch> en el archivo MusicXML.")
        }

        return ParsedScoreResult(
            title = title,
            artist = artist,
            bpm = bpm,
            sourceFormat = formatLabel,
            notes = normalizeBeats(notes)
        )
    }

    private fun parseMeiDocument(doc: Document, fileName: String): ParsedScoreResult {
        val title = firstTagText(doc, "title") ?: cleanFileName(fileName, "Partitura MEI")
        val artist = firstTagText(doc, "composer")
            ?: firstTagText(doc, "persName")
            ?: "Partitura MEI"

        var bpm = 100
        val tempoNodes = doc.getElementsByTagName("tempo")
        for (i in 0 until tempoNodes.length) {
            val el = tempoNodes.item(i) as? Element ?: continue
            val mm = el.getAttribute("mm").toDoubleOrNull()
            if (mm != null && mm in 30.0..260.0) {
                bpm = mm.roundToInt()
                break
            }
        }

        val notes = mutableListOf<LessonNote>()
        var cursorBeat = 1.0f

        fun walkMei(node: Node, insideChord: Boolean, chordBeat: Float, chordDur: Float) {
            if (notes.size >= MAX_NOTES) return
            if (node is Element) {
                when (node.tagName.lowercase(Locale.ROOT)) {
                    "chord" -> {
                        val cDur = meiDurToBeats(node.getAttribute("dur"), node.getAttribute("dots"))
                        val startForChord = cursorBeat
                        var ch = node.firstChild
                        while (ch != null) {
                            walkMei(ch, insideChord = true, chordBeat = startForChord, chordDur = cDur)
                            ch = ch.nextSibling
                        }
                        cursorBeat += cDur
                        return
                    }
                    "note" -> {
                        val pname = node.getAttribute("pname").uppercase(Locale.ROOT)
                        val oct = node.getAttribute("oct").toIntOrNull()
                        val durAttr = node.getAttribute("dur")
                        val dotsAttr = node.getAttribute("dots")
                        val noteDur = if (durAttr.isNotBlank()) meiDurToBeats(durAttr, dotsAttr) else chordDur
                        val accidRaw = node.getAttribute("accid").ifBlank { node.getAttribute("accid.ges") }
                        val alter = when (accidRaw.lowercase(Locale.ROOT)) {
                            "s", "sharp" -> 1
                            "f", "flat" -> -1
                            "ss", "x" -> 2
                            "ff" -> -2
                            else -> 0
                        }
                        if (pname.isNotBlank() && oct != null) {
                            val midi = pitchStepToMidi(pname, alter, oct)
                            if (midi != null) {
                                val folded = foldMidiToSupportedRange(midi)
                                notes += LessonNote(
                                    midiNote = folded,
                                    startBeat = if (insideChord) chordBeat else cursorBeat,
                                    durationBeats = noteDur,
                                    finger = inferFinger(folded)
                                )
                            }
                        }
                        if (!insideChord) {
                            cursorBeat += noteDur
                        }
                        return
                    }
                    "rest", "mrest" -> {
                        val restDur = if (node.tagName.equals("mrest", ignoreCase = true)) {
                            4.0f
                        } else {
                            meiDurToBeats(node.getAttribute("dur"), node.getAttribute("dots"))
                        }
                        cursorBeat += restDur
                        return
                    }
                }
            }
            var child = node.firstChild
            while (child != null) {
                walkMei(child, insideChord, chordBeat, chordDur)
                child = child.nextSibling
            }
        }

        val musicEl = doc.getElementsByTagName("music").item(0) ?: doc.documentElement
        walkMei(musicEl, insideChord = false, chordBeat = 1.0f, chordDur = 1.0f)

        if (notes.isEmpty()) {
            throw IllegalArgumentException("No se encontraron etiquetas <note pname=\"...\" oct=\"...\"> en el archivo MEI.")
        }

        return ParsedScoreResult(
            title = title,
            artist = artist,
            bpm = bpm,
            sourceFormat = "MEI",
            notes = normalizeBeats(notes)
        )
    }

    // =========================================================================
    // 3. JSON MUSICAL (.json)
    // =========================================================================

    private fun parseMusicJson(jsonText: String, fileName: String): ParsedScoreResult {
        val title = extractJsonString(jsonText, "title") ?: cleanFileName(fileName, "Partitura JSON")
        val artist = extractJsonString(jsonText, "artist") ?: "Partitura JSON"
        val bpm = extractJsonNumber(jsonText, "bpm")?.roundToInt()?.coerceIn(40, 240) ?: 100

        val notes = mutableListOf<LessonNote>()
        var autoBeat = 1.0f

        // Extraer bloques { ... } dentro del arreglo de notas
        val notesArrayStart = jsonText.indexOf("\"notes\"")
        val searchRegion = if (notesArrayStart >= 0) {
            val bracketStart = jsonText.indexOf('[', notesArrayStart)
            if (bracketStart >= 0) jsonText.substring(bracketStart) else jsonText
        } else {
            jsonText
        }

        val objRegex = Regex("""\{[^{}]+\}""")
        objRegex.findAll(searchRegion).forEach { match ->
            if (notes.size >= MAX_NOTES) return@forEach
            val block = match.value
            val midiVal = extractJsonNumber(block, "midi")?.roundToInt()
                ?: extractJsonNumber(block, "midiNote")?.roundToInt()
                ?: extractJsonString(block, "note")?.let { runCatching { MusicalNote.fromName(it).midiNumber }.getOrNull() }
                ?: extractJsonString(block, "pitch")?.let { runCatching { MusicalNote.fromName(it).midiNumber }.getOrNull() }

            if (midiVal != null) {
                val dur = (extractJsonNumber(block, "duration")
                    ?: extractJsonNumber(block, "durationBeats")
                    ?: 0.85).toFloat().coerceIn(0.2f, 6.0f)
                val beat = (extractJsonNumber(block, "beat")
                    ?: extractJsonNumber(block, "startBeat"))?.toFloat()
                    ?: autoBeat
                val folded = foldMidiToSupportedRange(midiVal)
                val finger = extractJsonNumber(block, "finger")?.roundToInt()?.coerceIn(1, 5)
                    ?: inferFinger(folded)
                notes += LessonNote(
                    midiNote = folded,
                    startBeat = beat,
                    durationBeats = dur,
                    finger = finger
                )
                autoBeat = beat + dur + 0.1f
            }
        }

        if (notes.isEmpty()) {
            throw IllegalArgumentException(
                "No se encontraron notas en el JSON. Usa objetos con \"note\":\"C4\" (o \"midi\":60), \"beat\" y \"duration\"."
            )
        }

        return ParsedScoreResult(
            title = title,
            artist = artist,
            bpm = bpm,
            sourceFormat = "JSON",
            notes = normalizeBeats(notes)
        )
    }

    // =========================================================================
    // UTILIDADES Y EJEMPLOS DE REFERENCIA
    // =========================================================================

    private fun extractJsonString(source: String, key: String): String? {
        val regex = Regex(""""$key"\s*:\s*"((?:[^"\\]|\\.)*)"""")
        return regex.find(source)?.groupValues?.getOrNull(1)
            ?.replace("\\\"", "\"")
            ?.replace("\\\\", "\\")
    }

    private fun extractJsonNumber(source: String, key: String): Double? {
        val regex = Regex(""""$key"\s*:\s*(-?\d+(?:\.\d+)?)""")
        return regex.find(source)?.groupValues?.getOrNull(1)?.toDoubleOrNull()
    }

    private fun pitchStepToMidi(step: String?, alter: Int, octave: Int): Int? {
        val semitone = when (step) {
            "C" -> 0
            "D" -> 2
            "E" -> 4
            "F" -> 5
            "G" -> 7
            "A" -> 9
            "B" -> 11
            else -> return null
        }
        return (octave + 1) * 12 + semitone + alter
    }

    private fun foldMidiToSupportedRange(midi: Int): Int {
        var value = midi
        while (value < MusicalNote.MIN_MIDI) value += 12
        while (value > MusicalNote.MAX_MIDI) value -= 12
        return value.coerceIn(MusicalNote.MIN_MIDI, MusicalNote.MAX_MIDI)
    }

    private fun normalizeBeats(rawNotes: List<LessonNote>): List<LessonNote> {
        val sorted = rawNotes.sortedWith(compareBy<LessonNote> { it.startBeat }.thenBy { it.midiNote })
        val minStart = sorted.firstOrNull()?.startBeat ?: 0f
        return sorted.map { n ->
            n.copy(startBeat = (n.startBeat - minStart) + 1.0f)
        }
    }

    private fun inferFinger(midi: Int): Int {
        return when (((midi % 12) + 12) % 12) {
            0, 1 -> 1
            2, 3 -> 2
            4, 5, 6 -> 3
            7, 8, 9 -> 4
            else -> 5
        }
    }

    private fun inferDifficulty(notes: List<LessonNote>, bpm: Int): Int {
        val span = (notes.maxOf { it.midiNote } - notes.minOf { it.midiNote })
        return when {
            bpm >= 120 || span > 20 || notes.size > 160 -> 3
            bpm >= 95 || span > 12 -> 2
            else -> 1
        }
    }

    private fun musicXmlTypeToBeats(type: String?): Float {
        return when (type?.lowercase(Locale.ROOT)) {
            "whole" -> 4.0f
            "half" -> 2.0f
            "quarter" -> 1.0f
            "eighth" -> 0.5f
            "16th" -> 0.25f
            else -> 1.0f
        }
    }

    private fun meiDurToBeats(dur: String, dots: String): Float {
        val base = when (dur.trim().lowercase(Locale.ROOT)) {
            "1", "breve" -> 4.0f
            "2" -> 2.0f
            "4", "" -> 1.0f
            "8" -> 0.5f
            "16" -> 0.25f
            "32" -> 0.2f
            else -> 1.0f
        }
        val dotCount = dots.toIntOrNull() ?: 0
        return if (dotCount > 0) base * 1.5f else base
    }

    private fun firstTagText(doc: Document, tagName: String): String? {
        val list = doc.getElementsByTagName(tagName)
        for (i in 0 until list.length) {
            val txt = list.item(i)?.textContent?.trim()
            if (!txt.isNullOrBlank()) return txt
        }
        return null
    }

    private fun directChildElement(parent: Element, tagName: String): Element? {
        var c = parent.firstChild
        while (c != null) {
            if (c is Element && c.tagName.equals(tagName, ignoreCase = true)) return c
            c = c.nextSibling
        }
        return null
    }

    private fun directChildText(parent: Element, tagName: String): String? {
        return directChildElement(parent, tagName)?.textContent?.trim()
    }

    private fun hasChildTag(parent: Element, tagName: String): Boolean {
        return directChildElement(parent, tagName) != null
    }

    private fun findFingering(noteEl: Element): Int? {
        val fingerings = noteEl.getElementsByTagName("fingering")
        if (fingerings.length > 0) {
            return fingerings.item(0)?.textContent?.trim()?.toIntOrNull()?.coerceIn(1, 5)
        }
        return null
    }

    private fun cleanFileName(fileName: String, fallback: String): String {
        val base = fileName.substringAfterLast('/').substringBeforeLast('.').trim()
        return base.replace('_', ' ').replace('-', ' ').ifBlank { fallback }
    }

    private fun readUInt16BE(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun readInt32BE(data: ByteArray, offset: Int): Int {
        return ((data[offset].toInt() and 0xFF) shl 24) or
            ((data[offset + 1].toInt() and 0xFF) shl 16) or
            ((data[offset + 2].toInt() and 0xFF) shl 8) or
            (data[offset + 3].toInt() and 0xFF)
    }

    private fun readVarLen(data: ByteArray, start: Int, limit: Int): Pair<Long, Int> {
        var value = 0L
        var pos = start
        var count = 0
        while (pos < limit && count < 4) {
            val b = data[pos++].toInt() and 0xFF
            value = (value shl 7) or (b and 0x7F).toLong()
            count++
            if ((b and 0x80) == 0) break
        }
        return value to pos
    }

    const val SAMPLE_MUSICXML = """<?xml version="1.0" encoding="UTF-8"?>
<score-partwise version="3.1">
  <work><work-title>Estrella de Medianoche</work-title></work>
  <identification><creator type="composer">Ejemplo MusicXML</creator></identification>
  <part-list><score-part id="P1"><part-name>Piano</part-name></score-part></part-list>
  <part id="P1">
    <measure number="1">
      <attributes><divisions>2</divisions></attributes>
      <direction><sound tempo="104"/></direction>
      <note><pitch><step>C</step><octave>4</octave></pitch><duration>2</duration></note>
      <note><pitch><step>E</step><octave>4</octave></pitch><duration>2</duration></note>
      <note><pitch><step>G</step><octave>4</octave></pitch><duration>2</duration></note>
      <note><pitch><step>C</step><octave>5</octave></pitch><duration>2</duration></note>
    </measure>
    <measure number="2">
      <note><pitch><step>B</step><octave>4</octave></pitch><duration>2</duration></note>
      <note><pitch><step>G</step><octave>4</octave></pitch><duration>2</duration></note>
      <note><pitch><step>A</step><octave>4</octave></pitch><duration>2</duration></note>
      <note><pitch><step>G</step><octave>4</octave></pitch><duration>4</duration></note>
    </measure>
  </part>
</score-partwise>"""

    const val SAMPLE_MEI = """<?xml version="1.0" encoding="UTF-8"?>
<mei xmlns="http://www.music-encoding.org/ns/mei">
  <meiHead>
    <fileDesc><titleStmt><title>Preludio Celta (MEI)</title><composer>Ejemplo MEI</composer></titleStmt></fileDesc>
  </meiHead>
  <music><body><mdiv><score><section>
    <measure n="1"><staff n="1"><layer n="1">
      <note pname="d" oct="4" dur="4"/>
      <note pname="f" oct="4" dur="4"/>
      <note pname="a" oct="4" dur="4"/>
      <note pname="g" oct="4" dur="4"/>
      <note pname="f" oct="4" dur="4"/>
      <note pname="e" oct="4" dur="4"/>
      <note pname="d" oct="4" dur="2"/>
    </layer></staff></measure>
  </section></score></mdiv></body></music>
</mei>"""
}
