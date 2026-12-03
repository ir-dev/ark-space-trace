package ark.spacetrace.app

import android.app.Application
import ark.spacetrace.app.sync.SnapshotSync
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class ArkApp : Application() {
    /** Process-wide background work (prewarming bundled data). Lives as long as the process. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.prewarm(appScope)
        // Schedules (or cancels) the daily catalogue refresh according to the parent setting.
        // Nothing is scheduled when this build has no snapshot address.
        SnapshotSync.applyPolicyAsync(this)
    }
}

val android.content.Context.container: AppContainer get() = (applicationContext as ArkApp).container
