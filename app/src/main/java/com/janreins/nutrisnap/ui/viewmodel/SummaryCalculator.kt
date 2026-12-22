package com.janreins.nutrisnap.ui.viewmodel

import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.data.model.WaterLog
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

enum class SummaryMode { WEEK, MONTH }

data class DailyCalorieBar(
    val dayLabel: String,
    val fullDateFormatted: String,
    val totalCalories: Int,
    val isToday: Boolean,
    val startOfDayMillis: Long
)

data class SummaryUiState(
    val mode: SummaryMode = SummaryMode.WEEK,
    val anchorDateMillis: Long = System.currentTimeMillis(),
    val periodLabel: String = "",
    val startDateMillis: Long = 0L,
    val endDateMillis: Long = 0L,
    val daysInPeriod: Int = 7,
    val loggedDaysCount: Int = 0,
    val totalCalories: Int = 0,
    val totalProtein: Float = 0f,
    val totalCarbs: Float = 0f,
    val totalFats: Float = 0f,
    val totalFiber: Float = 0f,
    val totalSugar: Float = 0f,
    val avgCalories: Int = 0,
    val avgProtein: Float = 0f,
    val avgCarbs: Float = 0f,
    val avgFats: Float = 0f,
    val avgFiber: Float = 0f,
    val avgSugar: Float = 0f,
    val totalWaterMl: Int = 0,
    val avgWaterMl: Int = 0,
    val waterLoggedDaysCount: Int = 0,
    val dailyCalorieBars: List<DailyCalorieBar> = emptyList(),
    val breakfastCount: Int = 0,
    val lunchCount: Int = 0,
    val dinnerCount: Int = 0,
    val snackCount: Int = 0,
    val isEmpty: Boolean = true
)

object SummaryCalculator {

