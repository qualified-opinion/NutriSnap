package com.janreins.nutrisnap.ui.viewmodel

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.janreins.nutrisnap.data.ai.GeminiMealService
import com.janreins.nutrisnap.data.ai.PhotoScanMode
import com.janreins.nutrisnap.data.model.FavoriteMeal
import com.janreins.nutrisnap.data.model.MacroGoals
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.MealValidation
import com.janreins.nutrisnap.data.model.WaterLog
import com.janreins.nutrisnap.data.repository.NutriDataSource
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * State object representing an active meal review or edit dialog.
 */
data class ReviewMealState(
    val id: String? = null,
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
    val photoBitmap: Bitmap? = null,
    val imagePath: String = "",
    val aiEstimated: Boolean = true,
    val originalTimestamp: Long? = null
)

/**
 * Preview model displayed before confirming a backup import.
 */
data class BackupImportPreview(
    val mealsCount: Int,
    val meals: List<MealRecord>,
    val goals: MacroGoals
)

/**
 * Plain ViewModel scoped to the signed-in Google user (keyed by uid).
 * Orchestrates realtime Firestore streams, live Firebase AI Logic meal/label analysis,
 * daily hydration, favorites/quick re-logging, insights, JSON backup/restore, and PIN security.
 */
class NutriViewModel(
    private val repository: NutriDataSource,
    private val aiService: GeminiMealService,
    private val prefs: SharedPreferences,
    private val filesDir: File,
    val currentUserId: String,
    val userDisplayName: String = "",
    val userEmail: String = "",
    val isCloudSynced: Boolean = false,
    val isFirebaseConfigured: Boolean = false,
    private val onThemeChanged: (Boolean) -> Unit = {}
) : ViewModel() {

    private val _isDarkMode = MutableStateFlow(prefs.getBoolean("dark_theme_enabled", false))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _selectedDateMillis = MutableStateFlow(System.currentTimeMillis())
    val selectedDateMillis: StateFlow<Long> = _selectedDateMillis.asStateFlow()

    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing: StateFlow<Boolean> = _isAnalyzing.asStateFlow()

    private val _analysisStatusText = MutableStateFlow("Analyzing your meal with Gemini AI...")
    val analysisStatusText: StateFlow<String> = _analysisStatusText.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    private val _infoMessage = MutableStateFlow<String?>(null)
    val infoMessage: StateFlow<String?> = _infoMessage.asStateFlow()

    private var infoBannerJob: Job? = null

    private val _reviewState = MutableStateFlow<ReviewMealState?>(null)
    val reviewState: StateFlow<ReviewMealState?> = _reviewState.asStateFlow()

    private val _pendingImport = MutableStateFlow<BackupImportPreview?>(null)
    val pendingImport: StateFlow<BackupImportPreview?> = _pendingImport.asStateFlow()

    private val _isPinEnabled = MutableStateFlow(prefs.getBoolean("pin_lock_enabled", false))
    val isPinEnabled: StateFlow<Boolean> = _isPinEnabled.asStateFlow()

    private val _isUnlocked = MutableStateFlow(!_isPinEnabled.value)
    val isUnlocked: StateFlow<Boolean> = _isUnlocked.asStateFlow()

    private val _customApiKey = MutableStateFlow(prefs.getString("custom_gemini_api_key", "") ?: "")
    val customApiKey: StateFlow<String> = _customApiKey.asStateFlow()

    val uiState: StateFlow<NutriUiState> = combine(
        _isDarkMode,
        _selectedDateMillis,
        _isAnalyzing,
        _analysisStatusText,
        _errorMessage,
        _infoMessage,
        _reviewState,
        _pendingImport,
        _isPinEnabled,
        _isUnlocked,
        _customApiKey
    ) { flows: Array<Any?> ->
        val apiKey = flows[10] as String
        NutriUiState(
            isDarkMode = flows[0] as Boolean,
            selectedDateMillis = flows[1] as Long,
            isAnalyzing = flows[2] as Boolean,
            analysisStatusText = flows[3] as String,
            errorMessage = flows[4] as? String,
            infoMessage = flows[5] as? String,
            reviewState = flows[6] as? ReviewMealState,
            pendingImport = flows[7] as? BackupImportPreview,
            isPinEnabled = flows[8] as Boolean,
            isUnlocked = flows[9] as Boolean,
            userDisplayName = userDisplayName,
            userEmail = userEmail,
            isCloudSynced = isCloudSynced,
            isFirebaseConfigured = isFirebaseConfigured,
            hasCustomApiKey = apiKey.isNotBlank()
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = NutriUiState(
            isDarkMode = _isDarkMode.value,
            selectedDateMillis = _selectedDateMillis.value,
            isPinEnabled = _isPinEnabled.value,
            isUnlocked = _isUnlocked.value,
            userDisplayName = userDisplayName,
            userEmail = userEmail,
            isCloudSynced = isCloudSynced,
            isFirebaseConfigured = isFirebaseConfigured,
            hasCustomApiKey = _customApiKey.value.isNotBlank()
        )
    )

    private fun handleStreamError(error: Throwable, contextLabel: String) {
        val firestoreError = generateSequence(error) { it.cause }
            .filterIsInstance<FirebaseFirestoreException>()
            .firstOrNull()
        if (firestoreError == null && error is CancellationException) {
            throw error
        }
        val msg = firestoreError?.localizedMessage
            ?: error.localizedMessage
            ?: "Unable to sync $contextLabel"
        _errorMessage.value = "Cloud sync ($contextLabel): $msg"
    }

    // Macro & Hydration Goals
    val macroGoals: StateFlow<MacroGoals> = repository.observeMacroGoals(currentUserId)
        .catch { error ->
            handleStreamError(error, "daily goals")
            emit(MacroGoals(userId = currentUserId))
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = MacroGoals(userId = currentUserId)
        )

    // Selected Day Meals
    @OptIn(ExperimentalCoroutinesApi::class)
    val todayMeals: StateFlow<List<MealRecord>> = _selectedDateMillis
        .flatMapLatest { dateMillis ->
            val (startOfDay, endOfDay) = SummaryCalculator.getDayRange(dateMillis)
            repository.observeMealsInRange(currentUserId, startOfDay, endOfDay)
                .catch { error ->
                    handleStreamError(error, "daily meals")
                    emit(emptyList())
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Selected Day Water Intake (mL)
    @OptIn(ExperimentalCoroutinesApi::class)
    val todayWaterMl: StateFlow<Int> = _selectedDateMillis
        .flatMapLatest { dateMillis ->
            val dateKey = SummaryCalculator.formatDateKey(dateMillis)
            repository.observeWaterForDate(currentUserId, dateKey)
                .catch { error ->
                    handleStreamError(error, "water intake")
                    emit(0)
                }
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = 0
        )

    // Saved Favorite Meals
    val favorites: StateFlow<List<FavoriteMeal>> = repository.observeFavorites(currentUserId)
        .catch { error ->
            handleStreamError(error, "favorites")
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Recent Unique Meals for 1-Tap Re-Logging
    val recentUniqueMeals: StateFlow<List<MealRecord>> = repository.observeRecentMeals(currentUserId, 30L)
        .map { meals ->
            val seen = LinkedHashSet<String>()
            meals.filter { meal ->
                val key = "${meal.mealName.trim().lowercase(Locale.US)}|${meal.calories}"
                seen.add(key)
            }.take(10)
        }
        .catch { error ->
            handleStreamError(error, "recent meals")
            emit(emptyList())
        }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5000),
            initialValue = emptyList()
        )

    // Summary Mode & Anchor Date
    private val _summaryMode = MutableStateFlow(SummaryMode.WEEK)
    val summaryMode: StateFlow<SummaryMode> = _summaryMode.asStateFlow()

    private val _summaryAnchorDateMillis = MutableStateFlow(System.currentTimeMillis())
    val summaryAnchorDateMillis: StateFlow<Long> = _summaryAnchorDateMillis.asStateFlow()

    @OptIn(ExperimentalCoroutinesApi::class)
    val summaryMeals: StateFlow<List<MealRecord>> = combine(_summaryMode, _summaryAnchorDateMillis) { mode, anchor ->
        Pair(mode, anchor)
    }.flatMapLatest { (mode, anchor) ->
        val (start, end) = when (mode) {
            SummaryMode.WEEK -> SummaryCalculator.getWeekRange(anchor)
            SummaryMode.MONTH -> SummaryCalculator.getMonthRange(anchor)
        }
        repository.observeMealsInRange(currentUserId, start, end)
            .catch { error ->
                handleStreamError(error, "summary meals")
                emit(emptyList())
            }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val summaryWaterLogs: StateFlow<List<WaterLog>> = combine(_summaryMode, _summaryAnchorDateMillis) { mode, anchor ->
        Pair(mode, anchor)
    }.flatMapLatest { (mode, anchor) ->
        val (start, end) = when (mode) {
            SummaryMode.WEEK -> SummaryCalculator.getWeekRange(anchor)
            SummaryMode.MONTH -> SummaryCalculator.getMonthRange(anchor)
        }
        val startKey = SummaryCalculator.formatDateKey(start)
        val endKey = SummaryCalculator.formatDateKey(end)
        repository.observeWaterLogsInRange(currentUserId, startKey, endKey)
            .catch { error ->
                handleStreamError(error, "hydration summary")
                emit(emptyList())
            }
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = emptyList()
    )

    val summaryUiState: StateFlow<SummaryUiState> = combine(
        _summaryMode,
        _summaryAnchorDateMillis,
        summaryMeals,
        summaryWaterLogs
    ) { mode, anchor, meals, waterLogs ->
        SummaryCalculator.computeSummaryUiState(mode, anchor, meals, waterLogs)
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5000),
        initialValue = SummaryCalculator.computeSummaryUiState(
            SummaryMode.WEEK,
            System.currentTimeMillis(),
            emptyList(),
            emptyList()
        )
    )

    // ==========================================
    // DATE & SUMMARY NAVIGATION
    // ==========================================

    fun goToPreviousDay() {
        val cal = Calendar.getInstance().apply {
            timeInMillis = _selectedDateMillis.value
            add(Calendar.DAY_OF_YEAR, -1)
        }
        _selectedDateMillis.value = cal.timeInMillis
        _summaryAnchorDateMillis.value = cal.timeInMillis
    }

    fun goToNextDay() {
        val cal = Calendar.getInstance().apply {
            timeInMillis = _selectedDateMillis.value
            add(Calendar.DAY_OF_YEAR, 1)
        }
        _selectedDateMillis.value = cal.timeInMillis
        _summaryAnchorDateMillis.value = cal.timeInMillis
    }

    fun goToToday() {
        val now = System.currentTimeMillis()
        _selectedDateMillis.value = now
        _summaryAnchorDateMillis.value = now
    }

    fun selectDate(millis: Long) {
        _selectedDateMillis.value = millis
        _summaryAnchorDateMillis.value = millis
    }

    fun logForYesterday() {
        val cal = Calendar.getInstance().apply {
            timeInMillis = System.currentTimeMillis()
            add(Calendar.DAY_OF_YEAR, -1)
        }
        _selectedDateMillis.value = cal.timeInMillis
        _summaryAnchorDateMillis.value = cal.timeInMillis
        showInfo("Viewing yesterday's log. New entries will be saved to yesterday.")
    }

    fun setSummaryMode(mode: SummaryMode) {
        _summaryMode.value = mode
    }

    fun goToPreviousSummaryPeriod() {
        val cal = Calendar.getInstance(Locale.getDefault()).apply { timeInMillis = _summaryAnchorDateMillis.value }
        when (_summaryMode.value) {
            SummaryMode.WEEK -> cal.add(Calendar.DAY_OF_YEAR, -7)
            SummaryMode.MONTH -> cal.add(Calendar.MONTH, -1)
        }
        _summaryAnchorDateMillis.value = cal.timeInMillis
    }

    fun goToNextSummaryPeriod() {
        val cal = Calendar.getInstance(Locale.getDefault()).apply { timeInMillis = _summaryAnchorDateMillis.value }
        when (_summaryMode.value) {
            SummaryMode.WEEK -> cal.add(Calendar.DAY_OF_YEAR, 7)
            SummaryMode.MONTH -> cal.add(Calendar.MONTH, 1)
        }
        _summaryAnchorDateMillis.value = cal.timeInMillis
    }

    fun resetToCurrentSummaryPeriod() {
        _summaryAnchorDateMillis.value = _selectedDateMillis.value
    }

    // ==========================================
    // THEME
    // ==========================================

    fun toggleTheme() {
        setDarkMode(!_isDarkMode.value)
    }

    fun setDarkMode(enabled: Boolean) {
        _isDarkMode.value = enabled
        prefs.edit().putBoolean("dark_theme_enabled", enabled).apply()
        onThemeChanged(enabled)
    }

    fun saveCustomApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        _customApiKey.value = cleaned
        prefs.edit().putString("custom_gemini_api_key", cleaned).apply()
        if (cleaned.isNotBlank()) {
            showInfo("Custom Gemini API key saved for live AI analysis")
        } else {
            showInfo("Custom Gemini API key cleared")
        }
    }

    fun clearCustomApiKey() {
        saveCustomApiKey("")
    }

    // ==========================================
    // AI MEAL & LABEL ANALYSIS (3-TIER RESILIENT)
    // ==========================================

    fun analyzeTextMeal(description: String) {
        if (description.isBlank()) {
            _errorMessage.value = "Please enter food or meal details"
            return
        }
        viewModelScope.launch {
            _isAnalyzing.value = true
            _errorMessage.value = null
            _analysisStatusText.value = if (isFirebaseConfigured || _customApiKey.value.isNotBlank()) {
                "Estimating portion sizes and macros with Gemini AI..."
            } else {
                "Estimating meal macros..."
            }

            val result = aiService.analyzeMeal(
                textDescription = description,
                imageBitmap = null,
                scanMode = PhotoScanMode.FOOD_PLATE,
                useFirebaseAi = isFirebaseConfigured,
                customApiKey = _customApiKey.value.takeIf { it.isNotBlank() }
            )

            _isAnalyzing.value = false

            result.onSuccess { estimated ->
                _reviewState.value = ReviewMealState(
                    id = null,
                    mealName = estimated.mealName,
                    calories = estimated.calories,
                    protein = estimated.protein,
                    carbs = estimated.carbs,
                    fats = estimated.fats,
                    fiber = estimated.fiber,
                    sugar = estimated.sugar,
                    mealType = estimated.mealType.ifBlank { guessMealTypeFromTime() },
                    servingDescription = estimated.servingDescription,
                    notes = estimated.notes,
                    photoBitmap = null,
                    imagePath = "",
                    aiEstimated = estimated.aiEstimated
                )
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Failed to analyze meal."
            }
        }
    }

    fun analyzePhotoMeal(
        bitmap: Bitmap,
        promptAddition: String? = null,
        scanMode: PhotoScanMode = PhotoScanMode.FOOD_PLATE
    ) {
        viewModelScope.launch {
            _isAnalyzing.value = true
            _errorMessage.value = null
            _analysisStatusText.value = when (scanMode) {
                PhotoScanMode.NUTRITION_LABEL -> "Reading Nutrition Facts label with Gemini AI..."
                PhotoScanMode.FOOD_PLATE -> "Recognizing food items in photo with Gemini AI..."
            }

            val result = aiService.analyzeMeal(
                textDescription = promptAddition?.takeIf { it.isNotBlank() },
                imageBitmap = bitmap,
                scanMode = scanMode,
                useFirebaseAi = isFirebaseConfigured,
                customApiKey = _customApiKey.value.takeIf { it.isNotBlank() }
            )

            _isAnalyzing.value = false

            result.onSuccess { estimated ->
                val savedPath = saveImageToInternalStorage(bitmap)
                _reviewState.value = ReviewMealState(
                    id = null,
                    mealName = estimated.mealName,
                    calories = estimated.calories,
                    protein = estimated.protein,
                    carbs = estimated.carbs,
                    fats = estimated.fats,
                    fiber = estimated.fiber,
                    sugar = estimated.sugar,
                    mealType = estimated.mealType.ifBlank { guessMealTypeFromTime() },
                    servingDescription = estimated.servingDescription,
                    notes = estimated.notes,
                    photoBitmap = bitmap,
                    imagePath = savedPath,
                    aiEstimated = estimated.aiEstimated
                )
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Failed to analyze photo."
            }
        }
    }

    // ==========================================
    // MEAL CRUD, FAVORITES & QUICK RE-LOGGING
    // ==========================================

    fun openEditMeal(meal: MealRecord) {
        _reviewState.value = ReviewMealState(
            id = meal.id,
            mealName = meal.mealName,
            calories = meal.calories,
            protein = meal.proteinGrams,
            carbs = meal.carbsGrams,
            fats = meal.fatsGrams,
            fiber = meal.fiberGrams,
            sugar = meal.sugarGrams,
            mealType = meal.mealType,
            servingDescription = "Logged entry",
            notes = meal.notes,
            photoBitmap = null,
            imagePath = meal.localImagePath,
            aiEstimated = meal.aiEstimated,
            originalTimestamp = meal.timestamp
        )
    }

    fun logMealManually(
        name: String,
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        fiber: Double = 0.0,
        sugar: Double = 0.0,
        mealType: String = "Meal",
        notes: String = ""
    ) {
        viewModelScope.launch {
            val timestamp = calculateTimestampForSelectedDate(null)
            val meal = MealRecord(
                userId = currentUserId,
                mealName = MealValidation.sanitizeMealName(name),
                calories = calories.coerceAtLeast(0),
                proteinGrams = protein.coerceAtLeast(0.0),
                carbsGrams = carbs.coerceAtLeast(0.0),
                fatsGrams = fats.coerceAtLeast(0.0),
                fiberGrams = fiber.coerceAtLeast(0.0),
                sugarGrams = sugar.coerceAtLeast(0.0),
                mealType = MealValidation.normalizeMealType(mealType),
                timestamp = timestamp,
                localImagePath = "",
                notes = MealValidation.sanitizeNotes(notes),
                aiEstimated = false
            )
            repository.addMeal(currentUserId, meal)
                .onSuccess { showInfo("Saved \"${meal.mealName}\" to your cloud log") }
                .onFailure { err -> _errorMessage.value = err.localizedMessage ?: "Failed to save meal" }
        }
    }

    fun quickReLogMeal(
        mealName: String,
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        fiber: Double,
        sugar: Double,
        mealType: String,
        notes: String
    ) {
        viewModelScope.launch {
            val timestamp = calculateTimestampForSelectedDate(null)
            val meal = MealRecord(
                userId = currentUserId,
                mealName = MealValidation.sanitizeMealName(mealName),
                calories = calories.coerceAtLeast(0),
                proteinGrams = protein.coerceAtLeast(0.0),
                carbsGrams = carbs.coerceAtLeast(0.0),
                fatsGrams = fats.coerceAtLeast(0.0),
                fiberGrams = fiber.coerceAtLeast(0.0),
                sugarGrams = sugar.coerceAtLeast(0.0),
                mealType = MealValidation.normalizeMealType(mealType.ifBlank { guessMealTypeFromTime() }),
                timestamp = timestamp,
                localImagePath = "",
                notes = MealValidation.sanitizeNotes(notes),
                aiEstimated = false
            )
            repository.addMeal(currentUserId, meal)
                .onSuccess { showInfo("Re-logged \"${meal.mealName}\" (+${meal.calories} kcal)") }
                .onFailure { err -> _errorMessage.value = err.localizedMessage ?: "Failed to re-log meal" }
        }
    }

    fun saveReviewedMeal(
        name: String,
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        fiber: Double,
        sugar: Double,
        mealType: String,
        notes: String,
        saveToFavorites: Boolean = false
    ) {
        val currentReview = _reviewState.value ?: return
        viewModelScope.launch {
            val sanitizedName = MealValidation.sanitizeMealName(name)
            val normalizedType = MealValidation.normalizeMealType(mealType)
            val sanitizedNotes = MealValidation.sanitizeNotes(notes)

            val editId = currentReview.id
            val saveResult = if (editId != null) {
                repository.updateMeal(
                    userId = currentUserId,
                    mealId = editId,
                    mealName = sanitizedName,
                    calories = calories.coerceAtLeast(0),
                    proteinGrams = protein.coerceAtLeast(0.0),
                    carbsGrams = carbs.coerceAtLeast(0.0),
                    fatsGrams = fats.coerceAtLeast(0.0),
                    fiberGrams = fiber.coerceAtLeast(0.0),
                    sugarGrams = sugar.coerceAtLeast(0.0),
                    mealType = normalizedType,
                    notes = sanitizedNotes
                )
            } else {
                val timestamp = calculateTimestampForSelectedDate(currentReview.originalTimestamp)
                val meal = MealRecord(
                    userId = currentUserId,
                    mealName = sanitizedName,
                    calories = calories.coerceAtLeast(0),
                    proteinGrams = protein.coerceAtLeast(0.0),
                    carbsGrams = carbs.coerceAtLeast(0.0),
                    fatsGrams = fats.coerceAtLeast(0.0),
                    fiberGrams = fiber.coerceAtLeast(0.0),
                    sugarGrams = sugar.coerceAtLeast(0.0),
                    mealType = normalizedType,
                    timestamp = timestamp,
                    localImagePath = currentReview.imagePath,
                    notes = sanitizedNotes,
                    aiEstimated = currentReview.aiEstimated
                )
                repository.addMeal(currentUserId, meal).map { Unit }
            }

            saveResult.onSuccess {
                if (saveToFavorites && !isMatchingFavorite(sanitizedName, calories)) {
                    repository.addFavorite(
                        currentUserId,
                        FavoriteMeal(
                            userId = currentUserId,
                            mealName = sanitizedName,
                            calories = calories.coerceAtLeast(0),
                            proteinGrams = protein.coerceAtLeast(0.0),
                            carbsGrams = carbs.coerceAtLeast(0.0),
                            fatsGrams = fats.coerceAtLeast(0.0),
                            fiberGrams = fiber.coerceAtLeast(0.0),
                            sugarGrams = sugar.coerceAtLeast(0.0),
                            mealType = normalizedType,
                            notes = sanitizedNotes
                        )
                    )
                }
                val actionMsg = if (editId != null) {
                    "Updated \"$sanitizedName\""
                } else if (saveToFavorites) {
                    "Saved \"$sanitizedName\" to log & favorites"
                } else {
                    "Saved \"$sanitizedName\" to your daily log"
                }
                showInfo(actionMsg)
                _reviewState.value = null
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Failed to save meal"
            }
        }
    }

    fun toggleFavoriteForMeal(meal: MealRecord) {
        viewModelScope.launch {
            val existing = favorites.value.firstOrNull {
                it.mealName.equals(meal.mealName, ignoreCase = true) && it.calories == meal.calories
            }
            if (existing != null) {
                repository.deleteFavorite(currentUserId, existing.id)
                    .onSuccess { showInfo("Removed \"${meal.mealName}\" from Favorites") }
                    .onFailure { err -> _errorMessage.value = err.localizedMessage ?: "Failed to remove favorite" }
            } else {
                repository.addFavorite(
                    currentUserId,
                    FavoriteMeal(
                        userId = currentUserId,
                        mealName = meal.mealName,
                        calories = meal.calories,
                        proteinGrams = meal.proteinGrams,
                        carbsGrams = meal.carbsGrams,
                        fatsGrams = meal.fatsGrams,
                        fiberGrams = meal.fiberGrams,
                        sugarGrams = meal.sugarGrams,
                        mealType = meal.mealType,
                        notes = meal.notes
                    )
                ).onSuccess {
                    showInfo("Added \"${meal.mealName}\" to Favorites")
                }.onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Failed to save favorite"
                }
            }
        }
    }

    fun removeFavorite(favorite: FavoriteMeal) {
        viewModelScope.launch {
            repository.deleteFavorite(currentUserId, favorite.id)
                .onSuccess { showInfo("Removed \"${favorite.mealName}\" from Favorites") }
                .onFailure { err -> _errorMessage.value = err.localizedMessage ?: "Failed to remove favorite" }
        }
    }

    private fun isMatchingFavorite(name: String, calories: Int): Boolean {
        return favorites.value.any {
            it.mealName.equals(name, ignoreCase = true) && it.calories == calories
        }
    }

    fun deleteMeal(meal: MealRecord) {
        viewModelScope.launch {
            if (meal.localImagePath.isNotBlank()) {
                deletePhotoFile(meal.localImagePath)
            }
            repository.deleteMeal(currentUserId, meal.id)
                .onSuccess { showInfo("Meal deleted") }
                .onFailure { err -> _errorMessage.value = err.localizedMessage ?: "Failed to delete meal" }
        }
    }

    fun dismissReview() {
        _reviewState.value = null
    }

    // ==========================================
    // HYDRATION & DAILY GOALS
    // ==========================================

    fun adjustWater(deltaMl: Int) {
        viewModelScope.launch {
            val dateKey = SummaryCalculator.formatDateKey(_selectedDateMillis.value)
            repository.adjustWaterIntake(currentUserId, dateKey, deltaMl)
                .onFailure { err ->
                    _errorMessage.value = err.localizedMessage ?: "Failed to update water intake"
                }
        }
    }

    fun updateGoals(
        calories: Int,
        protein: Double,
        carbs: Double,
        fats: Double,
        waterMl: Int = macroGoals.value.targetWaterMl
    ) {
        viewModelScope.launch {
            repository.saveMacroGoals(
                userId = currentUserId,
                targetCalories = calories.coerceIn(500, 15_000),
                targetProtein = protein.coerceIn(10.0, 800.0),
                targetCarbs = carbs.coerceIn(0.0, 1500.0),
                targetFats = fats.coerceIn(5.0, 600.0),
                targetWaterMl = waterMl.coerceIn(250, 15_000)
            ).onSuccess {
                showInfo("Daily macro & hydration targets synced")
            }.onFailure { err ->
                _errorMessage.value = err.localizedMessage ?: "Failed to update goals"
            }
        }
    }

    fun clearError() {
        _errorMessage.value = null
    }

    fun clearInfo() {
        _infoMessage.value = null
    }

    private fun showInfo(msg: String) {
        _infoMessage.value = msg
        infoBannerJob?.cancel()
        infoBannerJob = viewModelScope.launch {
            delay(4500)
            if (_infoMessage.value == msg) {
                _infoMessage.value = null
            }
        }
    }

    // ==========================================
    // DATA EXPORT & IMPORT BACKUP
    // ==========================================

    suspend fun generateBackupJsonString(): String = withContext(Dispatchers.IO) {
        val meals = repository.getAllMealsOnce(currentUserId).getOrThrow()
        val goals = repository.getMacroGoalsOnce(currentUserId).getOrThrow()

        val root = JSONObject()
        root.put("appName", "NutriSnap")
        root.put("version", 3)
        root.put("exportedAt", SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).format(Date()))

        val goalsObj = JSONObject()
        goalsObj.put("targetCalories", goals.targetCalories)
        goalsObj.put("targetProtein", goals.targetProtein)
        goalsObj.put("targetCarbs", goals.targetCarbs)
        goalsObj.put("targetFats", goals.targetFats)
        goalsObj.put("targetWaterMl", goals.targetWaterMl)
        root.put("macroGoals", goalsObj)

        val mealsArray = JSONArray()
        for (m in meals) {
            val mObj = JSONObject()
            mObj.put("mealName", m.mealName)
            mObj.put("calories", m.calories)
            mObj.put("proteinGrams", m.proteinGrams)
            mObj.put("carbsGrams", m.carbsGrams)
            mObj.put("fatsGrams", m.fatsGrams)
            mObj.put("fiberGrams", m.fiberGrams)
            mObj.put("sugarGrams", m.sugarGrams)
            mObj.put("mealType", m.mealType)
            mObj.put("timestamp", m.timestamp)
            mObj.put("notes", m.notes)
            mObj.put("aiEstimated", m.aiEstimated)
            mealsArray.put(mObj)
        }
        root.put("meals", mealsArray)
        root.toString(2)
    }

    fun exportBackupToUri(uri: Uri, context: Context) {
        viewModelScope.launch {
            try {
                val jsonString = generateBackupJsonString()
                withContext(Dispatchers.IO) {
                    context.contentResolver.openOutputStream(uri)?.use { stream ->
                        stream.write(jsonString.toByteArray(Charsets.UTF_8))
                    }
                }
                showInfo("Backup successfully exported!")
            } catch (e: Exception) {
                _errorMessage.value = "Failed to export backup: ${e.localizedMessage}"
            }
        }
    }

    fun prepareImportFromUri(uri: Uri, context: Context) {
        viewModelScope.launch {
            try {
                val jsonContent = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { stream ->
                        BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).readText()
                    } ?: throw IllegalStateException("Could not open file")
                }
                _pendingImport.value = parseBackupJsonContent(jsonContent)
            } catch (e: Exception) {
                _errorMessage.value = "Failed to parse backup file: ${e.localizedMessage}"
            }
        }
    }

    fun parseBackupJsonContent(jsonStr: String): BackupImportPreview {
        val root = JSONObject(jsonStr)
        val goalsObj = root.optJSONObject("macroGoals")
        val goals = if (goalsObj != null) {
            MacroGoals(
                userId = currentUserId,
                targetCalories = goalsObj.optInt("targetCalories", 2000).coerceIn(500, 15_000),
                targetProtein = goalsObj.optDouble("targetProtein", 150.0).coerceIn(10.0, 800.0),
                targetCarbs = goalsObj.optDouble("targetCarbs", 200.0).coerceIn(0.0, 1500.0),
                targetFats = goalsObj.optDouble("targetFats", 65.0).coerceIn(5.0, 600.0),
                targetWaterMl = goalsObj.optInt("targetWaterMl", 2500).coerceIn(250, 15_000)
            )
        } else {
            MacroGoals(userId = currentUserId)
        }

        val mealsList = mutableListOf<MealRecord>()
        val mealsArray = root.optJSONArray("meals")
        if (mealsArray != null) {
            for (i in 0 until mealsArray.length()) {
                val mObj = mealsArray.getJSONObject(i)
                val aiFlag = if (mObj.has("aiEstimated")) {
                    mObj.optBoolean("aiEstimated", true)
                } else {
                    mObj.optBoolean("isAiEstimated", true)
                }
                mealsList.add(
                    MealRecord(
                        userId = currentUserId,
                        mealName = MealValidation.sanitizeMealName(mObj.optString("mealName", "Logged Meal")),
                        calories = mObj.optInt("calories", 0).coerceIn(0, 25_000),
                        proteinGrams = mObj.optDouble("proteinGrams", 0.0).coerceIn(0.0, 1000.0),
                        carbsGrams = mObj.optDouble("carbsGrams", 0.0).coerceIn(0.0, 2000.0),
                        fatsGrams = mObj.optDouble("fatsGrams", 0.0).coerceIn(0.0, 1000.0),
                        fiberGrams = mObj.optDouble("fiberGrams", 0.0).coerceIn(0.0, 500.0),
                        sugarGrams = mObj.optDouble("sugarGrams", 0.0).coerceIn(0.0, 1000.0),
                        mealType = MealValidation.normalizeMealType(mObj.optString("mealType", "Meal")),
                        timestamp = mObj.optLong("timestamp", System.currentTimeMillis()).coerceAtLeast(0L),
                        localImagePath = "",
                        notes = MealValidation.sanitizeNotes(mObj.optString("notes", "")),
                        aiEstimated = aiFlag
                    )
                )
            }
        }
        return BackupImportPreview(
            mealsCount = mealsList.size,
            meals = mealsList,
            goals = goals
        )
    }

    fun confirmImport() {
        val pending = _pendingImport.value ?: return
        viewModelScope.launch {
            repository.importBackupData(currentUserId, pending.goals, pending.meals)
                .onSuccess {
                    _pendingImport.value = null
                    showInfo("Data restored to cloud! (${pending.mealsCount} meals imported)")
                    _selectedDateMillis.value = System.currentTimeMillis()
                }
                .onFailure { e ->
                    _errorMessage.value = "Failed to restore data: ${e.localizedMessage}"
                }
        }
    }

    fun cancelImport() {
        _pendingImport.value = null
    }

    // ==========================================
    // PIN LOCK & SECURITY
    // ==========================================

    private fun hashPin(pin: String, salt: String): String {
        val md = MessageDigest.getInstance("SHA-256")
        val bytes = md.digest((pin + salt).toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    fun verifyPin(inputPin: String): Boolean {
        if (!_isPinEnabled.value) {
            _isUnlocked.value = true
            return true
        }
        val storedHash = prefs.getString("pin_hash", null) ?: return false
        val storedSalt = prefs.getString("pin_salt", "") ?: ""
        val matches = hashPin(inputPin, storedSalt) == storedHash
        if (matches) {
            _isUnlocked.value = true
        }
        return matches
    }

    fun setPin(newPin: String): Boolean {
        if (newPin.length !in 4..6 || !newPin.all { it.isDigit() }) {
            return false
        }
        val salt = UUID.randomUUID().toString()
        val hash = hashPin(newPin, salt)
        prefs.edit()
            .putBoolean("pin_lock_enabled", true)
            .putString("pin_hash", hash)
            .putString("pin_salt", salt)
            .apply()

        _isPinEnabled.value = true
        _isUnlocked.value = true
        showInfo("PIN lock enabled successfully")
        return true
    }

    fun changePin(currentPin: String, newPin: String): Boolean {
        val storedHash = prefs.getString("pin_hash", null) ?: return false
        val storedSalt = prefs.getString("pin_salt", "") ?: ""
        if (hashPin(currentPin, storedSalt) != storedHash) {
            return false
        }
        if (newPin.length !in 4..6 || !newPin.all { it.isDigit() }) {
            return false
        }
        val newSalt = UUID.randomUUID().toString()
        val newHash = hashPin(newPin, newSalt)
        prefs.edit()
            .putString("pin_hash", newHash)
            .putString("pin_salt", newSalt)
            .apply()

        _isUnlocked.value = true
        showInfo("PIN updated successfully")
        return true
    }

    fun removePin(currentPin: String): Boolean {
        val storedHash = prefs.getString("pin_hash", null) ?: return false
        val storedSalt = prefs.getString("pin_salt", "") ?: ""
        if (hashPin(currentPin, storedSalt) != storedHash) {
            return false
        }
        prefs.edit()
            .putBoolean("pin_lock_enabled", false)
            .remove("pin_hash")
            .remove("pin_salt")
            .apply()

        _isPinEnabled.value = false
        _isUnlocked.value = true
        showInfo("PIN lock removed")
        return true
    }

    fun lockApp() {
        if (_isPinEnabled.value) {
            _isUnlocked.value = false
        }
    }

    fun checkBackgroundTimeoutAndLock(backgroundTimestampMillis: Long) {
        if (_isPinEnabled.value && backgroundTimestampMillis > 0) {
            val elapsed = System.currentTimeMillis() - backgroundTimestampMillis
            if (elapsed >= 15_000L) {
                _isUnlocked.value = false
            }
        }
    }

    // ==========================================
    // HELPERS
    // ==========================================

    private fun calculateTimestampForSelectedDate(originalTimestamp: Long?): Long {
        if (originalTimestamp != null) return originalTimestamp
        val nowCal = Calendar.getInstance()
        val selectedCal = Calendar.getInstance().apply { timeInMillis = _selectedDateMillis.value }

        val isSameDay = nowCal.get(Calendar.YEAR) == selectedCal.get(Calendar.YEAR) &&
            nowCal.get(Calendar.DAY_OF_YEAR) == selectedCal.get(Calendar.DAY_OF_YEAR)

        return if (isSameDay) {
            System.currentTimeMillis()
        } else {
            selectedCal.apply {
                set(Calendar.HOUR_OF_DAY, nowCal.get(Calendar.HOUR_OF_DAY))
                set(Calendar.MINUTE, nowCal.get(Calendar.MINUTE))
                set(Calendar.SECOND, nowCal.get(Calendar.SECOND))
            }.timeInMillis
        }
    }

    private fun guessMealTypeFromTime(): String {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        return when (hour) {
            in 5..10 -> "Breakfast"
            in 11..14 -> "Lunch"
            in 15..17 -> "Snack"
            in 18..22 -> "Dinner"
            else -> "Snack"
        }
    }

    private suspend fun saveImageToInternalStorage(bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        try {
            val photosDir = File(filesDir, "meal_photos")
            if (!photosDir.exists()) {
                photosDir.mkdirs()
            }
            val file = File(photosDir, "meal_${System.currentTimeMillis()}.jpg")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out)
            }
            file.absolutePath
        } catch (_: Exception) {
            ""
        }
    }

    private suspend fun deletePhotoFile(path: String) = withContext(Dispatchers.IO) {
        try {
            val file = File(path)
            if (file.exists()) {
                file.delete()
            }
        } catch (_: Exception) {
            // non-fatal cleanup
        }
    }

    companion object {
        fun getWeekRange(anchorMillis: Long): Pair<Long, Long> = SummaryCalculator.getWeekRange(anchorMillis)
        fun getMonthRange(anchorMillis: Long): Pair<Long, Long> = SummaryCalculator.getMonthRange(anchorMillis)
        fun computeSummaryUiState(
            mode: SummaryMode,
            anchorMillis: Long,
            meals: List<MealRecord>,
            waterLogs: List<WaterLog> = emptyList()
        ): SummaryUiState = SummaryCalculator.computeSummaryUiState(mode, anchorMillis, meals, waterLogs)
    }
}
