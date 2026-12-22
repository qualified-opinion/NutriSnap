package com.janreins.nutrisnap

import com.janreins.nutrisnap.data.model.FavoriteMeal
import com.janreins.nutrisnap.data.model.MacroGoals
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.WaterLog
import com.janreins.nutrisnap.data.repository.NutriDataSource
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * In-memory test double for NutriDataSource used exclusively by JVM unit tests.
 */
class FakeNutriDataSource : NutriDataSource {
    private val mealsFlow = MutableStateFlow<List<MealRecord>>(emptyList())
    private val favoritesFlow = MutableStateFlow<List<FavoriteMeal>>(emptyList())
    private val waterFlow = MutableStateFlow<Map<String, Int>>(emptyMap())
    private val goalsFlow = MutableStateFlow(MacroGoals(userId = "test-uid"))

    override fun observeMealsInRange(userId: String, startMillis: Long, endMillis: Long): Flow<List<MealRecord>> =
        mealsFlow.map { list -> list.filter { it.timestamp in startMillis..endMillis }.sortedByDescending { it.timestamp } }

    override fun observeRecentMeals(userId: String, limit: Long): Flow<List<MealRecord>> =
        mealsFlow.map { list -> list.sortedByDescending { it.timestamp }.take(limit.toInt()) }

    override fun observeFavorites(userId: String): Flow<List<FavoriteMeal>> = favoritesFlow

    override fun observeWaterForDate(userId: String, dateKey: String): Flow<Int> =
        waterFlow.map { map -> map[dateKey] ?: 0 }

    override fun observeWaterLogsInRange(userId: String, startDateKey: String, endDateKey: String): Flow<List<WaterLog>> =
        waterFlow.map { map ->
            map.filterKeys { it in startDateKey..endDateKey }
                .map { (k, v) -> WaterLog(id = k, userId = userId, dateKey = k, amountMl = v) }
        }

    override fun observeMacroGoals(userId: String): Flow<MacroGoals> = goalsFlow

    override suspend fun getAllMealsOnce(userId: String): Result<List<MealRecord>> = Result.success(mealsFlow.value)

    override suspend fun getAllFavoritesOnce(userId: String): Result<List<FavoriteMeal>> = Result.success(favoritesFlow.value)

    override suspend fun getMacroGoalsOnce(userId: String): Result<MacroGoals> = Result.success(goalsFlow.value)

    override suspend fun addMeal(userId: String, meal: MealRecord): Result<String> {
        val id = UUID.randomUUID().toString()
        mealsFlow.value = mealsFlow.value + meal.copy(id = id, userId = userId)
        return Result.success(id)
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
        mealsFlow.value = mealsFlow.value.map {
            if (it.id == mealId) {
                it.copy(
                    mealName = mealName,
                    calories = calories,
                    proteinGrams = proteinGrams,
                    carbsGrams = carbsGrams,
                    fatsGrams = fatsGrams,
                    fiberGrams = fiberGrams,
                    sugarGrams = sugarGrams,
                    mealType = mealType,
                    notes = notes
                )
            } else it
        }
        return Result.success(Unit)
    }

    override suspend fun deleteMeal(userId: String, mealId: String): Result<Unit> {
        mealsFlow.value = mealsFlow.value.filterNot { it.id == mealId }
        return Result.success(Unit)
    }

    override suspend fun addFavorite(userId: String, favorite: FavoriteMeal): Result<String> {
        val id = UUID.randomUUID().toString()
        favoritesFlow.value = favoritesFlow.value + favorite.copy(id = id, userId = userId)
        return Result.success(id)
    }

    override suspend fun deleteFavorite(userId: String, favoriteId: String): Result<Unit> {
        favoritesFlow.value = favoritesFlow.value.filterNot { it.id == favoriteId }
        return Result.success(Unit)
    }

    override suspend fun adjustWaterIntake(userId: String, dateKey: String, deltaMl: Int): Result<Int> {
        val current = waterFlow.value[dateKey] ?: 0
        val updated = (current + deltaMl).coerceIn(0, 20_000)
        waterFlow.value = waterFlow.value + (dateKey to updated)
        return Result.success(updated)
    }

    override suspend fun saveMacroGoals(
        userId: String,
        targetCalories: Int,
        targetProtein: Double,
        targetCarbs: Double,
        targetFats: Double,
        targetWaterMl: Int
    ): Result<Unit> {
        goalsFlow.value = MacroGoals(
            userId = userId,
            targetCalories = targetCalories,
            targetProtein = targetProtein,
            targetCarbs = targetCarbs,
            targetFats = targetFats,
            targetWaterMl = targetWaterMl
        )
        return Result.success(Unit)
    }

    override suspend fun importBackupData(userId: String, goals: MacroGoals, meals: List<MealRecord>): Result<Unit> {
        goalsFlow.value = goals.copy(userId = userId)
        mealsFlow.value = meals.map { it.copy(id = UUID.randomUUID().toString(), userId = userId) }
        return Result.success(Unit)
    }
}
