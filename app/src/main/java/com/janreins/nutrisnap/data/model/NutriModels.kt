package com.janreins.nutrisnap.data.model

import androidx.annotation.Keep
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentId
import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.ServerTimestamp

@Keep
@IgnoreExtraProperties
data class MealRecord(
    @DocumentId val id: String = "",
    val userId: String = "",
    val mealName: String = "",
    val calories: Int = 0,
    val proteinGrams: Double = 0.0,
    val carbsGrams: Double = 0.0,
    val fatsGrams: Double = 0.0,
    val fiberGrams: Double = 0.0,
    val sugarGrams: Double = 0.0,
    val mealType: String = "Meal",
    val timestamp: Long = 0L,
    val localImagePath: String = "",
    val notes: String = "",
    val aiEstimated: Boolean = false,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class FavoriteMeal(
    @DocumentId val id: String = "",
    val userId: String = "",
    val mealName: String = "",
    val calories: Int = 0,
    val proteinGrams: Double = 0.0,
    val carbsGrams: Double = 0.0,
    val fatsGrams: Double = 0.0,
    val fiberGrams: Double = 0.0,
    val sugarGrams: Double = 0.0,
    val mealType: String = "Meal",
    val notes: String = "",
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class WaterLog(
    @DocumentId val id: String = "",
    val userId: String = "",
    val dateKey: String = "",
    val amountMl: Int = 0,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

@Keep
@IgnoreExtraProperties
data class MacroGoals(
    @DocumentId val id: String = "goals",
    val userId: String = "",
    val targetCalories: Int = 2000,
    val targetProtein: Double = 150.0,
    val targetCarbs: Double = 200.0,
    val targetFats: Double = 65.0,
    val targetWaterMl: Int = 2500,
    @ServerTimestamp val createdAt: Timestamp? = null,
    @ServerTimestamp val updatedAt: Timestamp? = null
)

object MealValidation {
    val ALLOWED_MEAL_TYPES = setOf("Breakfast", "Lunch", "Dinner", "Snack", "Meal")

    fun normalizeMealType(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        return ALLOWED_MEAL_TYPES.firstOrNull { it.equals(cleaned, ignoreCase = true) } ?: "Meal"
    }

    fun sanitizeMealName(raw: String): String {
        return raw.trim().ifBlank { "Logged Meal" }.take(120)
    }

    fun sanitizeNotes(raw: String): String {
        return raw.trim().take(1000)
    }
}