    fun formatDateKey(millis: Long): String {
        return SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(millis))
    }

    fun getDayRange(millis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance().apply { timeInMillis = millis }
        val start = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        val end = (cal.clone() as Calendar).apply {
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis

        return Pair(start, end)
    }

    fun getWeekRange(anchorMillis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance(Locale.getDefault())
        cal.timeInMillis = anchorMillis
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)

        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val daysFromMonday = if (dayOfWeek == Calendar.SUNDAY) 6 else dayOfWeek - Calendar.MONDAY
        cal.add(Calendar.DAY_OF_YEAR, -daysFromMonday)
        val startMillis = cal.timeInMillis

        cal.add(Calendar.DAY_OF_YEAR, 6)
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
        val endMillis = cal.timeInMillis

        return Pair(startMillis, endMillis)
    }

    fun getMonthRange(anchorMillis: Long): Pair<Long, Long> {
        val cal = Calendar.getInstance(Locale.getDefault())
        cal.timeInMillis = anchorMillis
        cal.set(Calendar.DAY_OF_MONTH, 1)
        cal.set(Calendar.HOUR_OF_DAY, 0)
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val startMillis = cal.timeInMillis

        val maxDay = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        cal.set(Calendar.DAY_OF_MONTH, maxDay)
        cal.set(Calendar.HOUR_OF_DAY, 23)
        cal.set(Calendar.MINUTE, 59)
        cal.set(Calendar.SECOND, 59)
        cal.set(Calendar.MILLISECOND, 999)
        val endMillis = cal.timeInMillis

        return Pair(startMillis, endMillis)
    }

    fun computeSummaryUiState(
        mode: SummaryMode,
        anchorMillis: Long,
        meals: List<MealRecord>,
        waterLogs: List<WaterLog> = emptyList()
    ): SummaryUiState {
        val (startMillis, endMillis) = when (mode) {
            SummaryMode.WEEK -> getWeekRange(anchorMillis)
            SummaryMode.MONTH -> getMonthRange(anchorMillis)
        }

        val calStart = Calendar.getInstance(Locale.getDefault()).apply { timeInMillis = startMillis }
        val calEnd = Calendar.getInstance(Locale.getDefault()).apply { timeInMillis = endMillis }

        val daysInPeriod = when (mode) {
            SummaryMode.WEEK -> 7
            SummaryMode.MONTH -> calStart.getActualMaximum(Calendar.DAY_OF_MONTH)
        }

        val periodLabel = when (mode) {
            SummaryMode.WEEK -> {
                val sameMonth = calStart.get(Calendar.MONTH) == calEnd.get(Calendar.MONTH)
                val sameYear = calStart.get(Calendar.YEAR) == calEnd.get(Calendar.YEAR)
                val monthFormat = SimpleDateFormat("MMM", Locale.getDefault())
                val dayFormat = SimpleDateFormat("d", Locale.getDefault())
                val yearFormat = SimpleDateFormat("yyyy", Locale.getDefault())

                val startMonth = monthFormat.format(calStart.time)
                val startDay = dayFormat.format(calStart.time)
                val endMonth = monthFormat.format(calEnd.time)
                val endDay = dayFormat.format(calEnd.time)
                val year = yearFormat.format(calStart.time)

                if (sameMonth && sameYear) {
                    "$startMonth $startDay–$endDay, $year"
                } else if (sameYear) {
                    "$startMonth $startDay – $endMonth $endDay, $year"
                } else {
                    val endYear = yearFormat.format(calEnd.time)
                    "$startMonth $startDay, $year – $endMonth $endDay, $endYear"
                }
            }
            SummaryMode.MONTH -> {
                SimpleDateFormat("MMMM yyyy", Locale.getDefault()).format(calStart.time)
            }
        }

        val totalCals = meals.sumOf { it.calories }
        val totalProt = meals.sumOf { it.proteinGrams }.toFloat()
        val totalCarb = meals.sumOf { it.carbsGrams }.toFloat()
        val totalFat = meals.sumOf { it.fatsGrams }.toFloat()
        val totalFib = meals.sumOf { it.fiberGrams }.toFloat()
        val totalSug = meals.sumOf { it.sugarGrams }.toFloat()

        val divisor = daysInPeriod.coerceAtLeast(1)
        val avgCals = (totalCals.toDouble() / divisor).roundToInt()
        val avgProt = totalProt / divisor
        val avgCarb = totalCarb / divisor
        val avgFat = totalFat / divisor
        val avgFib = totalFib / divisor
        val avgSug = totalSug / divisor

        val totalWater = waterLogs.sumOf { it.amountMl }
        val waterLoggedDays = waterLogs.count { it.amountMl > 0 }
        val avgWater = (totalWater.toDouble() / divisor).roundToInt()

        var bCount = 0
        var lCount = 0
        var dCount = 0
        var sCount = 0
        meals.forEach { m ->
            when (m.mealType.lowercase(Locale.getDefault()).trim()) {
                "breakfast" -> bCount++
                "lunch" -> lCount++
                "dinner" -> dCount++
                "snack" -> sCount++
                else -> sCount++
            }
        }

        val dailyBars = mutableListOf<DailyCalorieBar>()
        val todayCal = Calendar.getInstance(Locale.getDefault())
        val loopCal = Calendar.getInstance(Locale.getDefault()).apply { timeInMillis = startMillis }
        val loggedDaysSet = mutableSetOf<String>()

        for (i in 0 until daysInPeriod) {
            val dayStart = (loopCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis

            val dayEnd = (loopCal.clone() as Calendar).apply {
                set(Calendar.HOUR_OF_DAY, 23)
                set(Calendar.MINUTE, 59)
                set(Calendar.SECOND, 59)
                set(Calendar.MILLISECOND, 999)
            }.timeInMillis

            val dayMeals = meals.filter { it.timestamp in dayStart..dayEnd }
            val dayCals = dayMeals.sumOf { it.calories }

            val dayKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(loopCal.time)
            if (dayMeals.isNotEmpty()) {
                loggedDaysSet.add(dayKey)
            }

            val isToday = loopCal.get(Calendar.YEAR) == todayCal.get(Calendar.YEAR) &&
                loopCal.get(Calendar.DAY_OF_YEAR) == todayCal.get(Calendar.DAY_OF_YEAR)

            val dayLabel = when (mode) {
                SummaryMode.WEEK -> SimpleDateFormat("EEE", Locale.getDefault()).format(loopCal.time)
                SummaryMode.MONTH -> SimpleDateFormat("d", Locale.getDefault()).format(loopCal.time)
            }

            val fullDateFormatted = when (mode) {
                SummaryMode.WEEK -> SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(loopCal.time)
                SummaryMode.MONTH -> SimpleDateFormat("MMM d", Locale.getDefault()).format(loopCal.time)
            }

            dailyBars.add(
                DailyCalorieBar(
                    dayLabel = dayLabel,
                    fullDateFormatted = fullDateFormatted,
                    totalCalories = dayCals,
                    isToday = isToday,
                    startOfDayMillis = dayStart
                )
            )

            loopCal.add(Calendar.DAY_OF_YEAR, 1)
        }

        return SummaryUiState(
            mode = mode,
            anchorDateMillis = anchorMillis,
            periodLabel = periodLabel,
            startDateMillis = startMillis,
            endDateMillis = endMillis,
            daysInPeriod = daysInPeriod,
            loggedDaysCount = loggedDaysSet.size,
            totalCalories = totalCals,
            totalProtein = totalProt,
            totalCarbs = totalCarb,
            totalFats = totalFat,
            totalFiber = totalFib,
            totalSugar = totalSug,
            avgCalories = avgCals,
            avgProtein = avgProt,
            avgCarbs = avgCarb,
            avgFats = avgFat,
            avgFiber = avgFib,
            avgSugar = avgSug,
            totalWaterMl = totalWater,
            avgWaterMl = avgWater,
            waterLoggedDaysCount = waterLoggedDays,
            dailyCalorieBars = dailyBars,
            breakfastCount = bCount,
            lunchCount = lCount,
            dinnerCount = dCount,
            snackCount = sCount,
            isEmpty = meals.isEmpty() && totalWater == 0
        )
    }
}
