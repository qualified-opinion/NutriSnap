package com.janreins.nutrisnap

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.janreins.nutrisnap.data.model.MacroGoals
import com.janreins.nutrisnap.data.model.MealRecord
import com.janreins.nutrisnap.ui.components.MacroDashboard
import com.janreins.nutrisnap.ui.theme.NutriSnapTheme
import com.github.takahirom.roborazzi.RobolectricDeviceQualifiers
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = RobolectricDeviceQualifiers.Pixel8, sdk = [36])
class GreetingScreenshotTest {

  @get:Rule val composeTestRule = createComposeRule()

  @Test
  fun greeting_screenshot() {
    composeTestRule.setContent {
      NutriSnapTheme {
        MacroDashboard(
          meals = listOf(
            MealRecord(
              id = "meal-1",
              userId = "test-uid",
              mealName = "Oatmeal with Berries",
              calories = 350,
              proteinGrams = 12.0,
              carbsGrams = 55.0,
              fatsGrams = 6.0
            )
          ),
          goals = MacroGoals(
            userId = "test-uid",
            targetCalories = 2000,
            targetProtein = 150.0,
            targetCarbs = 200.0,
            targetFats = 65.0,
            targetWaterMl = 2500
          )
        )
      }
    }

    composeTestRule.onRoot().captureRoboImage(filePath = "src/test/screenshots/greeting.png")
  }
}
