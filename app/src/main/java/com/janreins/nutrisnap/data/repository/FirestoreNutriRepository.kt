package com.janreins.nutrisnap.data.repository

import android.content.Context
import com.janreins.nutrisnap.R
import com.janreins.nutrisnap.data.firebase.OperationType
import com.janreins.nutrisnap.data.firebase.handleFirestoreError
import com.janreins.nutrisnap.data.model.FavoriteMeal
import com.janreins.nutrisnap.data.model.MacroGoals
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.MealValidation
import com.janreins.nutrisnap.data.model.WaterLog
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await

/**
 * Cloud-backed Firestore repository for NutriSnap using the provisioned custom database ID.
 * All documents live under /users/{uid}/... with strict input validation and Result<T> mutations.
 */
class FirestoreNutriRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth = Firebase.auth
) : NutriDataSource {
    constructor(context: Context) : this(
        resolveFirestoreInstance(context.applicationContext)
    )

    companion object {
        private fun resolveFirestoreInstance(context: Context): FirebaseFirestore {
            val dbId = runCatching {
                context.getString(R.string.firestore_database_id).trim()
            }.getOrDefault("")
            return if (dbId.isBlank() || dbId == "(default)") {
                FirebaseFirestore.getInstance()
            } else {
                FirebaseFirestore.getInstance(dbId)
            }
        }
    }

    private fun requireAuthenticatedUid(expectedUid: String): String {
        val currentUid = auth.currentUser?.uid
            ?: throw IllegalStateException("User must be signed in with Google before accessing Firestore.")
        check(currentUid == expectedUid) {
            "Signed-in user changed; refusing cross-user Firestore operation."
        }
        return currentUid
    }

    private fun mealsCollection(userId: String) =
        db.collection("users").document(userId).collection("meals")

    private fun favoritesCollection(userId: String) =
        db.collection("users").document(userId).collection("favorites")

    private fun waterCollection(userId: String) =
        db.collection("users").document(userId).collection("water")

    private fun goalsDocument(userId: String) =
        db.collection("users").document(userId).collection("settings").document("goals")

    // ==========================================
    // REALTIME STREAMS
    // ==========================================

    override fun observeMealsInRange(userId: String, startMillis: Long, endMillis: Long): Flow<List<MealRecord>> = flow {
        requireAuthenticatedUid(userId)
        val path = "users/$userId/meals"
        emitAll(
            mealsCollection(userId)
                .whereGreaterThanOrEqualTo("timestamp", startMillis)
                .whereLessThanOrEqualTo("timestamp", endMillis)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        MealRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    override fun observeRecentMeals(userId: String, limit: Long): Flow<List<MealRecord>> = flow {
        requireAuthenticatedUid(userId)
        val path = "users/$userId/meals"
        emitAll(
            mealsCollection(userId)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .limit(limit)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        MealRecord::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    override fun observeFavorites(userId: String): Flow<List<FavoriteMeal>> = flow {
        requireAuthenticatedUid(userId)
        val path = "users/$userId/favorites"
        emitAll(
            favoritesCollection(userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        FavoriteMeal::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    override fun observeWaterForDate(userId: String, dateKey: String): Flow<Int> = flow {
        requireAuthenticatedUid(userId)
        val path = "users/$userId/water/$dateKey"
        emitAll(
            waterCollection(userId).document(dateKey)
                .snapshots()
                .map { snapshot ->
                    if (!snapshot.exists()) 0
                    else (snapshot.getLong("amountMl") ?: 0L).toInt().coerceIn(0, 20_000)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, userId)
                }
        )
    }

    override fun observeWaterLogsInRange(userId: String, startDateKey: String, endDateKey: String): Flow<List<WaterLog>> = flow {
        requireAuthenticatedUid(userId)
        val path = "users/$userId/water"
        emitAll(
            waterCollection(userId)
                .whereGreaterThanOrEqualTo("dateKey", startDateKey)
                .whereLessThanOrEqualTo("dateKey", endDateKey)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObjects(
                        WaterLog::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    )
                }
                .catch { error ->
                    handleFlowError(error, OperationType.LIST, path, userId)
                }
        )
    }

    override fun observeMacroGoals(userId: String): Flow<MacroGoals> = flow {
        requireAuthenticatedUid(userId)
        val path = "users/$userId/settings/goals"
        emitAll(
            goalsDocument(userId)
                .snapshots()
                .map { snapshot ->
                    snapshot.toObject(
                        MacroGoals::class.java,
                        DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
                    ) ?: MacroGoals(userId = userId)
                }
                .catch { error ->
                    handleFlowError(error, OperationType.GET, path, userId)
                }
        )
    }

    private fun handleFlowError(
        error: Throwable,
        operationType: OperationType,
        path: String,
        expectedUid: String
    ): Nothing {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) {
            throw error
        }
        val exceptionToLog = firestoreError ?: (error as? Exception)
        if (exceptionToLog != null && auth.currentUser?.uid == expectedUid) {
            handleFirestoreError(exceptionToLog, operationType, path)
        }
        throw error
    }

    // ==========================================
    // ONE-SHOT READS (BACKUP EXPORT)
    // ==========================================

    override suspend fun getAllMealsOnce(userId: String): Result<List<MealRecord>> {
        val path = "users/$userId/meals"
        return try {
            requireAuthenticatedUid(userId)
            val snapshot = mealsCollection(userId)
                .orderBy("timestamp", Query.Direction.DESCENDING)
                .get()
                .await()
            val items = snapshot.toObjects(
                MealRecord::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun getAllFavoritesOnce(userId: String): Result<List<FavoriteMeal>> {
        val path = "users/$userId/favorites"
        return try {
            requireAuthenticatedUid(userId)
            val snapshot = favoritesCollection(userId)
                .orderBy("createdAt", Query.Direction.DESCENDING)
                .get()
                .await()
            val items = snapshot.toObjects(
                FavoriteMeal::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            )
            Result.success(items)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.LIST, path)
            Result.failure(e)
        }
    }

    override suspend fun getMacroGoalsOnce(userId: String): Result<MacroGoals> {
        val path = "users/$userId/settings/goals"
        return try {
            requireAuthenticatedUid(userId)
            val snapshot = goalsDocument(userId).get().await()
            val goals = snapshot.toObject(
                MacroGoals::class.java,
                DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
            ) ?: MacroGoals(userId = userId)
            Result.success(goals)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.GET, path)
            Result.failure(e)
        }
    }

    // ==========================================
    // MUTATIONS (Result<T> WITH STRICT RULE PARITY)
    // ==========================================

    override suspend fun addMeal(userId: String, meal: MealRecord): Result<String> {
        var docPath = "users/$userId/meals"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = mealsCollection(uid).document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "mealName" to MealValidation.sanitizeMealName(meal.mealName),
                "calories" to meal.calories.coerceIn(0, 25_000),
                "proteinGrams" to meal.proteinGrams.coerceIn(0.0, 1000.0),
                "carbsGrams" to meal.carbsGrams.coerceIn(0.0, 2000.0),
                "fatsGrams" to meal.fatsGrams.coerceIn(0.0, 1000.0),
                "fiberGrams" to meal.fiberGrams.coerceIn(0.0, 500.0),
                "sugarGrams" to meal.sugarGrams.coerceIn(0.0, 1000.0),
                "mealType" to MealValidation.normalizeMealType(meal.mealType),
                "timestamp" to meal.timestamp.coerceAtLeast(0L),
                "localImagePath" to meal.localImagePath.take(500),
                "notes" to MealValidation.sanitizeNotes(meal.notes),
                "aiEstimated" to meal.aiEstimated,
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun updateMeal(
        userId: String,
        mealId: String,
        mealName: String,
        calories: Int,
        proteinGrams: Double,
        carbsGrams: Double,
        fatsGrams: Double,
        fiberGrams: Double,
        sugarGrams: Double,
        mealType: String,
        notes: String
    ): Result<Unit> {
        val docPath = "users/$userId/meals/$mealId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            require(mealId.isNotBlank()) { "Meal ID must not be blank for update" }
            val docRef = mealsCollection(uid).document(mealId)
            val updates = mapOf(
                "mealName" to MealValidation.sanitizeMealName(mealName),
                "calories" to calories.coerceIn(0, 25_000),
                "proteinGrams" to proteinGrams.coerceIn(0.0, 1000.0),
                "carbsGrams" to carbsGrams.coerceIn(0.0, 2000.0),
                "fatsGrams" to fatsGrams.coerceIn(0.0, 1000.0),
                "fiberGrams" to fiberGrams.coerceIn(0.0, 500.0),
                "sugarGrams" to sugarGrams.coerceIn(0.0, 1000.0),
                "mealType" to MealValidation.normalizeMealType(mealType),
                "notes" to MealValidation.sanitizeNotes(notes),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.update(updates).await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.UPDATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteMeal(userId: String, mealId: String): Result<Unit> {
        val docPath = "users/$userId/meals/$mealId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            require(mealId.isNotBlank()) { "Meal ID must not be blank for delete" }
            mealsCollection(uid).document(mealId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun addFavorite(userId: String, favorite: FavoriteMeal): Result<String> {
        var docPath = "users/$userId/favorites"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = favoritesCollection(uid).document()
            docPath = docRef.path

            val payload = mapOf(
                "userId" to uid,
                "mealName" to MealValidation.sanitizeMealName(favorite.mealName),
                "calories" to favorite.calories.coerceIn(0, 25_000),
                "proteinGrams" to favorite.proteinGrams.coerceIn(0.0, 1000.0),
                "carbsGrams" to favorite.carbsGrams.coerceIn(0.0, 2000.0),
                "fatsGrams" to favorite.fatsGrams.coerceIn(0.0, 1000.0),
                "fiberGrams" to favorite.fiberGrams.coerceIn(0.0, 500.0),
                "sugarGrams" to favorite.sugarGrams.coerceIn(0.0, 1000.0),
                "mealType" to MealValidation.normalizeMealType(favorite.mealType),
                "notes" to MealValidation.sanitizeNotes(favorite.notes),
                "createdAt" to FieldValue.serverTimestamp(),
                "updatedAt" to FieldValue.serverTimestamp()
            )
            docRef.set(payload).await()
            Result.success(docRef.id)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.CREATE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun deleteFavorite(userId: String, favoriteId: String): Result<Unit> {
        val docPath = "users/$userId/favorites/$favoriteId"
        return try {
            val uid = requireAuthenticatedUid(userId)
            require(favoriteId.isNotBlank()) { "Favorite ID must not be blank for delete" }
            favoritesCollection(uid).document(favoriteId).delete().await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.DELETE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun adjustWaterIntake(userId: String, dateKey: String, deltaMl: Int): Result<Int> {
        val docPath = "users/$userId/water/$dateKey"
        return try {
            val uid = requireAuthenticatedUid(userId)
            require(dateKey.matches(Regex("^[0-9]{4}-[0-9]{2}-[0-9]{2}$"))) { "Invalid dateKey format" }
            val docRef = waterCollection(uid).document(dateKey)
            val newTotal = db.runTransaction { tx ->
                val snap = tx.get(docRef)
                val current = if (snap.exists()) (snap.getLong("amountMl") ?: 0L).toInt() else 0
                val updated = (current + deltaMl).coerceIn(0, 20_000)
                if (snap.exists()) {
                    tx.update(
                        docRef,
                        mapOf(
                            "amountMl" to updated,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.set(
                        docRef,
                        mapOf(
                            "userId" to uid,
                            "dateKey" to dateKey,
                            "amountMl" to updated,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                updated
            }.await()
            Result.success(newTotal)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun saveMacroGoals(
        userId: String,
        targetCalories: Int,
        targetProtein: Double,
        targetCarbs: Double,
        targetFats: Double,
        targetWaterMl: Int
    ): Result<Unit> {
        val docPath = "users/$userId/settings/goals"
        return try {
            val uid = requireAuthenticatedUid(userId)
            val docRef = goalsDocument(uid)
            val safeCals = targetCalories.coerceIn(500, 15_000)
            val safeProtein = targetProtein.coerceIn(10.0, 800.0)
            val safeCarbs = targetCarbs.coerceIn(0.0, 1500.0)
            val safeFats = targetFats.coerceIn(5.0, 600.0)
            val safeWater = targetWaterMl.coerceIn(250, 15_000)

            db.runTransaction { tx ->
                val snap = tx.get(docRef)
                if (snap.exists()) {
                    tx.update(
                        docRef,
                        mapOf(
                            "targetCalories" to safeCals,
                            "targetProtein" to safeProtein,
                            "targetCarbs" to safeCarbs,
                            "targetFats" to safeFats,
                            "targetWaterMl" to safeWater,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    tx.set(
                        docRef,
                        mapOf(
                            "userId" to uid,
                            "targetCalories" to safeCals,
                            "targetProtein" to safeProtein,
                            "targetCarbs" to safeCarbs,
                            "targetFats" to safeFats,
                            "targetWaterMl" to safeWater,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, docPath)
            Result.failure(e)
        }
    }

    override suspend fun importBackupData(
        userId: String,
        goals: MacroGoals,
        meals: List<MealRecord>
    ): Result<Unit> {
        val basePath = "users/$userId"
        return try {
            val uid = requireAuthenticatedUid(userId)

            // Save goals first
            saveMacroGoals(
                userId = uid,
                targetCalories = goals.targetCalories,
                targetProtein = goals.targetProtein,
                targetCarbs = goals.targetCarbs,
                targetFats = goals.targetFats,
                targetWaterMl = goals.targetWaterMl
            ).getOrThrow()

            // Clear existing meals in batches of 400
            val existingMeals = mealsCollection(uid).get().await().documents
            existingMeals.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { batch.delete(it.reference) }
                batch.commit().await()
            }

            // Insert imported meals in batches of 400
            meals.chunked(400).forEach { chunk ->
                val batch = db.batch()
                chunk.forEach { meal ->
                    val docRef = mealsCollection(uid).document()
                    batch.set(
                        docRef,
                        mapOf(
                            "userId" to uid,
                            "mealName" to MealValidation.sanitizeMealName(meal.mealName),
                            "calories" to meal.calories.coerceIn(0, 25_000),
                            "proteinGrams" to meal.proteinGrams.coerceIn(0.0, 1000.0),
                            "carbsGrams" to meal.carbsGrams.coerceIn(0.0, 2000.0),
                            "fatsGrams" to meal.fatsGrams.coerceIn(0.0, 1000.0),
                            "fiberGrams" to meal.fiberGrams.coerceIn(0.0, 500.0),
                            "sugarGrams" to meal.sugarGrams.coerceIn(0.0, 1000.0),
                            "mealType" to MealValidation.normalizeMealType(meal.mealType),
                            "timestamp" to meal.timestamp.coerceAtLeast(0L),
                            "localImagePath" to "",
                            "notes" to MealValidation.sanitizeNotes(meal.notes),
                            "aiEstimated" to meal.aiEstimated,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
                batch.commit().await()
            }
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, basePath)
            Result.failure(e)
        }
    }
}
