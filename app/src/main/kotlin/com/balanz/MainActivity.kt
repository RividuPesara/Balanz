package com.balanz

import android.content.Intent
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.balanz.core.designsystem.component.GlowBackground
import com.balanz.core.designsystem.theme.BalanzTheme
import com.balanz.core.notifications.OpenRequest
import com.balanz.core.notifications.OpenTarget
import com.balanz.core.notifications.TxnNotifier
import com.balanz.core.sms.SmsCatchUp
import com.balanz.feature.onboarding.OnboardingRoute
import com.balanz.feature.recovery.RecoveryRoute
import com.balanz.feature.settings.update.WhatsNewDialog
import com.balanz.navigation.BalanzMain
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {
    private val appViewModel: AppViewModel by viewModels()

    private var openRequest by mutableStateOf<OpenRequest?>(null)
    @Inject lateinit var catchUp: SmsCatchUp

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // a restored activity already handled the tap that started it
        if (savedInstanceState == null) openRequest = requestOf(intent)
        // the app is always light, so the bar icons stay dark in the phone's dark mode too
        val bars = SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
        enableEdgeToEdge(statusBarStyle = bars, navigationBarStyle = bars)
        // three button navigation otherwise gets a grey scrim drawn over the floating bar
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) window.isNavigationBarContrastEnforced = false
        setContent {
            val state by appViewModel.state.collectAsStateWithLifecycle()
            val news by appViewModel.news.collectAsStateWithLifecycle()
            BalanzTheme {
                when (val s = state) {
                    AppState.Loading -> GlowBackground {}
                    is AppState.Recovery -> RecoveryRoute(s.error)
                    AppState.Onboarding -> OnboardingRoute()
                    AppState.Main -> {
                        BalanzMain(openRequest, onOpened = { openRequest = null })
                        news?.let { WhatsNewDialog(it, appViewModel::newsSeen) }
                    }
                }
            }
        }
    }

    // also right after sms access is allowed, that dialog only pauses the app
    override fun onResume() {
        super.onResume()
        catchUp.run()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requestOf(intent)?.let { openRequest = it }
    }

    private fun requestOf(intent: Intent?): OpenRequest? =
        intent?.getStringExtra(TxnNotifier.EXTRA_OPEN)?.let { name -> OpenTarget.entries.firstOrNull { it.name == name } }
            ?.let { OpenRequest(it, intent.getLongExtra(TxnNotifier.EXTRA_ID, -1)) }
}
