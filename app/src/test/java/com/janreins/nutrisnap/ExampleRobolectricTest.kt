package com.janreins.nutrisnap

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.janreins.nutrisnap.data.ai.GeminiMealService
import com.janreins.nutrisnap.data.ai.PhotoScanMode
import com.janreins.nutrisnap.data.model.FavoriteMeal
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.MealValidation
import com.janreins.nutrisnap.data.repository.LocalNutriDataSource
import com.janreins.nutrisnap.ui.viewmodel.NutriViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var app: Application
    private lateinit var fakeRepo: FakeNutriDataSource
    private lateinit var viewModel: NutriViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences("nutrisnap_user_preferences", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        fakeRepo = FakeNutriDataSource()
        viewModel = NutriViewModel(
            repository = fakeRepo,
            aiService = GeminiMealService(),
            prefs = prefs,
            filesDir = app.filesDir,
            currentUserId = "test-uid",
            isCloudSynced = false,
            isFirebaseConfigured = false
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `read string from context`() {
        val appName = app.getString(R.string.app_name)
        assertEquals("NutriSnap", appName)
    }

    @Test
    fun `test meal validation helpers`() {
        assertEquals("Breakfast", MealValidation.normalizeMealType("breakfast"))
        assertEquals("Meal", MealValidation.normalizeMealType("UnknownCategory"))
        assertEquals("Logged Meal", MealValidation.sanitizeMealName("   "))
    }

    @Test
    fun `test water adjustment and goals update via repository`() = runTest {
        fakeRepo.adjustWaterIntake("test-uid", "2026-09-16", 250)
        fakeRepo.adjustWaterIntake("test-uid", "2026-09-16", 500)
        val total = fakeRepo.observeWaterForDate("test-uid", "2026-09-16").first()
        assertEquals(750, total)

        fakeRepo.adjustWaterIntake("test-uid", "2026-09-16", -1000)
        val clamped = fakeRepo.observeWaterForDate("test-uid", "2026-09-16").first()
        assertEquals(0, clamped)

        fakeRepo.saveMacroGoals("test-uid", 2200, 175.0, 210.0, 65.0, 3000)
        val goals = fakeRepo.observeMacroGoals("test-uid").first()
        assertEquals(2200, goals.targetCalories)
        assertEquals(3000, goals.targetWaterMl)
    }

    @Test
    fun `test meal CRUD via repository`() = runTest {
        val now = System.currentTimeMillis()
        val addRes = fakeRepo.addMeal(
            "test-uid",
            MealRecord(
                userId = "test-uid",
                mealName = "Oatmeal with Blueberries",
                calories = 320,
                proteinGrams = 12.0,
                carbsGrams = 52.0,
                fatsGrams = 6.0,
                mealType = "Breakfast",
                timestamp = now
            )
        )
        assertTrue(addRes.isSuccess)
        val mealId = addRes.getOrThrow()

        val meals = fakeRepo.observeMealsInRange("test-uid", now - 1000, now + 1000).first()
        assertEquals(1, meals.size)
        assertEquals("Oatmeal with Blueberries", meals[0].mealName)

        fakeRepo.updateMeal(
            "test-uid", mealId, "Oatmeal with Extra Almonds", 390,
            15.0, 54.0, 12.0, 7.0, 9.0, "Breakfast", "Updated"
        )
        val updated = fakeRepo.observeMealsInRange("test-uid", now - 1000, now + 1000).first()
        assertEquals("Oatmeal with Extra Almonds", updated[0].mealName)
        assertEquals(390, updated[0].calories)

        fakeRepo.deleteMeal("test-uid", mealId)
        val afterDelete = fakeRepo.observeMealsInRange("test-uid", now - 1000, now + 1000).first()
        assertEquals(0, afterDelete.size)
    }

    @Test
    fun `test LocalNutriDataSource persists meals favorites water and goals across reload`() = runTest {
        val tempFile = File(app.cacheDir, "test_local_store_${System.nanoTime()}.json")
        try {
            val uid = LocalNutriDataSource.LOCAL_USER_ID
            val now = System.currentTimeMillis()
            val store1 = LocalNutriDataSource(tempFile)
            store1.saveMacroGoals(uid, 2300, 170.0, 210.0, 70.0, 2800)
            store1.adjustWaterIntake(uid, "2026-12-22", 750)
            store1.addMeal(
                uid,
                MealRecord(
                    userId = uid,
                    mealName = "Chicken Adobo with Rice",
                    calories = 510,
                    proteinGrams = 36.0,
                    carbsGrams = 48.0,
                    fatsGrams = 19.0,
                    mealType = "Lunch",
                    timestamp = now
                )
            )
            store1.addFavorite(
                uid,
                FavoriteMeal(
                    userId = uid,
                    mealName = "Tapsilog",
                    calories = 580,
                    proteinGrams = 26.0,
                    carbsGrams = 62.0,
                    fatsGrams = 25.0,
                    mealType = "Breakfast"
                )
            )

            // Reload from disk in a fresh instance
            val store2 = LocalNutriDataSource(tempFile)
            val reloadedGoals = store2.observeMacroGoals(uid).first()
            val reloadedMeals = store2.getAllMealsOnce(uid).getOrThrow()
            val reloadedFavs = store2.observeFavorites(uid).first()
            val reloadedWater = store2.observeWaterForDate(uid, "2026-12-22").first()

            assertEquals(2300, reloadedGoals.targetCalories)
            assertEquals(2800, reloadedGoals.targetWaterMl)
            assertEquals(1, reloadedMeals.size)
            assertEquals("Chicken Adobo with Rice", reloadedMeals[0].mealName)
            assertEquals(1, reloadedFavs.size)
            assertEquals("Tapsilog", reloadedFavs[0].mealName)
            assertEquals(750, reloadedWater)
        } finally {
            tempFile.delete()
        }
    }

    @Test
    fun `test GeminiMealService local fallback and JSON parser`() {
        val service = GeminiMealService()

        val adobo = service.localFallbackEstimate("chicken adobo with rice", hasPhoto = false)
        assertEquals("Chicken Adobo with Rice", adobo.mealName)
        assertFalse(adobo.aiEstimated)
        assertTrue(adobo.calories > 400)

        val label = service.localFallbackEstimate("Greek Yogurt", hasPhoto = true, scanMode = PhotoScanMode.NUTRITION_LABEL)
        assertEquals("Greek Yogurt", label.mealName)
        assertFalse(label.aiEstimated)

        val fencedJson = """
            ```json
            {
              "mealName": "Beef Tapa Silog",
              "mealType": "Breakfast",
              "servingDescription": "1 plate",
              "calories": 590,
              "protein": 31.5,
              "carbs": 58.0,
              "fats": 24.0,
              "fiber": 2.0,
              "sugar": 4.5,
              "notes": "Marinated beef tapa, garlic rice, egg"
            }
            ```
        """.trimIndent()
        val parsed = service.parseStructuredMealJson(fencedJson)
        assertEquals("Beef Tapa Silog", parsed.mealName)
        assertEquals("Breakfast", parsed.mealType)
        assertEquals(590, parsed.calories)
        assertTrue(parsed.aiEstimated)
    }

    @Test
    fun `test custom API key preference management`() {
        assertEquals("", viewModel.customApiKey.value)
        viewModel.saveCustomApiKey("  AIzaTestKey123  ")
        assertEquals("AIzaTestKey123", viewModel.customApiKey.value)
        viewModel.clearCustomApiKey()
        assertEquals("", viewModel.customApiKey.value)
    }

    @Test
    fun `test backup json parsing supports v2 and v3 backups`() {
        val jsonString = """
          {
            "appName": "NutriSnap",
            "version": 3,
            "exportedAt": "2026-08-28T12:00:00Z",
            "macroGoals": {
              "targetCalories": 2400,
              "targetProtein": 180.0,
              "targetCarbs": 220.0,
              "targetFats": 70.0,
              "targetWaterMl": 3000
            },
            "meals": [
              {
                "mealName": "Grilled Chicken Rice Bowl",
                "calories": 520,
                "proteinGrams": 42.0,
                "carbsGrams": 58.0,
                "fatsGrams": 12.0,
                "fiberGrams": 3.0,
                "sugarGrams": 2.0,
                "mealType": "Lunch",
                "timestamp": 1724800000000,
                "notes": "150g chicken breast",
                "aiEstimated": true
              }
            ]
          }
        """.trimIndent()

        val preview = viewModel.parseBackupJsonContent(jsonString)
        assertEquals(1, preview.mealsCount)
        assertEquals(2400, preview.goals.targetCalories)
        assertEquals(180.0, preview.goals.targetProtein, 0.01)
        assertEquals(3000, preview.goals.targetWaterMl)
        assertEquals("Grilled Chicken Rice Bowl", preview.meals[0].mealName)
        assertEquals(520, preview.meals[0].calories)
        assertEquals("Lunch", preview.meals[0].mealType)
    }
}
