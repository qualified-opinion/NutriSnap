package com.janreins.nutrisnap

import android.app.Application
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.janreins.nutrisnap.data.ai.GeminiMealService
import com.janreins.nutrisnap.ui.viewmodel.NutriViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PinLockTest {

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
    fun `default state when no PIN is set - PIN lock disabled and app unlocked`() {
        assertFalse(viewModel.isPinEnabled.value)
        assertTrue(viewModel.isUnlocked.value)
    }

    @Test
    fun `setting valid PIN enables PIN lock`() {
        val success = viewModel.setPin("1234")
        assertTrue(success)
        assertTrue(viewModel.isPinEnabled.value)
        assertTrue(viewModel.isUnlocked.value)
    }

    @Test
    fun `setting invalid PIN fails`() {
        assertFalse(viewModel.setPin("12"))
        assertFalse(viewModel.setPin("abcd"))
        assertFalse(viewModel.setPin("1234567"))
        assertFalse(viewModel.isPinEnabled.value)
    }

    @Test
    fun `locking app requires PIN verification to unlock`() {
        viewModel.setPin("4321")
        viewModel.lockApp()

        assertFalse(viewModel.isUnlocked.value)
        assertFalse(viewModel.verifyPin("0000"))
        assertFalse(viewModel.isUnlocked.value)

        assertTrue(viewModel.verifyPin("4321"))
        assertTrue(viewModel.isUnlocked.value)
    }

    @Test
    fun `changing PIN with correct current PIN succeeds`() {
        viewModel.setPin("1111")
        assertFalse(viewModel.changePin("9999", "2222"))
        assertTrue(viewModel.changePin("1111", "2222"))

        viewModel.lockApp()
        assertFalse(viewModel.verifyPin("1111"))
        assertTrue(viewModel.verifyPin("2222"))
    }

    @Test
    fun `removing PIN requires correct current PIN`() {
        viewModel.setPin("5555")
        assertFalse(viewModel.removePin("0000"))
        assertTrue(viewModel.isPinEnabled.value)

        assertTrue(viewModel.removePin("5555"))
        assertFalse(viewModel.isPinEnabled.value)
        assertTrue(viewModel.isUnlocked.value)
    }

    @Test
    fun `background timeout triggers re-lock when PIN is enabled`() {
        viewModel.setPin("1234")
        assertTrue(viewModel.isUnlocked.value)

        val fiveSecsAgo = System.currentTimeMillis() - 5_000L
        viewModel.checkBackgroundTimeoutAndLock(fiveSecsAgo)
        assertTrue(viewModel.isUnlocked.value)

        val sixteenSecsAgo = System.currentTimeMillis() - 16_000L
        viewModel.checkBackgroundTimeoutAndLock(sixteenSecsAgo)
        assertFalse(viewModel.isUnlocked.value)
    }
}
