package com.example.data

import com.example.model.Piano88Theory
import com.example.model.SuggestedHand
import com.example.model.TranscribedNote
import java.io.ByteArrayOutputStream
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Exportador real de transcripciones de piano en tres formatos estándar:
 * 1. MIDI binario estándar (.mid, SMF Formato 0, 480 TPQN, tempo BPM real).
 * 2. MusicXML Partwise (.musicxml) cuantizado en 4/4 con pentagrama doble (Clave de Sol y Clave de Fa).
 * 3. Texto legible en notación española Do-Re-Mi (.txt) con tiempos y mano sugerida.
 */
object TranscriptionExporter {

    private const val MIDI_TPQN = 480

    fun exportMidiBytes(
        notes: List<TranscribedNote>,
        bpm: Int,
        title: String
    ): ByteArray {
        val safeBpm = bpm.coerceIn(40, 220)
        val microsPerQuarter = (60_000_000L / safeBpm.toLong()).toInt()

        data class MidiEvent(
            val tick: Long,
            val orderPriority: Int, // 0 = meta, 1 = NoteOff, 2 = NoteOn
            val payload: ByteArray
        )

        val events = mutableListOf<MidiEvent>()

        // Meta: Track Name
        val nameBytes = title.ifBlank { "NotaFlow Transcripcion" }.toByteArray(Charsets.UTF_8)
        events.add(
            MidiEvent(
                tick = 0L,
                orderPriority = 0,
                payload = byteArrayOf(0xFF.toByte(), 0x03, nameBytes.size.coerceAtMost(127).toByte()) +
                    nameBytes.take(127).toByteArray()
            )
        )
        // Meta: Set Tempo
        events.add(
            MidiEvent(
                tick = 0L,
                orderPriority = 0,
                payload = byteArrayOf(
                    0xFF.toByte(), 0x51, 0x03,
                    ((microsPerQuarter shr 16) and 0xFF).toByte(),
                    ((microsPerQuarter shr 8) and 0xFF).toByte(),
                    (microsPerQuarter and 0xFF).toByte()
                )
            )
        )
        // Meta: Time Signature 4/4
        events.add(
            MidiEvent(
                tick = 0L,
                orderPriority = 0,
                payload = byteArrayOf(0xFF.toByte(), 0x58, 0x04, 0x04, 0x02, 0x18, 0x08)
            )
        )
        // Program Change: Acoustic Grand Piano (0) en canal 0
        events.add(
            MidiEvent(
                tick = 0L,
                orderPriority = 0,
                payload = byteArrayOf(0xC0.toByte(), 0x00)
            )
        )

        val ticksPerSecond = (MIDI_TPQN * safeBpm) / 60.0
        for (note in notes) {
            val midi = note.midi.coerceIn(Piano88Theory.MIN_MIDI, Piano88Theory.MAX_MIDI)
            val startTick = max(0L, (note.startSec * ticksPerSecond).roundToInt().toLong())
            val durTicks = max(24L, (note.durationSec * ticksPerSecond).roundToInt().toLong())
            val vel = (note.velocity.coerceIn(0.15f, 1f) * 127f).roundToInt().coerceIn(20, 127)

            events.add(
                MidiEvent(
                    tick = startTick,
                    orderPriority = 2,
                    payload = byteArrayOf(0x90.toByte(), midi.toByte(), vel.toByte())
                )
            )
            events.add(
                MidiEvent(
                    tick = startTick + durTicks,
                    orderPriority = 1,
                    payload = byteArrayOf(0x80.toByte(), midi.toByte(), 0x40)
                )
            )
        }

        events.sortWith(compareBy<MidiEvent> { it.tick }.thenBy { it.orderPriority })

        val trackStream = ByteArrayOutputStream()
        var lastTick = 0L
        for (ev in events) {
            val delta = (ev.tick - lastTick).coerceAtLeast(0L)
            writeVlq(trackStream, delta)
            trackStream.write(ev.payload)
            lastTick = ev.tick
        }
        // End of Track
        writeVlq(trackStream, 0L)
        trackStream.write(byteArrayOf(0xFF.toByte(), 0x2F, 0x00))

        val trackBytes = trackStream.toByteArray()
        val midiOut = ByteArrayOutputStream()

        // MThd header (Format 0, 1 track, 480 TPQN)
        midiOut.write("MThd".toByteArray(Charsets.US_ASCII))
        writeInt32BE(midiOut, 6)
        writeInt16BE(midiOut, 0)
        writeInt16BE(midiOut, 1)
        writeInt16BE(midiOut, MIDI_TPQN)

        // MTrk chunk
        midiOut.write("MTrk".toByteArray(Charsets.US_ASCII))
        writeInt32BE(midiOut, trackBytes.size)
        midiOut.write(trackBytes)

        return midiOut.toByteArray()
    }

