package com.example.data.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.data.model.MealValidation
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

private const val TAG = "FirebaseAiMealService"
private const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
private const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded"
)

enum class PhotoScanMode {
    FOOD_PLATE,
    NUTRITION_LABEL
}

data class EstimatedMeal(
    val mealName: String,
    val calories: Int,
    val protein: Double,
    val carbs: Double,
    val fats: Double,
    val fiber: Double = 0.0,
    val sugar: Double = 0.0,
    val mealType: String = "Meal",
    val servingDescription: String = "1 serving",
    val notes: String = "",
    val aiEstimated: Boolean = true
)

/**
 * Live multimodal nutrition analyzer powered by Firebase AI Logic (App Check attested).
 * Uses gemini-4-hydrogen (ThinkingLevel.LOW) with automatic transient failover to
 * gemini-3.5-flash-lite (ThinkingLevel.MINIMAL) and strict structured JSON schemas.
 */
class GeminiMealService {

    private val mealResponseSchema = Schema.obj(
        properties = mapOf(
            "mealName" to Schema.string(description = "Short descriptive name of the meal or packaged product"),
            "mealType" to Schema.enumeration(
                values = listOf("Breakfast", "Lunch", "Dinner", "Snack", "Meal"),
                description = "Most appropriate meal category"
            ),
            "servingDescription" to Schema.string(description = "Serving size assumed or read from the Nutrition Facts label"),
            "calories" to Schema.integer(description = "Total calories in kcal for one serving or the whole described meal"),
            "protein" to Schema.double(description = "Protein in grams"),
            "carbs" to Schema.double(description = "Total carbohydrates in grams"),
            "fats" to Schema.double(description = "Total fat in grams"),
            "fiber" to Schema.double(description = "Dietary fiber in grams"),
            "sugar" to Schema.double(description = "Total sugars in grams"),
            "notes" to Schema.string(description = "Concise portion breakdown, key ingredients, or Nutrition Facts details")
        )
    )

    private val mealSystemInstruction = content {
        text(
            """
            You are an expert registered dietitian and food-recognition nutrition analyzer for NutriSnap.
            Accurately analyze food descriptions, plated food photos (including international and Filipino dishes),
            or packaged Nutrition Facts labels.
            - For food descriptions or plated photos: estimate realistic portions, calories (kcal), protein (g), carbs (g),
              fats (g), fiber (g), and sugar (g). Mention assumed portion sizes clearly in notes.
            - For Nutrition Facts label photos: read the EXACT printed per-serving values from the label (calories,
              protein, total carbohydrates, total fat, dietary fiber, total sugars), put the printed serving size in
              servingDescription, and identify the product name if visible (otherwise summarize the label).
            - Never return negative numbers. Keep mealName concise (under 60 characters).
            """.trimIndent()
        )
    }

