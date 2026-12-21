package com.example.data

import android.content.Context
import android.util.Log
import com.example.model.CatalogGenre
import com.example.model.LessonCategory
import com.example.model.LessonNote
import com.example.model.MusicalNote
import com.example.model.PianoLayoutMath
import com.example.model.PianoLesson
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Almacenamiento local privado (filesDir) para las partituras importadas por el usuario
 * en formatos MusicXML, MEI, MIDI o JSON musical. Funciona tanto con cuenta Google como en modo invitado.
 */
class CustomSongStore(context: Context) {

    private val storageFile = File(context.applicationContext.filesDir, FILE_NAME)

    fun loadSongs(): List<PianoLesson> {
        if (!storageFile.exists()) return emptyList()
        return try {
            val raw = storageFile.readText(Charsets.UTF_8)
            val root = JSONArray(raw)
            val list = mutableListOf<PianoLesson>()
            for (i in 0 until root.length()) {
                val obj = root.optJSONObject(i) ?: continue
                val notesJson = obj.optJSONArray("notes") ?: continue
                val notes = mutableListOf<LessonNote>()
                for (nIdx in 0 until notesJson.length()) {
                    val nObj = notesJson.optJSONObject(nIdx) ?: continue
                    notes += LessonNote(
                        midiNote = nObj.optInt("midi", 60).coerceIn(MusicalNote.MIN_MIDI, MusicalNote.MAX_MIDI),
                        startBeat = nObj.optDouble("beat", 1.0).toFloat(),
                        durationBeats = nObj.optDouble("dur", 0.8).toFloat().coerceIn(0.15f, 8.0f),
                        finger = nObj.optInt("finger", 1).coerceIn(1, 5)
                    )
                }
                if (notes.isEmpty()) continue
                val minMidi = notes.minOf { it.midiNote }
                val maxMidi = notes.maxOf { it.midiNote }
                val startMidi = PianoLayoutMath.snapToWhiteKeyFloor((minMidi - 2).coerceAtLeast(MusicalNote.MIN_MIDI))
                val endMidi = PianoLayoutMath.snapToWhiteKeyCeil(
                    maxOf(maxMidi + 2, startMidi + 12).coerceAtMost(MusicalNote.MAX_MIDI)
                )
                val format = obj.optString("sourceFormat", "Partitura")
                val artist = obj.optString("artist", "Importada")
                list += PianoLesson(
                    id = obj.optString("id", "import_$i"),
                    title = obj.optString("title", "Partitura importada"),
                    subtitle = "$artist • $format (${notes.size} notas)",
                    category = LessonCategory.CATALOG,
                    difficulty = obj.optInt("difficulty", 2).coerceIn(1, 3),
                    bpm = obj.optInt("bpm", 100).coerceIn(40, 240),
                    visibleStartMidi = startMidi,
                    visibleEndMidi = endMidi,
                    notes = notes,
                    artist = artist,
                    catalogGenre = CatalogGenre.IMPORTED,
                    isFullArrangement = notes.size >= 40,
                    isImported = true,
                    sourceFormat = format
                )
            }
            list
        } catch (e: Exception) {
            Log.w(TAG, "No se pudieron cargar las partituras importadas: ${e.message}")
            emptyList()
        }
    }

    fun saveSongs(songs: List<PianoLesson>) {
        try {
            val array = JSONArray()
            songs.forEach { song ->
                val obj = JSONObject()
                obj.put("id", song.id)
                obj.put("title", song.title)
                obj.put("artist", song.artist)
                obj.put("bpm", song.bpm)
                obj.put("difficulty", song.difficulty)
                obj.put("sourceFormat", song.sourceFormat ?: "Partitura")
                val notesArray = JSONArray()
                song.notes.forEach { n ->
                    val nObj = JSONObject()
                    nObj.put("midi", n.midiNote)
                    nObj.put("beat", n.startBeat.toDouble())
                    nObj.put("dur", n.durationBeats.toDouble())
                    nObj.put("finger", n.finger)
                    notesArray.put(nObj)
                }
                obj.put("notes", notesArray)
                array.put(obj)
            }
            storageFile.writeText(array.toString(), Charsets.UTF_8)
        } catch (e: Exception) {
            Log.w(TAG, "Error guardando partituras importadas: ${e.message}")
        }
    }

    companion object {
        private const val TAG = "CustomSongStore"
        private const val FILE_NAME = "notaflow_imported_scores.json"
    }
}