    /**
     * Genera MusicXML 3.1 Partwise válido en compás 4/4 con pentagrama doble (Sol = staff 1, Fa = staff 2),
     * cuantizado en semicorcheas (divisions = 4) según el tempo [bpm].
     */
    fun exportMusicXml(
        notes: List<TranscribedNote>,
        bpm: Int,
        title: String
    ): String {
        val safeBpm = bpm.coerceIn(40, 220)
        val divisions = 4 // 4 divisiones = 1 negra; 16 divisiones = 1 compás 4/4
        val measureSlots = 16
        val secondsPerSlot = 60.0 / (safeBpm * divisions)

        data class QuantNote(
            val midi: Int,
            val startSlot: Int,
            val durSlots: Int,
            val staff: Int // 1 = Sol (>= Do4), 2 = Fa (< Do4)
        )

        val quantized = notes.map { n ->
            val startSlot = max(0, (n.startSec / secondsPerSlot).roundToInt())
            val durSlots = (n.durationSec / secondsPerSlot).roundToInt().coerceIn(1, measureSlots)
            QuantNote(
                midi = n.midi.coerceIn(Piano88Theory.MIN_MIDI, Piano88Theory.MAX_MIDI),
                startSlot = startSlot,
                durSlots = durSlots,
                staff = if (n.midi >= 60) 1 else 2
            )
        }

        val lastSlot = quantized.maxOfOrNull { it.startSlot + it.durSlots } ?: measureSlots
        val totalMeasures = max(1, ((lastSlot + measureSlots - 1) / measureSlots))

        val safeTitle = escapeXml(title.ifBlank { "Transcripción de Piano" })
        val sb = StringBuilder(4096)
        sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
        sb.appendLine("""<!DOCTYPE score-partwise PUBLIC "-//Recordare//DTD MusicXML 3.1 Partwise//EN" "http://www.musicxml.org/dtds/partwise.dtd">""")
        sb.appendLine("""<score-partwise version="3.1">""")
        sb.appendLine("""  <work><work-title>$safeTitle</work-title></work>""")
        sb.appendLine("""  <identification><encoding><software>NotaFlow Transcriptor</software></encoding></identification>""")
        sb.appendLine("""  <part-list>""")
        sb.appendLine("""    <score-part id="P1"><part-name>Piano</part-name></score-part>""")
        sb.appendLine("""  </part-list>""")
        sb.appendLine("""  <part id="P1">""")

        for (m in 0 until totalMeasures) {
            val mStart = m * measureSlots
            val mEnd = mStart + measureSlots
            sb.appendLine("""    <measure number="${m + 1}">""")

            if (m == 0) {
                sb.appendLine("""      <attributes>""")
                sb.appendLine("""        <divisions>$divisions</divisions>""")
                sb.appendLine("""        <key><fifths>0</fifths></key>""")
                sb.appendLine("""        <time><beats>4</beats><beat-type>4</beat-type></time>""")
                sb.appendLine("""        <staves>2</staves>""")
                sb.appendLine("""        <clef number="1"><sign>G</sign><line>2</line></clef>""")
                sb.appendLine("""        <clef number="2"><sign>F</sign><line>4</line></clef>""")
                sb.appendLine("""      </attributes>""")
                sb.appendLine("""      <direction placement="above">""")
                sb.appendLine("""        <direction-type><metronome><beat-unit>quarter</beat-unit><per-minute>$safeBpm</per-minute></metronome></direction-type>""")
                sb.appendLine("""        <sound tempo="$safeBpm"/>""")
                sb.appendLine("""      </direction>""")
            }

            // Staff 1 (Mano derecha - Clave de Sol)
            writeStaffMeasureXml(
                sb = sb,
                staff = 1,
                voice = 1,
                measureStartSlot = mStart,
                measureSlots = measureSlots,
                notesInMeasure = quantized
                    .filter { it.staff == 1 && it.startSlot in mStart until mEnd }
                    .sortedWith(compareBy<QuantNote> { it.startSlot }.thenBy { it.midi })
                    .map { Triple(it.midi, it.startSlot - mStart, it.durSlots) }
            )

            // Retroceder un compás completo para escribir Staff 2 (Clave de Fa)
            sb.appendLine("""      <backup><duration>$measureSlots</duration></backup>""")

            writeStaffMeasureXml(
                sb = sb,
                staff = 2,
                voice = 2,
                measureStartSlot = mStart,
                measureSlots = measureSlots,
                notesInMeasure = quantized
                    .filter { it.staff == 2 && it.startSlot in mStart until mEnd }
                    .sortedWith(compareBy<QuantNote> { it.startSlot }.thenBy { it.midi })
                    .map { Triple(it.midi, it.startSlot - mStart, it.durSlots) }
            )

            sb.appendLine("""    </measure>""")
        }

        sb.appendLine("""  </part>""")
        sb.appendLine("""</score-partwise>""")
        return sb.toString()
    }

