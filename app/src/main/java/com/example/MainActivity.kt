package com.example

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
import com.example.data.ai.GeminiMealService
import com.example.data.firebase.configureAppCheck
import com.example.data.repository.FirestoreNutriRepository
import com.example.ui.auth.authStateFlow
import com.example.ui.navigation.NutriNavGraph
import com.example.ui.screens.AuthScreen
import com.example.ui.theme.NutriSnapTheme
import com.example.ui.viewmodel.NutriViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

class MainActivity : ComponentActivity() {

    private var lastBackgroundTimeMillis: Long = 0L
    private var resumeTriggerMillis by mutableLongStateOf(0L)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Must run before any Firebase AI Logic / App Check / ViewModel initialization
        configureAppCheck(this, intent)

        enableEdgeToEdge()

        val prefs = getSharedPreferences("nutrisnap_user_preferences", Context.MODE_PRIVATE)
        val repository = FirestoreNutriRepository(applicationContext)
        val aiService = GeminiMealService()

        setContent {
            var isDarkMode by remember {
                mutableStateOf(prefs.getBoolean("dark_theme_enabled", false))
            }

            val authFlow = remember { Firebase.auth.authStateFlow() }
            val currentUser by authFlow.collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)

            NutriSnapTheme(darkTheme = isDarkMode) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val user = currentUser
                    if (user == null) {
                        AuthScreen()
                    } else {
                        key(user.uid) {
                            val factory = remember(user.uid) {
                                viewModelFactory {
                                    initializer {
                                        NutriViewModel(
                                            repository = repository,
                                            aiService = aiService,
                                            prefs = prefs,
                                            filesDir = applicationContext.filesDir,
                                            currentUserId = user.uid,
                                            userDisplayName = user.displayName.orEmpty(),
                                            userEmail = user.email.orEmpty(),
                                            onThemeChanged = { enabled -> isDarkMode = enabled }
                                        )
                                    }
                                }
                            }
                            val nutriViewModel: NutriViewModel = viewModel(
                                key = "nutri_vm_${user.uid}",
                                factory = factory
                            )

                            LaunchedEffect(resumeTriggerMillis) {
                                if (resumeTriggerMillis > 0L) {
                                    nutriViewModel.checkBackgroundTimeoutAndLock(resumeTriggerMillis)
                                }
                            }

                            NutriNavGraph(viewModel = nutriViewModel)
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
