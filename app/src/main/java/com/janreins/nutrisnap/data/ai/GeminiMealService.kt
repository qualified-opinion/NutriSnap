package com.janreins.nutrisnap.data.ai

import android.graphics.Bitmap
import android.util.Base64
import android.util.Log
import com.janreins.nutrisnap.data.model.MealValidation
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.Content
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

private const val TAG = "GeminiMealService"
private const val PRIMARY_MODEL_NAME = "gemini-2.5-flash"
private const val FALLBACK_MODEL_NAME = "gemini-2.5-flash-lite"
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
 * 3-tier resilient nutrition analyzer for NutriSnap:
 * 1. Firebase AI Logic (gemini-2.5-flash with automatic failover to gemini-2.5-flash-lite)
 * 2. Optional direct Gemini API key (configured in Settings for local/offline testing)
 * 3. Smart on-device heuristic estimator (Filipino, Asian, and Western everyday meals)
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

    private val systemPromptText = """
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

    private val mealSystemInstruction = content {
        text(systemPromptText)
    }

    private fun buildGenerationConfig() = generationConfig {
        temperature = 0.2f
        responseMimeType = "application/json"
        responseSchema = mealResponseSchema
        maxOutputTokens = 2048
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = PRIMARY_MODEL_NAME,
            generationConfig = buildGenerationConfig(),
            systemInstruction = mealSystemInstruction
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = FALLBACK_MODEL_NAME,
            generationConfig = buildGenerationConfig(),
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
        scanMode: PhotoScanMode = PhotoScanMode.FOOD_PLATE,
        useFirebaseAi: Boolean = true,
        customApiKey: String? = null
    ): Result<EstimatedMeal> = withContext(Dispatchers.IO) {
        if (textDescription.isNullOrBlank() && imageBitmap == null) {
            return@withContext Result.failure(
                IllegalArgumentException("Please enter a meal description or select a photo.")
            )
        }

        val scaledBitmap = imageBitmap?.let { downscaleForUpload(it) }
        var lastErrorReason: String? = null

        // Tier 1: Direct Gemini API key if explicitly configured by the user in Settings
        val trimmedKey = customApiKey?.trim().orEmpty()
        if (trimmedKey.isNotBlank()) {
            try {
                val parsed = callDirectGeminiApi(
                    apiKey = trimmedKey,
                    textDescription = textDescription,
                    bitmap = scaledBitmap,
                    scanMode = scanMode
                )
                return@withContext Result.success(parsed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Direct Gemini API call failed: ${e.message}")
                lastErrorReason = e.localizedMessage
            }
        }

        // Tier 2: Firebase AI Logic when Firebase is configured
        if (useFirebaseAi) {
            val promptContent: Content = content {
                if (scaledBitmap != null) {
                    image(scaledBitmap)
                    text(buildPromptText(textDescription, hasImage = true, scanMode = scanMode))
                } else {
                    text(buildPromptText(textDescription, hasImage = false, scanMode = scanMode))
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

                if (rawJson.isNotBlank()) {
                    return@withContext Result.success(parseStructuredMealJson(rawJson))
                }
                lastErrorReason = "Empty response from Firebase AI"
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Firebase AI Logic unavailable, falling back to local estimator: ${e.message}")
                lastErrorReason = e.localizedMessage
            }
        }

        // Tier 3: Transparent local smart fallback so testing always works seamlessly
        val fallback = localFallbackEstimate(
            description = textDescription,
            hasPhoto = scaledBitmap != null,
            scanMode = scanMode
        )
        val notePrefix = when {
            !useFirebaseAi && trimmedKey.isBlank() ->
                "Offline smart estimate (add google-services.json or a Gemini API key in Settings for live AI). "
            lastErrorReason != null ->
                "AI unavailable right now — showing local estimate so you can review & save. "
            else -> ""
        }
        Result.success(
            fallback.copy(
                notes = MealValidation.sanitizeNotes(notePrefix + fallback.notes)
            )
        )
    }

    private fun buildPromptText(
        textDescription: String?,
        hasImage: Boolean,
        scanMode: PhotoScanMode
    ): String {
        return if (hasImage) {
            when (scanMode) {
                PhotoScanMode.NUTRITION_LABEL -> buildString {
                    append("Read this Nutrition Facts label carefully and extract exact nutrition per single serving. ")
                    if (!textDescription.isNullOrBlank()) {
                        append("User note / product hint: ${textDescription.trim()}")
                    }
                }
                PhotoScanMode.FOOD_PLATE -> buildString {
                    append("Identify the food items and estimate total nutrition for this meal photo. ")
                    if (!textDescription.isNullOrBlank()) {
                        append("Additional context from user: ${textDescription.trim()}")
                    }
                }
            }
        } else {
            "Analyze this meal description and estimate its complete macro and calorie profile: ${textDescription?.trim()}"
        }
    }

    private fun callDirectGeminiApi(
        apiKey: String,
        textDescription: String?,
        bitmap: Bitmap?,
        scanMode: PhotoScanMode
    ): EstimatedMeal {
        val partsArray = JSONArray()
        partsArray.put(
            JSONObject().apply {
                put(
                    "text",
                    buildPromptText(textDescription, hasImage = bitmap != null, scanMode = scanMode) +
                        "\nReturn ONLY a JSON object with keys: mealName, mealType (Breakfast|Lunch|Dinner|Snack|Meal), servingDescription, calories, protein, carbs, fats, fiber, sugar, notes."
                )
            }
        )

        if (bitmap != null) {
            val out = ByteArrayOutputStream()
            bitmap.compress(Bitmap.CompressFormat.JPEG, 82, out)
            val base64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
            partsArray.put(
                JSONObject().apply {
                    put(
                        "inline_data",
                        JSONObject().apply {
                            put("mime_type", "image/jpeg")
                            put("data", base64)
                        }
                    )
                }
            )
        }

        val payload = JSONObject().apply {
            put(
                "contents",
                JSONArray().apply {
                    put(JSONObject().apply { put("parts", partsArray) })
                }
            )
            put(
                "systemInstruction",
                JSONObject().apply {
                    put(
                        "parts",
                        JSONArray().apply {
                            put(JSONObject().apply { put("text", systemPromptText) })
                        }
                    )
                }
            )
            put(
                "generationConfig",
                JSONObject().apply {
                    put("temperature", 0.2)
                    put("responseMimeType", "application/json")
                }
            )
        }

        val endpoint = URL(
            "https://generativelanguage.googleapis.com/v1beta/models/$PRIMARY_MODEL_NAME:generateContent?key=$apiKey"
        )
        val conn = (endpoint.openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 20_000
            readTimeout = 30_000
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }

        try {
            conn.outputStream.use { os ->
                os.write(payload.toString().toByteArray(Charsets.UTF_8))
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw IllegalStateException("Gemini API HTTP $code")
            }

            val root = JSONObject(body)
            val rawText = root.optJSONArray("candidates")
                ?.optJSONObject(0)
                ?.optJSONObject("content")
                ?.optJSONArray("parts")
                ?.optJSONObject(0)
                ?.optString("text")
                .orEmpty()
            if (rawText.isBlank()) {
                throw IllegalStateException("Gemini API returned empty content")
            }
            return parseStructuredMealJson(rawText)
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseStructuredMealJson(rawJson: String): EstimatedMeal {
        val cleaned = rawJson
            .replace("```json", "")
            .replace("```", "")
            .trim()
        val mealJson = JSONObject(cleaned)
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

    /**
     * Transparent on-device fallback estimator covering Filipino, Asian, and Western everyday meals.
     * Clearly flagged with aiEstimated = false so users know to review or adjust macros.
     */
    fun localFallbackEstimate(
        description: String?,
        hasPhoto: Boolean,
        scanMode: PhotoScanMode = PhotoScanMode.FOOD_PLATE
    ): EstimatedMeal {
        val text = description?.lowercase()?.trim().orEmpty()

        return when {
            text.contains("adobo") -> EstimatedMeal(
                mealName = if (text.contains("pork")) "Pork Adobo with Rice" else "Chicken Adobo with Rice",
                mealType = "Lunch",
                servingDescription = "1 bowl adobo + 1 cup rice",
                calories = if (text.contains("pork")) 560 else 510,
                protein = if (text.contains("pork")) 32.0 else 36.0,
                carbs = 48.0,
                fats = if (text.contains("pork")) 26.0 else 19.0,
                fiber = 1.5,
                sugar = 3.0,
                notes = "Estimated 1 serving adobo with soy-vinegar sauce and 1 cup steamed rice.",
                aiEstimated = false
            )
            text.contains("sinigang") -> EstimatedMeal(
                mealName = "Sinigang with Rice",
                mealType = "Dinner",
                servingDescription = "1 bowl soup + 1 cup rice",
                calories = 420,
                protein = 30.0,
                carbs = 46.0,
                fats = 12.0,
                fiber = 3.5,
                sugar = 4.0,
                notes = "Estimated tamarind sour soup with vegetables, meat/fish, and 1 cup rice.",
                aiEstimated = false
            )
            text.contains("sisig") -> EstimatedMeal(
                mealName = "Sizzling Sisig with Rice",
                mealType = "Dinner",
                servingDescription = "1 plate + 1 cup rice",
                calories = 640,
                protein = 31.0,
                carbs = 50.0,
                fats = 35.0,
                fiber = 1.5,
                sugar = 2.0,
                notes = "Estimated pork/chicken sisig topped with egg and 1 cup steamed rice.",
                aiEstimated = false
            )
            text.contains("silog") || text.contains("tapsilog") || text.contains("tocilog") || text.contains("longsilog") -> EstimatedMeal(
                mealName = when {
                    text.contains("tapsilog") -> "Tapsilog"
                    text.contains("tocilog") -> "Tocilog"
                    text.contains("longsilog") -> "Longsilog"
                    else -> "Filipino Silog Plate"
                },
                mealType = "Breakfast",
                servingDescription = "1 silog plate",
                calories = 580,
                protein = 26.0,
                carbs = 62.0,
                fats = 25.0,
                fiber = 1.5,
                sugar = 4.0,
                notes = "Estimated garlic fried rice (sinangag), fried egg, and cured meat.",
                aiEstimated = false
            )
            text.contains("tinola") -> EstimatedMeal(
                mealName = "Chicken Tinola with Rice",
                mealType = "Dinner",
                servingDescription = "1 bowl soup + 1 cup rice",
                calories = 390,
                protein = 32.0,
                carbs = 44.0,
                fats = 9.0,
                fiber = 2.5,
                sugar = 2.0,
                notes = "Estimated ginger chicken soup with sayote/green papaya and 1 cup rice.",
                aiEstimated = false
            )
            text.contains("inihaw") || text.contains("tilapia") || text.contains("bangus") || text.contains("grilled fish") -> EstimatedMeal(
                mealName = "Grilled Fish with Rice",
                mealType = "Lunch",
                servingDescription = "1 medium fish + 1 cup rice",
                calories = 385,
                protein = 34.0,
                carbs = 45.0,
                fats = 7.5,
                fiber = 2.0,
                sugar = 1.0,
                notes = "Estimated medium grilled fish with 1 cup steamed rice.",
                aiEstimated = false
            )
            text.contains("pancit") || text.contains("bihon") || text.contains("canton") || text.contains("noodles") -> EstimatedMeal(
                mealName = "Pancit Stir-Fry Noodles",
                mealType = "Lunch",
                servingDescription = "1.5 cups noodles",
                calories = 440,
                protein = 18.0,
                carbs = 64.0,
                fats = 13.0,
                fiber = 3.0,
                sugar = 2.5,
                notes = "Estimated 1.5 cups stir-fried noodles with mixed vegetables and meat.",
                aiEstimated = false
            )
            text.contains("chop suey") || text.contains("chopsuey") -> EstimatedMeal(
                mealName = "Chop Suey with Rice",
                mealType = "Lunch",
                servingDescription = "1 cup veggies + 1 cup rice",
                calories = 390,
                protein = 22.0,
                carbs = 52.0,
                fats = 11.0,
                fiber = 5.0,
                sugar = 4.0,
                notes = "Estimated stir-fried mixed vegetables with lean meat slices and rice.",
                aiEstimated = false
            )
            text.contains("egg") && (text.contains("toast") || text.contains("bread")) -> EstimatedMeal(
                mealName = "Eggs & Toast",
                mealType = "Breakfast",
                servingDescription = "2 eggs + 2 slices toast",
                calories = 340,
                protein = 18.0,
                carbs = 28.0,
                fats = 16.0,
                fiber = 3.0,
                sugar = 2.0,
                notes = "Estimated 2 eggs with whole-grain toast and light butter.",
                aiEstimated = false
            )
            text.contains("oat") || text.contains("oatmeal") -> EstimatedMeal(
                mealName = "Oatmeal Bowl",
                mealType = "Breakfast",
                servingDescription = "1 cup cooked oats",
                calories = 310,
                protein = 11.0,
                carbs = 54.0,
                fats = 6.0,
                fiber = 6.0,
                sugar = 12.0,
                notes = "Estimated 1 cup cooked oats with fruit and honey.",
                aiEstimated = false
            )
            text.contains("chicken") && (text.contains("rice") || text.contains("bowl")) -> EstimatedMeal(
                mealName = "Grilled Chicken Rice Bowl",
                mealType = "Lunch",
                servingDescription = "150g chicken + 1 cup rice",
                calories = 520,
                protein = 42.0,
                carbs = 58.0,
                fats = 12.0,
                fiber = 3.0,
                sugar = 2.0,
                notes = "Estimated 150g grilled chicken breast with 1 cup steamed rice and veggies.",
                aiEstimated = false
            )
            text.contains("salmon") || text.contains("fish") -> EstimatedMeal(
                mealName = "Salmon with Roasted Veggies",
                mealType = "Dinner",
                servingDescription = "170g fillet + veggies",
                calories = 480,
                protein = 38.0,
                carbs = 20.0,
                fats = 26.0,
                fiber = 3.5,
                sugar = 2.0,
                notes = "Estimated pan-seared salmon fillet with roasted seasonal vegetables.",
                aiEstimated = false
            )
            text.contains("salad") -> EstimatedMeal(
                mealName = "Fresh Garden Salad",
                mealType = "Lunch",
                servingDescription = "1 large bowl",
                calories = 260,
                protein = 9.0,
                carbs = 18.0,
                fats = 18.0,
                fiber = 4.5,
                sugar = 3.5,
                notes = "Estimated mixed greens, light dressing, and toppings.",
                aiEstimated = false
            )
            text.contains("shake") || text.contains("smoothie") || text.contains("protein") -> EstimatedMeal(
                mealName = "Protein Shake",
                mealType = "Snack",
                servingDescription = "1 scoop + milk",
                calories = 260,
                protein = 28.0,
                carbs = 22.0,
                fats = 5.0,
                fiber = 3.0,
                sugar = 10.0,
                notes = "Estimated 1 scoop whey/plant protein blended with milk.",
                aiEstimated = false
            )
            text.contains("pasta") || text.contains("spaghetti") -> EstimatedMeal(
                mealName = "Pasta with Sauce",
                mealType = "Dinner",
                servingDescription = "1.5 cups cooked pasta",
                calories = 560,
                protein = 22.0,
                carbs = 76.0,
                fats = 17.0,
                fiber = 4.0,
                sugar = 6.0,
                notes = "Estimated 1.5 cups pasta with meat/tomato sauce and parmesan.",
                aiEstimated = false
            )
            text.contains("pizza") || text.contains("burger") -> EstimatedMeal(
                mealName = if (text.contains("pizza")) "Pizza Slices" else "Classic Burger",
                mealType = "Dinner",
                servingDescription = "1 restaurant serving",
                calories = 650,
                protein = 28.0,
                carbs = 62.0,
                fats = 32.0,
                fiber = 2.5,
                sugar = 5.0,
                notes = "Estimated standard restaurant serving — adjust macros if needed.",
                aiEstimated = false
            )
            text.contains("rice") || text.contains("kanin") -> EstimatedMeal(
                mealName = "Steamed White Rice",
                mealType = "Meal",
                servingDescription = "1 cup cooked",
                calories = 205,
                protein = 4.2,
                carbs = 45.0,
                fats = 0.4,
                fiber = 0.6,
                sugar = 0.1,
                notes = "Estimated 1 cup cooked white rice.",
                aiEstimated = false
            )
            hasPhoto && scanMode == PhotoScanMode.NUTRITION_LABEL -> EstimatedMeal(
                mealName = description?.takeIf { it.isNotBlank() }?.let { MealValidation.sanitizeMealName(it) } ?: "Packaged Food Item",
                mealType = "Snack",
                servingDescription = "1 serving (label)",
                calories = 180,
                protein = 6.0,
                carbs = 24.0,
                fats = 6.0,
                fiber = 2.0,
                sugar = 6.0,
                notes = "Enter the printed values from your Nutrition Facts label before saving.",
                aiEstimated = false
            )
            hasPhoto -> EstimatedMeal(
                mealName = description?.takeIf { it.isNotBlank() }?.let { MealValidation.sanitizeMealName(it) } ?: "Photo Logged Meal",
                mealType = "Meal",
                servingDescription = "1 plate",
                calories = 420,
                protein = 24.0,
                carbs = 44.0,
                fats = 16.0,
                fiber = 3.0,
                sugar = 3.0,
                notes = "Balanced local estimate from photo. Fine-tune values before saving.",
                aiEstimated = false
            )
            else -> EstimatedMeal(
                mealName = MealValidation.sanitizeMealName(description.orEmpty()),
                mealType = "Meal",
                servingDescription = "1 serving",
                calories = 400,
                protein = 20.0,
                carbs = 45.0,
                fats = 14.0,
                fiber = 3.0,
                sugar = 4.0,
                notes = "General local estimate. Adjust calories and macros as needed.",
                aiEstimated = false
            )
        }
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
