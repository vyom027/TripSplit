package com.ljku.tripsplit

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.ljku.tripsplit.background.SyncWorker
import com.ljku.tripsplit.data.AppDatabase
import com.ljku.tripsplit.data.SyncScheduler
import com.ljku.tripsplit.data.TripRepository
import com.ljku.tripsplit.data.UserPreferences
import com.ljku.tripsplit.notifications.Notifications
import com.ljku.tripsplit.sync.SyncEngine
import com.ljku.tripsplit.ui.design.ThemePreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

/** App-wide singletons. Created once per process (not per Activity). */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val database: AppDatabase = AppDatabase.build(appContext)
    val userPreferences = UserPreferences(appContext)
    val themePreferences = ThemePreferences(appContext)

    val sync: SyncEngine = SyncEngine(
        db = database,
        prefs = userPreferences,
        appScope = appScope,
        onNeedsRetry = { SyncWorker.enqueueRetry(appContext) },
        isOnline = { appContext.hasValidatedInternet() }
    )

    val repository: TripRepository = TripRepository(database, userPreferences, SyncScheduler { sync.requestSync() })
}

class TripSplitApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val appContainer = AppContainer(this)
        // Before anything can pull or listen (the container is published only after this), so
        // trips version 1 deleted on this phone are never downloaded again. Once per install.
        runBlocking(Dispatchers.IO) {
            runCatching { appContainer.repository.forgetIdentitiesWithoutLocalTrip() }
                .onFailure { Log.w("TripSplitApp", "identity cleanup failed", it) }
        }
        container = appContainer
        Notifications.createChannels(this)
        SyncWorker.schedulePeriodic(this)
        ProcessLifecycleOwner.get().lifecycle.addObserver(object : DefaultLifecycleObserver {
            override fun onStart(owner: LifecycleOwner) = container.sync.startListening()
            override fun onStop(owner: LifecycleOwner) = container.sync.stopListening()
        })
        Notifications.observeForWidget(container)
        container.appScope.launch { runCatching { container.repository.queueLegacyMigration() } }
    }
}

/** True when the active network reaches the internet. Unknown counts as online, so failures read as errors, not "offline". */
private fun Context.hasValidatedInternet(): Boolean = runCatching {
    val cm = getSystemService(ConnectivityManager::class.java) ?: return@runCatching true
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return@runCatching false
    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
}.getOrDefault(true)

val Context.appContainer: AppContainer
    get() = (applicationContext as TripSplitApp).container
