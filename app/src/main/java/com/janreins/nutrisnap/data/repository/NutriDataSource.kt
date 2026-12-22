package com.janreins.nutrisnap.data.repository

import com.janreins.nutrisnap.data.model.FavoriteMeal
import com.janreins.nutrisnap.data.model.MacroGoals
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.WaterLog
import kotlinx.coroutines.flow.Flow

/**
 * Clean contract for NutriSnap's cloud-backed nutrition repository.
 */
interface NutriDataSource {
    fun observeMealsInRange(userId: String, startMillis: Long, endMillis: Long): Flow<List<MealRecord>>
    fun observeRecentMeals(userId: String, limit: Long = 30L): Flow<List<MealRecord>>
    fun observeFavorites(userId: String): Flow<List<FavoriteMeal>>
    fun observeWaterForDate(userId: String, dateKey: String): Flow<Int>
    fun observeWaterLogsInRange(userId: String, startDateKey: String, endDateKey: String): Flow<List<WaterLog>>
    fun observeMacroGoals(userId: String): Flow<MacroGoals>

    suspend fun getAllMealsOnce(userId: String): Result<List<MealRecord>>
    suspend fun getAllFavoritesOnce(userId: String): Result<List<FavoriteMeal>>
    suspend fun getMacroGoalsOnce(userId: String): Result<MacroGoals>

    suspend fun addMeal(userId: String, meal: MealRecord): Result<String>
    suspend fun updateMeal(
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
    ): Result<Unit>
    suspend fun deleteMeal(userId: String, mealId: String): Result<Unit>

    suspend fun addFavorite(userId: String, favorite: FavoriteMeal): Result<String>
    suspend fun deleteFavorite(userId: String, favoriteId: String): Result<Unit>

    suspend fun adjustWaterIntake(userId: String, dateKey: String, deltaMl: Int): Result<Int>

    suspend fun saveMacroGoals(
        userId: String,
        targetCalories: Int,
        targetProtein: Double,
        targetCarbs: Double,
        targetFats: Double,
        targetWaterMl: Int
    ): Result<Unit>

    suspend fun importBackupData(
        userId: String,
        goals: MacroGoals,
        meals: List<MealRecord>
    ): Result<Unit>
}
