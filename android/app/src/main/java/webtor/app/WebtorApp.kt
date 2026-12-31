package webtor.app

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap
import webtor.core.EngineClient
import android.net.ConnectivityManager
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class WebtorApp : Application() {
    val playbackLeases = PlaybackLeases { if (::session.isInitialized) session.refreshTransferNotification() }
    val httpPlaybackLease = HttpPlaybackLease(playbackLeases)
    private var networkMonitor: NetworkMonitor? = null
    lateinit var engine: EngineHost
        private set
    lateinit var engineClient: EngineClient
        private set
    lateinit var session: LibrarySession
        private set
    lateinit var thumbnails: ThumbnailRepository
        private set

    @Volatile private var activityRef: WeakReference<Activity>? = null
    private val liveActivities = Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap<Activity, Boolean>()))

    private val startedActivities = Collections.newSetFromMap(WeakHashMap<Activity, Boolean>())
    private val _uiVisible = MutableStateFlow(false)
    /** Any screen of the app is showing, the small video window included. False with the screen off. */
    val uiVisible: StateFlow<Boolean> = _uiVisible.asStateFlow()

    fun setCurrentActivity(activity: Activity) {
        activityRef = WeakReference(activity)
    }

    fun clearCurrentActivity(activity: Activity) {
        if (activityRef?.get() === activity) activityRef = null
    }

    fun currentActivity(): Activity? = activityRef?.get()

    fun finishAllActivities() {
        val snapshot = synchronized(liveActivities) { liveActivities.toList() }
        snapshot.forEach { act ->
            if (!act.isFinishing && !act.isDestroyed) {
                act.runOnUiThread { runCatching { act.finish() } }
            }
        }
        currentActivity()?.let { act ->
            if (!act.isFinishing && !act.isDestroyed) {
                act.runOnUiThread { runCatching { act.finish() } }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) { liveActivities.add(activity) }
            override fun onActivityStarted(activity: Activity) {
                startedActivities.add(activity)
                _uiVisible.value = true
            }
            override fun onActivityResumed(activity: Activity) {}
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                startedActivities.remove(activity)
                _uiVisible.value = startedActivities.isNotEmpty()
            }
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) { liveActivities.remove(activity) }
        })
        engine = EngineHost(this)
        engineClient = EngineClient(engine)
        session = LibrarySession(this, engineClient, engine)
        thumbnails = ThumbnailRepository(this, engine)
        engine.start()
        session.start()
        val cm = getSystemService(ConnectivityManager::class.java)
        networkMonitor = NetworkMonitor(cm, session::updateNetworkState)
        runCatching { networkMonitor!!.start() }
            .onFailure { Log.e(EngineHost.TAG, "Could not monitor network changes", it) }
    }
}