    private fun writeStaffMeasureXml(
        sb: StringBuilder,
        staff: Int,
        voice: Int,
        measureStartSlot: Int,
        measureSlots: Int,
        notesInMeasure: List<Triple<Int, Int, Int>> // (midi, relStart, dur)
    ) {
        if (notesInMeasure.isEmpty()) {
            sb.appendLine("""      <note><rest/><duration>$measureSlots</duration><voice>$voice</voice><type>whole</type><staff>$staff</staff></note>""")
            return
        }

        val byStart = notesInMeasure.groupBy { it.second }.toSortedMap()
        var cursor = 0

        val startKeys = byStart.keys.toList()
        for (idx in startKeys.indices) {
            val slot = startKeys[idx]
            if (slot > cursor) {
                writeRestXml(sb, slot - cursor, voice, staff)
                cursor = slot
            }
            val nextSlot = if (idx + 1 < startKeys.size) startKeys[idx + 1] else measureSlots
            val maxSlotDur = (nextSlot - slot).coerceAtLeast(1)
            val chordNotes = byStart[slot].orEmpty()
            val groupDur = chordNotes.maxOf { it.third }.coerceIn(1, maxSlotDur)
            val (xmlType, dotted) = durationSlotsToXmlType(groupDur)

            chordNotes.forEachIndexed { nIdx, (midi, _, _) ->
                val step = Piano88Theory.xmlStep(midi)
                val alter = Piano88Theory.xmlAlter(midi)
                val octave = Piano88Theory.octaveOf(midi)
                sb.appendLine("""      <note>""")
                if (nIdx > 0) sb.appendLine("""        <chord/>""")
                sb.appendLine("""        <pitch><step>$step</step>${if (alter != 0) "<alter>$alter</alter>" else ""}<octave>$octave</octave></pitch>""")
                sb.appendLine("""        <duration>$groupDur</duration>""")
                sb.appendLine("""        <voice>$voice</voice>""")
                sb.appendLine("""        <type>$xmlType</type>""")
                if (dotted) sb.appendLine("""        <dot/>""")
                sb.appendLine("""        <staff>$staff</staff>""")
                sb.appendLine("""      </note>""")
            }
            cursor += groupDur
        }

        if (cursor < measureSlots) {
            writeRestXml(sb, measureSlots - cursor, voice, staff)
        }
    }

