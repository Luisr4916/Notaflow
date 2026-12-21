package com.example.data

import android.content.Context
import com.example.model.Piano88Theory
import com.example.model.TranscribedNote
import com.example.model.TranscriptionEngineType
import com.example.model.TranscriptionSession
import com.example.model.TranscriptionSettings
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Almacenamiento local persistente para la última transcripción y los ajustes del estudio
 * (equivalente nativo en Android a localStorage para no perder trabajo al cerrar la app).
 */
class TranscriptionStore(context: Context) {

    private val file = File(context.applicationContext.filesDir, "last_transcription.json")

    fun loadLastSession(): TranscriptionSession {
        if (!file.exists()) return TranscriptionSession()
        return runCatching {
            val root = JSONObject(file.readText(Charsets.UTF_8))
            val settingsObj = root.optJSONObject("settings")
            val settings = if (settingsObj != null) {
                val engineName = settingsObj.optString("engineType", TranscriptionEngineType.BASIC_PITCH.name)
                val engineType = runCatching { TranscriptionEngineType.valueOf(engineName) }
                    .getOrDefault(TranscriptionEngineType.BASIC_PITCH)
                TranscriptionSettings(
                    engineType = engineType,
                    sensitivity = settingsObj.optDouble("sensitivity", 0.55).toFloat().coerceIn(0.15f, 0.90f),
                    minDurationMs = settingsObj.optInt("minDurationMs", 120).coerceIn(50, 500),
                    suppressOctaveHarmonics = settingsObj.optBoolean("suppressOctaveHarmonics", true),
                    bpm = settingsObj.optInt("bpm", 100).coerceIn(40, 220),
                    demucsServerUrl = settingsObj.optString("demucsServerUrl", "")
                )
            } else {
                TranscriptionSettings()
            }

            val notesArr = root.optJSONArray("notes")
            val notes = mutableListOf<TranscribedNote>()
            if (notesArr != null) {
                for (i in 0 until notesArr.length()) {
                    val obj = notesArr.optJSONObject(i) ?: continue
                    val midi = obj.optInt("midi", 60).coerceIn(Piano88Theory.MIN_MIDI, Piano88Theory.MAX_MIDI)
                    val startSec = obj.optDouble("startSec", 0.0).toFloat().coerceAtLeast(0f)
                    val durSec = obj.optDouble("durationSec", 0.25).toFloat().coerceAtLeast(0.05f)
                    val vel = obj.optDouble("velocity", 0.7).toFloat().coerceIn(0.1f, 1f)
                    val id = obj.optString("id").ifBlank { "restored_$i" }
                    notes.add(
                        TranscribedNote(
                            id = id,
                            midi = midi,
                            startSec = startSec,
                            durationSec = durSec,
                            velocity = vel
                        )
                    )
                }
            }

            TranscriptionSession(
                title = root.optString("title", "Transcripción en vivo"),
                sourceLabel = root.optString("sourceLabel", "Micrófono"),
                notes = notes.sortedWith(compareBy<TranscribedNote> { it.startSec }.thenBy { it.midi }),
                totalDurationSec = root.optDouble("totalDurationSec", 0.0).toFloat().coerceAtLeast(0f),
                settings = settings,
                updatedAtMs = root.optLong("updatedAtMs", System.currentTimeMillis())
            )
        }.getOrElse {
            TranscriptionSession()
        }
    }

    fun saveSession(session: TranscriptionSession) {
        runCatching {
            val root = JSONObject().apply {
                put("title", session.title)
                put("sourceLabel", session.sourceLabel)
                put("totalDurationSec", session.totalDurationSec.toDouble())
                put("updatedAtMs", System.currentTimeMillis())
                put(
                    "settings",
                    JSONObject().apply {
                        put("engineType", session.settings.engineType.name)
                        put("sensitivity", session.settings.sensitivity.toDouble())
                        put("minDurationMs", session.settings.minDurationMs)
                        put("suppressOctaveHarmonics", session.settings.suppressOctaveHarmonics)
                        put("bpm", session.settings.bpm)
                        put("demucsServerUrl", session.settings.demucsServerUrl)
                    }
                )
                val notesArr = JSONArray()
                for (n in session.notes) {
                    notesArr.put(
                        JSONObject().apply {
                            put("id", n.id)
                            put("midi", n.midi)
                            put("startSec", n.startSec.toDouble())
                            put("durationSec", n.durationSec.toDouble())
                            put("velocity", n.velocity.toDouble())
                        }
                    )
                }
                put("notes", notesArr)
            }
            file.writeText(root.toString(), Charsets.UTF_8)
        }
    }
}
