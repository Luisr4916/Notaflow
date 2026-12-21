package com.example.data

import android.content.Context
import androidx.annotation.Keep
import com.example.R
import com.google.firebase.Firebase
import com.google.firebase.Timestamp
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

@Keep
@IgnoreExtraProperties
data class UserCalibrationProfile(
    @DocumentId val id: String = "",
    val userId: String = "",
    val displayName: String = "Pianista",
    val noiseGateRms: Double = 0.025,
    val stabilityFrames: Int = 3,
    val touchSynthEnabled: Boolean = true,
    val microphoneEnabled: Boolean = true,
    val totalXp: Int = 0,
    val bestStreak: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class LessonProgressRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val lessonId: String = "",
    val bestAccuracy: Int = 0,
    val stars: Int = 0,
    val completions: Int = 0,
    val bestStreak: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val lastPlayedAt: Timestamp? = null
)

/**
 * Repositorio autenticado en Cloud Firestore (usando el ID de base de datos nombrada)
 * para sincronizar calibración del micrófono y progreso/estrellas por lección del usuario.
 */
class CloudProgressRepository(
    private val db: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val auth = Firebase.auth

    private fun requireUserId(): String {
        val uid = auth.currentUser?.uid
        if (uid.isNullOrBlank()) {
            throw IllegalStateException("El usuario debe iniciar sesión con Google antes de acceder a Firestore.")
        }
        return uid
    }

    fun observeUserProfile(): Flow<UserCalibrationProfile?> = flow {
        val uid = requireUserId()
        val path = "users/$uid"
        emitAll(
            db.collection("users").document(uid)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) null
                    else snapshot.toObject(
                        UserCalibrationProfile::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.GET, path)
                    }
                    throw error
                }
        )
    }

    fun observeLessonProgress(): Flow<Map<String, LessonProgressRecord>> = flow {
        val uid = requireUserId()
        val path = "users/$uid/lessonProgress"
        emitAll(
            db.collection("users").document(uid).collection("lessonProgress")
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        LessonProgressRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ).associateBy { it.lessonId.ifBlank { it.id } }
                }
                .catch { error ->
                    val firestoreError = generateSequence(error) { it.cause }
                        .filterIsInstance<FirebaseFirestoreException>()
                        .firstOrNull()
                    if (firestoreError == null && error is CancellationException) throw error
                    val exceptionToLog = firestoreError ?: (error as? Exception)
                    if (exceptionToLog != null && auth.currentUser?.uid == uid) {
                        handleFirestoreError(exceptionToLog, OperationType.LIST, path)
                    }
                    throw error
                }
        )
    }

    suspend fun ensureUserProfileExists(displayName: String?): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val safeName = (displayName?.trim().takeIf { !it.isNullOrBlank() } ?: "Pianista").take(80)
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (!existing.exists()) {
                val payload = mapOf(
                    "userId" to uid,
                    "displayName" to safeName,
                    "noiseGateRms" to 0.025,
                    "stabilityFrames" to 3,
                    "touchSynthEnabled" to true,
                    "microphoneEnabled" to true,
                    "totalXp" to 0,
                    "bestStreak" to 0,
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                docRef.set(payload).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun saveCalibrationSettings(
        noiseGateRms: Float,
        stabilityFrames: Int,
        touchSynthEnabled: Boolean,
        microphoneEnabled: Boolean,
        fallbackDisplayName: String?
    ): Result<Unit> {
        var docPath = "users/unauthenticated"
        return try {
            val uid = requireUserId()
            val clampedRms = noiseGateRms.toDouble().coerceIn(0.004, 0.25)
            val clampedFrames = stabilityFrames.coerceIn(2, 5)
            val docRef = db.collection("users").document(uid)
            docPath = docRef.path
            val existing = docRef.get().await()
            if (existing.exists()) {
                docRef.update(
                    mapOf(
                        "noiseGateRms" to clampedRms,
                        "stabilityFrames" to clampedFrames,
                        "touchSynthEnabled" to touchSynthEnabled,
                        "microphoneEnabled" to microphoneEnabled,
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val safeName = (fallbackDisplayName?.trim().takeIf { !it.isNullOrBlank() } ?: "Pianista").take(80)
                docRef.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "noiseGateRms" to clampedRms,
                        "stabilityFrames" to clampedFrames,
                        "touchSynthEnabled" to touchSynthEnabled,
                        "microphoneEnabled" to microphoneEnabled,
                        "totalXp" to 0,
                        "bestStreak" to 0,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    suspend fun recordLessonCompletion(
        lessonId: String,
        accuracyPercent: Int,
        starsEarned: Int,
        bestRunStreak: Int,
        xpEarned: Int,
        fallbackDisplayName: String?
    ): Result<Unit> {
        var docPath = "users/unauthenticated/lessonProgress/$lessonId"
        return try {
            val uid = requireUserId()
            require(lessonId.isNotBlank() && lessonId.length <= 128) { "ID de lección inválido" }
            val safeAccuracy = accuracyPercent.coerceIn(0, 100)
            val safeStars = starsEarned.coerceIn(0, 3)
            val safeStreak = bestRunStreak.coerceIn(0, 10000)
            val safeXp = xpEarned.coerceIn(0, 5000)

            val progressRef = db.collection("users")
                .document(uid)
                .collection("lessonProgress")
                .document(lessonId)
            docPath = progressRef.path

            val existingProgress = progressRef.get().await()
            if (existingProgress.exists()) {
                val prevData = existingProgress.data ?: emptyMap()
                val prevBestAcc = (prevData["bestAccuracy"] as? Number)?.toInt() ?: 0
                val prevStars = (prevData["stars"] as? Number)?.toInt() ?: 0
                val prevCompletions = (prevData["completions"] as? Number)?.toInt() ?: 0
                val prevStreak = (prevData["bestStreak"] as? Number)?.toInt() ?: 0

                progressRef.update(
                    mapOf(
                        "bestAccuracy" to maxOf(prevBestAcc, safeAccuracy),
                        "stars" to maxOf(prevStars, safeStars),
                        "completions" to (prevCompletions + 1).coerceAtMost(100000),
                        "bestStreak" to maxOf(prevStreak, safeStreak),
                        "lastPlayedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                progressRef.set(
                    mapOf(
                        "userId" to uid,
                        "lessonId" to lessonId,
                        "bestAccuracy" to safeAccuracy,
                        "stars" to safeStars,
                        "completions" to 1,
                        "bestStreak" to safeStreak,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "lastPlayedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            // Actualizar XP total y mejor racha en /users/{uid}
            val userRef = db.collection("users").document(uid)
            docPath = userRef.path
            val userSnap = userRef.get().await()
            val safeName = (fallbackDisplayName?.trim().takeIf { !it.isNullOrBlank() } ?: "Pianista").take(80)
            if (userSnap.exists()) {
                val userData = userSnap.data ?: emptyMap()
                val currentXp = (userData["totalXp"] as? Number)?.toInt() ?: 0
                val currentBestStreak = (userData["bestStreak"] as? Number)?.toInt() ?: 0
                userRef.update(
                    mapOf(
                        "displayName" to safeName,
                        "totalXp" to (currentXp + safeXp).coerceAtMost(10_000_000),
                        "bestStreak" to maxOf(currentBestStreak, safeStreak).coerceAtMost(100_000),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                userRef.set(
                    mapOf(
                        "userId" to uid,
                        "displayName" to safeName,
                        "noiseGateRms" to 0.025,
                        "stabilityFrames" to 3,
                        "touchSynthEnabled" to true,
                        "microphoneEnabled" to true,
                        "totalXp" to safeXp,
                        "bestStreak" to safeStreak,
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }
}
