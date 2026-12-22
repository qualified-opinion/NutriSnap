package com.janreins.nutrisnap

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.janreins.nutrisnap.data.ai.GeminiMealService
import com.janreins.nutrisnap.data.firebase.configureAppCheck
import com.janreins.nutrisnap.data.repository.FirestoreNutriRepository
import com.janreins.nutrisnap.data.repository.LocalNutriDataSource
import com.janreins.nutrisnap.ui.auth.authStateFlow
import com.janreins.nutrisnap.ui.navigation.NutriNavGraph
import com.janreins.nutrisnap.ui.screens.AuthScreen
import com.janreins.nutrisnap.ui.theme.NutriSnapTheme
import com.janreins.nutrisnap.ui.viewmodel.NutriViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.flow.flowOf
import java.io.File

class MainActivity : ComponentActivity() {

    private var lastBackgroundTimeMillis: Long = 0L
    private var resumeTriggerMillis by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must run before any Firebase AI Logic / App Check / ViewModel initialization
        val isFirebaseReady = configureAppCheck(this, intent)

        enableEdgeToEdge()

        val prefs = getSharedPreferences("nutrisnap_user_preferences", Context.MODE_PRIVATE)
        val localRepository = LocalNutriDataSource(File(applicationContext.filesDir, "nutrisnap_local_data.json"))
        val cloudRepository = if (isFirebaseReady) {
            runCatching { FirestoreNutriRepository(applicationContext) }.getOrNull()
        } else {
            null
        }
        val aiService = GeminiMealService()

        setContent {
            var isDarkMode by remember {
                mutableStateOf(prefs.getBoolean("dark_theme_enabled", false))
            }
            var useLocalMode by remember {
                mutableStateOf(
                    prefs.getBoolean("local_test_mode_enabled", false) || !isFirebaseReady
                )
            }

            val authFlow = remember(isFirebaseReady) {
                if (isFirebaseReady) {
                    runCatching { Firebase.auth.authStateFlow() }.getOrDefault(flowOf<FirebaseUser?>(null))
                } else {
                    flowOf<FirebaseUser?>(null)
                }
            }
            val initialUser = remember(isFirebaseReady) {
                if (isFirebaseReady) runCatching { Firebase.auth.currentUser }.getOrNull() else null
            }
            val currentUser by authFlow.collectAsStateWithLifecycle(initialValue = initialUser)

            NutriSnapTheme(darkTheme = isDarkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val signedInUser = currentUser
                    val activeSession = when {
                        signedInUser != null && cloudRepository != null -> ActiveSession(
                            sessionKey = "cloud_${signedInUser.uid}",
                            userId = signedInUser.uid,
                            displayName = signedInUser.displayName.orEmpty(),
                            email = signedInUser.email.orEmpty(),
                            isCloudSynced = true
                        )
                        useLocalMode -> ActiveSession(
                            sessionKey = "local_mode",
                            userId = LocalNutriDataSource.LOCAL_USER_ID,
                            displayName = "Local Tester",
                            email = "Saved on this device",
                            isCloudSynced = false
                        )
                        else -> null
                    }

                    if (activeSession == null) {
                        AuthScreen(
                            isFirebaseConfigured = isFirebaseReady && cloudRepository != null,
                            onContinueLocalMode = {
                                prefs.edit().putBoolean("local_test_mode_enabled", true).apply()
                                useLocalMode = true
                            }
                        )
                    } else {
                        key(activeSession.sessionKey) {
                            val activeRepo = if (activeSession.isCloudSynced && cloudRepository != null) {
                                cloudRepository
                            } else {
                                localRepository
                            }
                            val factory = remember(activeSession.sessionKey) {
                                viewModelFactory {
                                    initializer {
                                        NutriViewModel(
                                            repository = activeRepo,
                                            aiService = aiService,
                                            prefs = prefs,
                                            filesDir = applicationContext.filesDir,
                                            currentUserId = activeSession.userId,
                                            userDisplayName = activeSession.displayName,
                                            userEmail = activeSession.email,
                                            isCloudSynced = activeSession.isCloudSynced,
                                            isFirebaseConfigured = isFirebaseReady && cloudRepository != null,
                                            onThemeChanged = { enabled -> isDarkMode = enabled }
                                        )
                                    }
                                }
                            }
                            val nutriViewModel: NutriViewModel = viewModel(
                                key = "nutri_vm_${activeSession.sessionKey}",
                                factory = factory
                            )

                            LaunchedEffect(resumeTriggerMillis) {
                                if (resumeTriggerMillis > 0L) {
                                    nutriViewModel.checkBackgroundTimeoutAndLock(resumeTriggerMillis)
                                }
                            }

                            NutriNavGraph(
                                viewModel = nutriViewModel,
                                onExitLocalMode = {
                                    prefs.edit().putBoolean("local_test_mode_enabled", false).apply()
                                    useLocalMode = false
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onStop() {
        super.onStop()
        lastBackgroundTimeMillis = System.currentTimeMillis()
    }

    override fun onStart() {
        super.onStart()
        if (lastBackgroundTimeMillis > 0L) {
            resumeTriggerMillis = lastBackgroundTimeMillis
        }
    }
}

private data class ActiveSession(
    val sessionKey: String,
    val userId: String,
    val displayName: String,
    val email: String,
    val isCloudSynced: Boolean
)
