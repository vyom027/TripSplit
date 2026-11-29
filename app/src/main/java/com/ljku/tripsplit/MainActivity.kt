package com.ljku.tripsplit

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ljku.tripsplit.domain.InviteLinks
import com.ljku.tripsplit.ui.design.LocalThemePreferences
import com.ljku.tripsplit.ui.design.TripSplitTheme
import com.ljku.tripsplit.ui.feature.intro.IntroSplash
import com.ljku.tripsplit.ui.feature.intro.introAppScale
import com.ljku.tripsplit.ui.navigation.AppNavigation
import com.ljku.tripsplit.ui.navigation.ExternalTarget

class MainActivity : ComponentActivity() {
    private var pendingInviteToken by mutableStateOf<String?>(null)
    private var externalTarget by mutableStateOf<ExternalTarget?>(null)
    private var showIntro by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Only handle the launch intent once; after rotation/process restore it was already handled.
        if (savedInstanceState == null) handleIntent(intent)

        // The line-draw intro plays on a fresh start from the launcher, unless animations are off.
        showIntro = savedInstanceState == null &&
            intent?.action == Intent.ACTION_MAIN &&
            Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

        val container = appContainer
        setContent {
            val themeMode by container.themePreferences.themeMode.collectAsStateWithLifecycle()
            CompositionLocalProvider(LocalThemePreferences provides container.themePreferences) {
                TripSplitTheme(themeMode = themeMode) {
                    val introProgress = remember { Animatable(if (showIntro) 0f else 1f) }
                    Box(Modifier.fillMaxSize()) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    val k = if (showIntro) introAppScale(introProgress.value) else 1f
                                    scaleX = k
                                    scaleY = k
                                },
                        ) {
                            AppNavigation(
                                pendingInviteToken = pendingInviteToken,
                                onInviteConsumed = { pendingInviteToken = null },
                                externalTarget = externalTarget,
                                onExternalTargetConsumed = { externalTarget = null }
                            )
                        }
                        if (showIntro) IntroSplash(introProgress, onFinished = { showIntro = false })
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        InviteLinks.parseToken(intent.data)?.let {
            pendingInviteToken = it
            return
        }
        val tripId = intent.getStringExtra(EXTRA_TRIP_ID) ?: return
        externalTarget = if (intent.getBooleanExtra(EXTRA_ADD_EXPENSE, false)) {
            ExternalTarget.AddExpense(tripId)
        } else {
            ExternalTarget.OpenTrip(tripId)
        }
    }

    companion object {
        /** Used by notifications and the home-screen widget. */
        const val EXTRA_TRIP_ID = "com.ljku.tripsplit.extra.TRIP_ID"
        const val EXTRA_ADD_EXPENSE = "com.ljku.tripsplit.extra.ADD_EXPENSE"

        fun openTripIntent(context: android.content.Context, tripId: String, addExpense: Boolean = false): Intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_TRIP_ID, tripId)
                putExtra(EXTRA_ADD_EXPENSE, addExpense)
            }
    }
}
