package com.janreins.nutrisnap.data.repository

import com.janreins.nutrisnap.data.model.FavoriteMeal
import com.janreins.nutrisnap.data.model.MacroGoals
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.MealValidation
import com.janreins.nutrisnap.data.model.WaterLog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/**
 * Durable on-device implementation of [NutriDataSource] backed by atomic JSON persistence.
 * Enables immediate personal testing without requiring Firebase setup, while sharing the exact
 * same domain contract as [FirestoreNutriRepository].
 */
class LocalNutriDataSource(
    private val storageFile: File
) : NutriDataSource {

    private val mutex = Mutex()
    private val mealsFlow = MutableStateFlow<List<MealRecord>>(emptyList())
    private val favoritesFlow = MutableStateFlow<List<FavoriteMeal>>(emptyList())
    private val waterFlow = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val goalsFlow = MutableStateFlow(MacroGoals(userId = LOCAL_USER_ID))

    init {
        loadFromDisk()
    }

    override fun observeMealsInRange(userId: String, startMillis: Long, endMillis: Long): Flow<List<MealRecord>> =
        mealsFlow.map { list ->
            list.filter { it.timestamp in startMillis..endMillis }
                .sortedByDescending { it.timestamp }
        }

    override fun observeRecentMeals(userId: String, limit: Long): Flow<List<MealRecord>> =
        mealsFlow.map { list ->
            list.sortedByDescending { it.timestamp }.take(limit.toInt().coerceAtLeast(0))
        }

    override fun observeFavorites(userId: String): Flow<List<FavoriteMeal>> = favoritesFlow

    override fun observeWaterForDate(userId: String, dateKey: String): Flow<Int> =
        waterFlow.map { map -> map[dateKey] ?: 0 }

    override fun observeWaterLogsInRange(
        userId: String,
        startDateKey: String,
        endDateKey: String
    ): Flow<List<WaterLog>> =
        waterFlow.map { map ->
            map.filterKeys { it in startDateKey..endDateKey }
                .map { (key, amount) ->
                    WaterLog(id = key, userId = userId, dateKey = key, amountMl = amount)
                }
        }

    override fun observeMacroGoals(userId: String): Flow<MacroGoals> = goalsFlow

    override suspend fun getAllMealsOnce(userId: String): Result<List<MealRecord>> =
        Result.success(mealsFlow.value.sortedByDescending { it.timestamp })

    override suspend fun getAllFavoritesOnce(userId: String): Result<List<FavoriteMeal>> =
        Result.success(favoritesFlow.value)

    override suspend fun getMacroGoalsOnce(userId: String): Result<MacroGoals> =
        Result.success(goalsFlow.value)

    override suspend fun addMeal(userId: String, meal: MealRecord): Result<String> = mutex.withLock {
        val id = UUID.randomUUID().toString()
        val sanitized = meal.copy(
            id = id,
            userId = userId,
            mealName = MealValidation.sanitizeMealName(meal.mealName),
            calories = meal.calories.coerceIn(0, 25_000),
            proteinGrams = meal.proteinGrams.coerceIn(0.0, 1000.0),
            carbsGrams = meal.carbsGrams.coerceIn(0.0, 2000.0),
            fatsGrams = meal.fatsGrams.coerceIn(0.0, 1000.0),
            fiberGrams = meal.fiberGrams.coerceIn(0.0, 500.0),
            sugarGrams = meal.sugarGrams.coerceIn(0.0, 1000.0),
            mealType = MealValidation.normalizeMealType(meal.mealType),
            timestamp = meal.timestamp.coerceAtLeast(0L),
            localImagePath = meal.localImagePath.take(500),
            notes = MealValidation.sanitizeNotes(meal.notes)
        )
        mealsFlow.value = mealsFlow.value + sanitized
        persistToDisk()
        Result.success(id)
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
    ): Result<Unit> = mutex.withLock {
        mealsFlow.value = mealsFlow.value.map { existing ->
            if (existing.id == mealId) {
                existing.copy(
                    mealName = MealValidation.sanitizeMealName(mealName),
                    calories = calories.coerceIn(0, 25_000),
                    proteinGrams = proteinGrams.coerceIn(0.0, 1000.0),
                    carbsGrams = carbsGrams.coerceIn(0.0, 2000.0),
                    fatsGrams = fatsGrams.coerceIn(0.0, 1000.0),
                    fiberGrams = fiberGrams.coerceIn(0.0, 500.0),
                    sugarGrams = sugarGrams.coerceIn(0.0, 1000.0),
                    mealType = MealValidation.normalizeMealType(mealType),
                    notes = MealValidation.sanitizeNotes(notes)
                )
            } else {
                existing
            }
        }
        persistToDisk()
        Result.success(Unit)
    }

    override suspend fun deleteMeal(userId: String, mealId: String): Result<Unit> = mutex.withLock {
        mealsFlow.value = mealsFlow.value.filterNot { it.id == mealId }
        persistToDisk()
        Result.success(Unit)
    }

    override suspend fun addFavorite(userId: String, favorite: FavoriteMeal): Result<String> = mutex.withLock {
        val id = UUID.randomUUID().toString()
        val sanitized = favorite.copy(
            id = id,
            userId = userId,
            mealName = MealValidation.sanitizeMealName(favorite.mealName),
            calories = favorite.calories.coerceIn(0, 25_000),
            proteinGrams = favorite.proteinGrams.coerceIn(0.0, 1000.0),
            carbsGrams = favorite.carbsGrams.coerceIn(0.0, 2000.0),
            fatsGrams = favorite.fatsGrams.coerceIn(0.0, 1000.0),
            fiberGrams = favorite.fiberGrams.coerceIn(0.0, 500.0),
            sugarGrams = favorite.sugarGrams.coerceIn(0.0, 1000.0),
            mealType = MealValidation.normalizeMealType(favorite.mealType),
            notes = MealValidation.sanitizeNotes(favorite.notes)
        )
        favoritesFlow.value = listOf(sanitized) + favoritesFlow.value
        persistToDisk()
        Result.success(id)
    }

    override suspend fun deleteFavorite(userId: String, favoriteId: String): Result<Unit> = mutex.withLock {
        favoritesFlow.value = favoritesFlow.value.filterNot { it.id == favoriteId }
        persistToDisk()
        Result.success(Unit)
    }

    override suspend fun adjustWaterIntake(userId: String, dateKey: String, deltaMl: Int): Result<Int> = mutex.withLock {
        val current = waterFlow.value[dateKey] ?: 0
        val updated = (current + deltaMl).coerceIn(0, 20_000)
        waterFlow.value = waterFlow.value + (dateKey to updated)
        persistToDisk()
        Result.success(updated)
    }

    override suspend fun saveMacroGoals(
        userId: String,
        targetCalories: Int,
        targetProtein: Double,
        targetCarbs: Double,
        targetFats: Double,
        targetWaterMl: Int
    ): Result<Unit> = mutex.withLock {
        goalsFlow.value = MacroGoals(
            userId = userId,
            targetCalories = targetCalories.coerceIn(500, 15_000),
            targetProtein = targetProtein.coerceIn(10.0, 800.0),
            targetCarbs = targetCarbs.coerceIn(0.0, 1500.0),
            targetFats = targetFats.coerceIn(5.0, 600.0),
            targetWaterMl = targetWaterMl.coerceIn(250, 15_000)
        )
        persistToDisk()
        Result.success(Unit)
    }

    override suspend fun importBackupData(
        userId: String,
        goals: MacroGoals,
        meals: List<MealRecord>
    ): Result<Unit> = mutex.withLock {
        goalsFlow.value = goals.copy(userId = userId)
        mealsFlow.value = meals.map { meal ->
            meal.copy(
                id = UUID.randomUUID().toString(),
                userId = userId,
                mealName = MealValidation.sanitizeMealName(meal.mealName),
                mealType = MealValidation.normalizeMealType(meal.mealType),
                notes = MealValidation.sanitizeNotes(meal.notes)
            )
        }
        persistToDisk()
        Result.success(Unit)
    }

    private fun loadFromDisk() {
        if (!storageFile.exists()) return
        try {
            val raw = storageFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return
            val root = JSONObject(raw)

            root.optJSONObject("goals")?.let { g ->
                goalsFlow.value = MacroGoals(
                    userId = LOCAL_USER_ID,
                    targetCalories = g.optInt("targetCalories", 2000).coerceIn(500, 15_000),
                    targetProtein = g.optDouble("targetProtein", 150.0).coerceIn(10.0, 800.0),
                    targetCarbs = g.optDouble("targetCarbs", 200.0).coerceIn(0.0, 1500.0),
                    targetFats = g.optDouble("targetFats", 65.0).coerceIn(5.0, 600.0),
                    targetWaterMl = g.optInt("targetWaterMl", 2500).coerceIn(250, 15_000)
                )
            }

            val loadedMeals = mutableListOf<MealRecord>()
            root.optJSONArray("meals")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    loadedMeals.add(
                        MealRecord(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            userId = LOCAL_USER_ID,
                            mealName = obj.optString("mealName", "Logged Meal"),
                            calories = obj.optInt("calories", 0),
                            proteinGrams = obj.optDouble("proteinGrams", 0.0),
                            carbsGrams = obj.optDouble("carbsGrams", 0.0),
                            fatsGrams = obj.optDouble("fatsGrams", 0.0),
                            fiberGrams = obj.optDouble("fiberGrams", 0.0),
                            sugarGrams = obj.optDouble("sugarGrams", 0.0),
                            mealType = obj.optString("mealType", "Meal"),
                            timestamp = obj.optLong("timestamp", 0L),
                            localImagePath = obj.optString("localImagePath", ""),
                            notes = obj.optString("notes", ""),
                            aiEstimated = obj.optBoolean("aiEstimated", false)
                        )
                    )
                }
            }
            mealsFlow.value = loadedMeals

            val loadedFavorites = mutableListOf<FavoriteMeal>()
            root.optJSONArray("favorites")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    loadedFavorites.add(
                        FavoriteMeal(
                            id = obj.optString("id", UUID.randomUUID().toString()),
                            userId = LOCAL_USER_ID,
                            mealName = obj.optString("mealName", "Favorite Meal"),
                            calories = obj.optInt("calories", 0),
                            proteinGrams = obj.optDouble("proteinGrams", 0.0),
                            carbsGrams = obj.optDouble("carbsGrams", 0.0),
                            fatsGrams = obj.optDouble("fatsGrams", 0.0),
                            fiberGrams = obj.optDouble("fiberGrams", 0.0),
                            sugarGrams = obj.optDouble("sugarGrams", 0.0),
                            mealType = obj.optString("mealType", "Meal"),
                            notes = obj.optString("notes", "")
                        )
                    )
                }
            }
            favoritesFlow.value = loadedFavorites

            val loadedWater = mutableMapOf<String, Int>()
            root.optJSONObject("water")?.let { wObj ->
                val keys = wObj.keys()
                while (keys.hasNext()) {
                    val k = keys.next()
                    loadedWater[k] = wObj.optInt(k, 0).coerceIn(0, 20_000)
                }
            }
            waterFlow.value = loadedWater
        } catch (_: Exception) {
            // Keep default empty state if local file is corrupted
        }
    }

    private suspend fun persistToDisk() = withContext(Dispatchers.IO) {
        try {
            storageFile.parentFile?.mkdirs()
            val root = JSONObject()

            val g = goalsFlow.value
            root.put(
                "goals",
                JSONObject().apply {
                    put("targetCalories", g.targetCalories)
                    put("targetProtein", g.targetProtein)
                    put("targetCarbs", g.targetCarbs)
                    put("targetFats", g.targetFats)
                    put("targetWaterMl", g.targetWaterMl)
                }
            )

            val mealsArr = JSONArray()
            for (m in mealsFlow.value) {
                mealsArr.put(
                    JSONObject().apply {
                        put("id", m.id)
                        put("mealName", m.mealName)
                        put("calories", m.calories)
                        put("proteinGrams", m.proteinGrams)
                        put("carbsGrams", m.carbsGrams)
                        put("fatsGrams", m.fatsGrams)
                        put("fiberGrams", m.fiberGrams)
                        put("sugarGrams", m.sugarGrams)
                        put("mealType", m.mealType)
                        put("timestamp", m.timestamp)
                        put("localImagePath", m.localImagePath)
                        put("notes", m.notes)
                        put("aiEstimated", m.aiEstimated)
                    }
                )
            }
            root.put("meals", mealsArr)

            val favArr = JSONArray()
            for (f in favoritesFlow.value) {
                favArr.put(
                    JSONObject().apply {
                        put("id", f.id)
                        put("mealName", f.mealName)
                        put("calories", f.calories)
                        put("proteinGrams", f.proteinGrams)
                        put("carbsGrams", f.carbsGrams)
                        put("fatsGrams", f.fatsGrams)
                        put("fiberGrams", f.fiberGrams)
                        put("sugarGrams", f.sugarGrams)
                        put("mealType", f.mealType)
                        put("notes", f.notes)
                    }
                )
            }
            root.put("favorites", favArr)

            val waterObj = JSONObject()
            waterFlow.value.forEach { (dateKey, amount) ->
                waterObj.put(dateKey, amount)
            }
            root.put("water", waterObj)

            val tempFile = File(storageFile.parentFile, "${storageFile.name}.tmp")
            tempFile.writeText(root.toString(), Charsets.UTF_8)
            if (!tempFile.renameTo(storageFile)) {
                storageFile.writeText(root.toString(), Charsets.UTF_8)
                tempFile.delete()
            }
        } catch (_: Exception) {
            // Non-fatal persistence safeguard
        }
    }

    companion object {
        const val LOCAL_USER_ID = "local-device-user"
    }
}
