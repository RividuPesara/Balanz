package com.balanz

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.feature.onboarding.OnboardingRoute
import com.balanz.feature.recovery.RecoveryRoute
import com.balanz.navigation.BalanzMain
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val appViewModel: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val state by appViewModel.state.collectAsStateWithLifecycle()
            BalanzTheme {
                when (val s = state) {
                    AppState.Loading -> GlowBackground {}
                    is AppState.Recovery -> RecoveryRoute(s.error)
                    AppState.Onboarding -> OnboardingRoute()
                    AppState.Main -> BalanzMain()
                }
            }
        }
    }
}