    private fun writeRestXml(sb: StringBuilder, slots: Int, voice: Int, staff: Int) {
        var remaining = slots
        while (remaining > 0) {
            val chunk = when {
                remaining >= 16 -> 16
                remaining >= 8 -> 8
                remaining >= 4 -> 4
                remaining >= 2 -> 2
                else -> 1
            }
            val (type, _) = durationSlotsToXmlType(chunk)
            sb.appendLine("""      <note><rest/><duration>$chunk</duration><voice>$voice</voice><type>$type</type><staff>$staff</staff></note>""")
            remaining -= chunk
        }
    }

    private fun durationSlotsToXmlType(slots: Int): Pair<String, Boolean> {
        return when {
            slots >= 14 -> "whole" to false
            slots >= 11 -> "half" to true
            slots >= 7 -> "half" to false
            slots >= 5 -> "quarter" to true
            slots >= 3 -> "quarter" to false
            slots == 2 -> "eighth" to false
            else -> "16th" to false
        }
    }

    /**
     * Exporta la transcripción como texto claro en español (Do-Re-Mi con octava y mano sugerida).
     */
    fun exportDoReMiText(
        notes: List<TranscribedNote>,
        bpm: Int,
        title: String
    ): String {
        val sorted = notes.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi })
        val sb = StringBuilder()
        sb.appendLine("NotaFlow - Transcripción de Piano (Do-Re-Mi)")
        sb.appendLine("Título: ${title.ifBlank { "Sin título" }}")
        sb.appendLine("Tempo de referencia: $bpm BPM (4/4)")
        sb.appendLine("Total de notas: ${sorted.size}")
        sb.appendLine("Regla de mano sugerida: Izquierda < Do4 (MIDI 60), Derecha >= Do4")
        sb.appendLine("------------------------------------------------------------")
        sb.appendLine("Tiempo(s)  | Nota    | Amer | Duración | Intensidad | Mano")
        sb.appendLine("------------------------------------------------------------")
        for (n in sorted) {
            val timeStr = String.format(Locale.US, "%7.2fs", n.startSec)
            val durMs = (n.durationSec * 1000f).roundToInt()
            val velPct = (n.velocity * 100f).roundToInt()
            val hand = if (n.suggestedHand == SuggestedHand.LEFT) "Izquierda" else "Derecha"
            sb.appendLine(
                String.format(
                    Locale.US,
                    "%s | %-7s | %-4s | %5d ms | %8d%%  | %s",
                    timeStr,
                    n.spanishName,
                    n.americanName,
                    durMs,
                    velPct,
                    hand
                )
            )
        }
        return sb.toString()
    }

    private fun writeVlq(out: ByteArrayOutputStream, value: Long) {
        var v = value.coerceAtLeast(0L)
        var buffer = (v and 0x7FL).toInt()
        v = v ushr 7
        while (v > 0L) {
            buffer = (buffer shl 8) or ((v and 0x7FL).toInt() or 0x80)
            v = v ushr 7
        }
        while (true) {
            out.write(buffer and 0xFF)
            if ((buffer and 0x80) != 0) {
                buffer = buffer ushr 8
            } else {
                break
            }
        }
    }

    private fun writeInt32BE(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 24) and 0xFF)
        out.write((value ushr 16) and 0xFF)
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun writeInt16BE(out: ByteArrayOutputStream, value: Int) {
        out.write((value ushr 8) and 0xFF)
        out.write(value and 0xFF)
    }

    private fun escapeXml(input: String): String = input
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
}
