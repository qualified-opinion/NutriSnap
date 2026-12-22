package com.janreins.nutrisnap

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.janreins.nutrisnap.data.ai.GeminiMealService
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.WaterLog
import com.janreins.nutrisnap.ui.viewmodel.NutriViewModel
import com.janreins.nutrisnap.ui.viewmodel.SummaryMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
import java.util.Calendar
import java.util.Locale

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class SummaryTest {

    private val testDispatcher = UnconfinedTestDispatcher()
    private lateinit var app: Application
    private lateinit var viewModel: NutriViewModel

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)
        app = ApplicationProvider.getApplicationContext<Application>()
        val prefs = app.getSharedPreferences("nutrisnap_user_preferences", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()

        viewModel = NutriViewModel(
            repository = FakeNutriDataSource(),
            aiService = GeminiMealService(),
            prefs = prefs,
            filesDir = app.filesDir,
            currentUserId = "test-uid"
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `getWeekRange calculates Monday to Sunday span`() {
        val anchorCal = Calendar.getInstance(Locale.US).apply {
            set(2026, Calendar.SEPTEMBER, 16, 14, 30, 0)
        }
        val (start, end) = NutriViewModel.getWeekRange(anchorCal.timeInMillis)

        val startCal = Calendar.getInstance(Locale.US).apply { timeInMillis = start }
        val endCal = Calendar.getInstance(Locale.US).apply { timeInMillis = end }

        assertEquals(Calendar.MONDAY, startCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(14, startCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(0, startCal.get(Calendar.HOUR_OF_DAY))

        assertEquals(Calendar.SUNDAY, endCal.get(Calendar.DAY_OF_WEEK))
        assertEquals(20, endCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(23, endCal.get(Calendar.HOUR_OF_DAY))
    }

    @Test
    fun `getMonthRange calculates 1st to last day of month`() {
        val anchorCal = Calendar.getInstance(Locale.US).apply {
            set(2026, Calendar.SEPTEMBER, 15, 10, 0, 0)
        }
        val (start, end) = NutriViewModel.getMonthRange(anchorCal.timeInMillis)

        val startCal = Calendar.getInstance(Locale.US).apply { timeInMillis = start }
        val endCal = Calendar.getInstance(Locale.US).apply { timeInMillis = end }

        assertEquals(1, startCal.get(Calendar.DAY_OF_MONTH))
        assertEquals(30, endCal.get(Calendar.DAY_OF_MONTH))
    }

    @Test
    fun `computeSummaryUiState correctly sums macros hydration and averages over period`() {
        val anchorCal = Calendar.getInstance(Locale.US).apply {
            set(2026, Calendar.SEPTEMBER, 16, 12, 0, 0)
        }
        val (startWeek, _) = NutriViewModel.getWeekRange(anchorCal.timeInMillis)

        val m1 = MealRecord(
            id = "1",
            userId = "test-uid",
            mealName = "Oatmeal",
            calories = 400,
            proteinGrams = 20.0,
            carbsGrams = 60.0,
            fatsGrams = 10.0,
            fiberGrams = 8.0,
            sugarGrams = 5.0,
            mealType = "Breakfast",
            timestamp = startWeek + 8 * 3600 * 1000L
        )
        val m2 = MealRecord(
            id = "2",
            userId = "test-uid",
            mealName = "Chicken Rice",
            calories = 600,
            proteinGrams = 40.0,
            carbsGrams = 40.0,
            fatsGrams = 20.0,
            fiberGrams = 2.0,
            sugarGrams = 1.0,
            mealType = "Lunch",
            timestamp = startWeek + 13 * 3600 * 1000L
        )
        val m3 = MealRecord(
            id = "3",
            userId = "test-uid",
            mealName = "Salmon Salad",
            calories = 700,
            proteinGrams = 50.0,
            carbsGrams = 50.0,
            fatsGrams = 25.0,
            fiberGrams = 5.0,
            sugarGrams = 2.0,
            mealType = "Dinner",
            timestamp = startWeek + 2 * 24 * 3600 * 1000L + 19 * 3600 * 1000L
        )
        val waterLogs = listOf(
            WaterLog(id = "2026-09-14", userId = "test-uid", dateKey = "2026-09-14", amountMl = 2100),
            WaterLog(id = "2026-09-16", userId = "test-uid", dateKey = "2026-09-16", amountMl = 1400)
        )

        val summary = NutriViewModel.computeSummaryUiState(
            SummaryMode.WEEK,
            anchorCal.timeInMillis,
            listOf(m1, m2, m3),
            waterLogs
        )

        assertFalse(summary.isEmpty)
        assertEquals(7, summary.daysInPeriod)
        assertEquals(2, summary.loggedDaysCount)
        assertEquals(1700, summary.totalCalories)
        assertEquals(110f, summary.totalProtein, 0.1f)
        assertEquals(150f, summary.totalCarbs, 0.1f)
        assertEquals(55f, summary.totalFats, 0.1f)
        assertEquals(243, summary.avgCalories)
        assertEquals(15.71f, summary.avgProtein, 0.1f)
        assertEquals(3500, summary.totalWaterMl)
        assertEquals(500, summary.avgWaterMl)
        assertEquals(2, summary.waterLoggedDaysCount)
        assertEquals(1, summary.breakfastCount)
        assertEquals(1, summary.lunchCount)
        assertEquals(1, summary.dinnerCount)
        assertEquals(0, summary.snackCount)
        assertEquals(7, summary.dailyCalorieBars.size)
        assertEquals(1000, summary.dailyCalorieBars[0].totalCalories)
        assertEquals(0, summary.dailyCalorieBars[1].totalCalories)
        assertEquals(700, summary.dailyCalorieBars[2].totalCalories)
    }

    @Test
    fun `empty meals yields friendly empty summary state`() {
        val summary = NutriViewModel.computeSummaryUiState(SummaryMode.WEEK, System.currentTimeMillis(), emptyList())
        assertTrue(summary.isEmpty)
        assertEquals(0, summary.totalCalories)
        assertEquals(0, summary.loggedDaysCount)
        assertEquals(7, summary.daysInPeriod)
    }

    @Test
    fun `switching mode and navigating period updates ViewModel state`() = runTest {
        assertEquals(SummaryMode.WEEK, viewModel.summaryMode.value)

        viewModel.setSummaryMode(SummaryMode.MONTH)
        assertEquals(SummaryMode.MONTH, viewModel.summaryMode.value)

        val initialAnchor = viewModel.summaryAnchorDateMillis.value
        viewModel.goToPreviousSummaryPeriod()
        val prevAnchor = viewModel.summaryAnchorDateMillis.value

        assertTrue(prevAnchor < initialAnchor)

        viewModel.resetToCurrentSummaryPeriod()
        assertEquals(viewModel.selectedDateMillis.value, viewModel.summaryAnchorDateMillis.value)
    }
}