    private fun buildGenerationConfig(level: ThinkingLevel) = generationConfig {
        temperature = 0.2f
        responseMimeType = "application/json"
        responseSchema = mealResponseSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildGenerationConfig(ThinkingLevel.LOW),
            systemInstruction = mealSystemInstruction
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = buildGenerationConfig(ThinkingLevel.MINIMAL),
            systemInstruction = mealSystemInstruction
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; failing over", e)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(TAG, "Primary model hit transient error; failing over to $FALLBACK_MODEL_NAME", e)
        }
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    suspend fun analyzeMeal(
        textDescription: String?,
        imageBitmap: Bitmap?,
        scanMode: PhotoScanMode = PhotoScanMode.FOOD_PLATE
    ): Result<EstimatedMeal> = withContext(Dispatchers.IO) {
        if (textDescription.isNullOrBlank() && imageBitmap == null) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a meal description or select a photo.")
            )
        }

        val scaledBitmap = imageBitmap?.let { downscaleForUpload(it) }

        val promptContent: Content = content {
            if (scaledBitmap != null) {
                image(scaledBitmap)
                when (scanMode) {
                    PhotoScanMode.NUTRITION_LABEL -> {
                        text(
                            buildString {
                                append("Read this Nutrition Facts label carefully and extract exact nutrition per single serving. ")
                                if (!textDescription.isNullOrBlank()) {
                                    append("User note / product hint: ${textDescription.trim()}")
                                }
                            }
                        )
                    }
                    PhotoScanMode.FOOD_PLATE -> {
                        text(
                            buildString {
                                append("Identify the food items and estimate total nutrition for this meal photo. ")
                                if (!textDescription.isNullOrBlank()) {
                                    append("Additional context from user: ${textDescription.trim()}")
                                }
                            }
                        )
                    }
                }
            } else {
                text("Analyze this meal description and estimate its complete macro and calorie profile: ${textDescription?.trim()}")
            }
        }

        try {
            val rawJson = runWithFallback { model ->
                val buffer = StringBuilder()
                model.generateContentStream(promptContent).collect { chunk ->
                    val delta = chunk.text
                    if (!delta.isNullOrEmpty()) {
                        buffer.append(delta)
                    }
                }
                buffer.toString()
            }

            if (rawJson.isBlank()) {
                return@withContext Result.failure(
                    IllegalStateException("AI returned an empty response. Please try again.")
                )
            }

            val parsed = parseStructuredMealJson(rawJson)
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(TAG, "AI meal analysis timed out after failover attempt", e)
            Result.failure(
                IllegalStateException("AI analysis timed out. Please check your connection and try again.")
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Firebase AI meal analysis failed", e)
            val friendly = when {
                e.message.orEmpty().contains("403", ignoreCase = true) ||
                    e.message.orEmpty().contains("app check", ignoreCase = true) ->
                    "AI service attestation error (App Check). Please reopen the app and try again."
                e.message.orEmpty().contains("Unable to resolve host", ignoreCase = true) ||
                    e.message.orEmpty().contains("network", ignoreCase = true) ->
                    "No internet connection. Connect online for live AI analysis or use Quick Re-Log / Manual entry."
                else -> e.localizedMessage ?: "Failed to analyze meal with AI. Please try again."
            }
            Result.failure(IllegalStateException(friendly, e))
        }
    }

    private fun parseStructuredMealJson(rawJson: String): EstimatedMeal {
        val mealJson = JSONObject(rawJson)
        val mealName = MealValidation.sanitizeMealName(mealJson.optString("mealName", "Logged Meal"))
        val mealType = MealValidation.normalizeMealType(mealJson.optString("mealType", "Meal"))
        val servingDescription = mealJson.optString("servingDescription", "1 serving").trim().ifBlank { "1 serving" }
        val calories = mealJson.optInt("calories", 0).coerceIn(0, 25_000)
        val protein = mealJson.optDouble("protein", 0.0).coerceIn(0.0, 1000.0)
        val carbs = mealJson.optDouble("carbs", 0.0).coerceIn(0.0, 2000.0)
        val fats = mealJson.optDouble("fats", 0.0).coerceIn(0.0, 1000.0)
        val fiber = mealJson.optDouble("fiber", 0.0).coerceIn(0.0, 500.0)
        val sugar = mealJson.optDouble("sugar", 0.0).coerceIn(0.0, 1000.0)
        val notes = MealValidation.sanitizeNotes(mealJson.optString("notes", ""))

        return EstimatedMeal(
            mealName = mealName,
            calories = calories,
            protein = protein,
            carbs = carbs,
            fats = fats,
            fiber = fiber,
            sugar = sugar,
            mealType = mealType,
            servingDescription = servingDescription,
            notes = notes,
            aiEstimated = true
        )
    }

    private fun downscaleForUpload(bitmap: Bitmap): Bitmap {
        val maxDimension = 1280
        val width = bitmap.width
        val height = bitmap.height
        if (width <= maxDimension && height <= maxDimension) return bitmap
        val ratio = width.toFloat() / height.toFloat()
        val newWidth: Int
        val newHeight: Int
        if (ratio > 1f) {
            newWidth = maxDimension
            newHeight = (maxDimension / ratio).toInt().coerceAtLeast(1)
        } else {
            newHeight = maxDimension
            newWidth = (maxDimension * ratio).toInt().coerceAtLeast(1)
        }
        return Bitmap.createScaledBitmap(bitmap, newWidth, newHeight, true)
    }
}
