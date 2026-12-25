/*
 * Wire
 * Copyright (C) 2024 Wire Swiss GmbH
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see http://www.gnu.org/licenses/.
 */

package com.wire.android

import android.app.Activity
import android.content.ComponentCallbacks2
import android.content.Context
import android.os.Build
import android.os.Bundle
import android.os.StrictMode
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.work.Configuration
import androidx.work.ListenableWorker
import androidx.work.WorkManager
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import co.touchlab.kermit.LogWriter
import co.touchlab.kermit.platformLogWriter
import com.wire.android.analytics.ObserveCurrentSessionAnalyticsUseCase
import com.wire.android.datastore.GlobalDataStore
import com.wire.android.datastore.UserDataStoreProvider
import com.wire.android.di.ApplicationScope
import com.wire.android.di.KaliumCoreLogic
import com.wire.android.di.metro.WireApplicationGraph
import com.wire.android.di.metro.WireViewModelDiagnostics
import com.wire.android.di.metro.createWireApplicationGraph
import com.wire.android.feature.analytics.AnonymousAnalyticsManager
import com.wire.android.feature.analytics.AnonymousAnalyticsManagerImpl
import com.wire.android.feature.analytics.AnonymousAnalyticsRecorderImpl
import com.wire.android.feature.analytics.globalAnalyticsManager
import com.wire.android.feature.analytics.model.AnalyticsEvent
import com.wire.android.feature.analytics.model.AnalyticsSettings
import com.wire.android.navigation.runtime.WireNavigationDiagnostics
import com.wire.android.notification.DriveUploadNotificationManager
import com.wire.android.services.OfflineDownloadServiceLauncher
import com.wire.android.util.AppNameUtil
import com.wire.android.util.CurrentScreenManager
import com.wire.android.util.DataDogLogger
import com.wire.android.util.logging.LogFileWriter
import com.wire.android.util.getGitBuildId
import com.wire.android.util.lifecycle.SyncLifecycleManager
import com.wire.android.workmanager.worker.enqueueAssetUploadObserver
import com.wire.android.workmanager.worker.observeAnyUploadInProgress
import com.wire.kalium.common.logger.CoreLogger
import com.wire.kalium.logger.KaliumLogLevel
import com.wire.kalium.logger.KaliumLogger
import com.wire.kalium.logic.CoreLogic
import com.wire.kalium.logic.feature.session.CurrentSessionResult
import com.wire.kalium.logic.feature.session.GetAllSessionsResult
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import dev.zacsweers.metro.Inject
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.collections.filter

@Suppress("TooManyFunctions")
class WireApplication : BaseApp() {

    private val hasInitializedDeferredLogging = AtomicBoolean(false)

    val appGraph: WireApplicationGraph by lazy {
        createWireApplicationGraph(this)
    }

    @Inject
    @KaliumCoreLogic
    lateinit var coreLogic: Lazy<CoreLogic>

    @Inject
    lateinit var logFileWriter: Lazy<LogFileWriter>

    @Inject
    lateinit var syncLifecycleManager: Lazy<SyncLifecycleManager>

    @Inject
    lateinit var globalObserversManager: Lazy<GlobalObserversManager>

    @Inject
    lateinit var globalDataStore: Lazy<GlobalDataStore>

    @Inject
    lateinit var userDataStoreProvider: Lazy<UserDataStoreProvider>

    @Inject
    @ApplicationScope
    lateinit var globalAppScope: CoroutineScope

    @Inject
    lateinit var currentScreenManager: CurrentScreenManager

    @Inject
    lateinit var analyticsManager: Lazy<AnonymousAnalyticsManager>

    @Inject
    lateinit var driveUploadNotificationManager: Lazy<DriveUploadNotificationManager>

    @Inject
    lateinit var offlineDownloadServiceLauncher: Lazy<OfflineDownloadServiceLauncher>

    @Inject
    lateinit var workManager: WorkManager

    /** Creating the graph starts WorkManager, through Kalium's global scope, so the graph is only read when a worker starts. */
    private val appWorkerFactory = object : WorkerFactory() {
        private val delegate by lazy { appGraph.wireWorkerFactory }

        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters
        ): ListenableWorker? = delegate.createWorker(appContext, workerClassName, workerParameters)
    }

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder()
            .setWorkerFactory(appWorkerFactory)
            .setMinimumLoggingLevel(android.util.Log.DEBUG)
            .build()

    override fun onCreate() {
        // The :restart helper only replaces the main process. Avoid initializing DI, sync, and databases there.
        val processName = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            getProcessName()
        } else {
            (getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager).runningAppProcesses
                ?.firstOrNull { it.pid == android.os.Process.myPid() }
                ?.processName
        }
        if (processName == "$packageName:restart") {
            super.onCreate()
            return
        }
        val startupAt = SystemClock.elapsedRealtime()
        traceStartup("application.onCreate.begin")
        appGraph.inject(this)
        super.onCreate()
        initializeMinimalLogging()
        if (WireNavigationDiagnostics.enabled) {
            WireViewModelDiagnostics.install(WireNavigationDiagnostics)
        }

        enableStrictMode()

        setupGlobalExceptionHandler()

        startActivityLifecycleCallback()
        traceStartup("application.onCreate.afterSetup", startupAt)

        globalAppScope.launch {
            traceStartup("deferred.startup.begin")
            withContext(Dispatchers.Main) {
                traceStartup("deferred.lifecycleObserver.attach")
                ProcessLifecycleOwner.get().lifecycle.addObserver(currentScreenManager)
            }
            launch {
                traceStartup("deferred.syncLifecycle.observe.start")
                syncLifecycleManager.value.observeAppLifecycle()
            }

            traceStartup("deferred.globalObservers.observe.start")
            globalObserversManager.value.observe()

            launch {
                traceStartup("deferred.assetUpload.observe.start")
                observeAssetUploadState()
            }

            launch {
                traceStartup("deferred.driveUploadNotification.observe.start")
                driveUploadNotificationManager.value.observeAndNotify()
            }

            launch {
                traceStartup("deferred.offlineDownloadService.observe.start")
                offlineDownloadServiceLauncher.value.observe()
            }

            launch {
                traceStartup("deferred.recentlyEndedCall.observe.start")
                observeRecentlyEndedCall()
            }

            launch {
                traceStartup("deferred.callBackground.observe.start")
                observeCallBackgroundState()
            }
        }
    }

    fun initializeDeferredLoggingAfterSplash() {
        if (!hasInitializedDeferredLogging.compareAndSet(false, true)) return

        globalAppScope.launch {
            traceStartup("deferred.logging.begin")
            initializeApplicationLoggingFrameworks()
            traceStartup("deferred.logging.end")
        }
    }

    private fun initializeMinimalLogging() {
        val config = minimalLoggerConfig()
        AppLogger.init(config)
        CoreLogger.init(config)
    }

    private suspend fun observeCallBackgroundState() {
        combine(
            currentScreenManager.isAppVisibleFlow(),
            coreLogic.value.getGlobalScope().session.allSessionsFlow()
                .filterIsInstance<GetAllSessionsResult.Success>()
                .map { it.sessions.filter { it.isValid() } },
            ::Pair
        ).collect { (isAppVisible, validSessions) ->
            validSessions.forEach {
                coreLogic.value.getSessionScope(it.userId).calls.setBackground(!isAppVisible)
            }
        }
    }

    private suspend fun observeRecentlyEndedCall() {
        coreLogic.value.getGlobalScope().session.currentSessionFlow().filterIsInstance(CurrentSessionResult.Success::class)
            .filter { session -> session.accountInfo.isValid() }
            .flatMapLatest { session ->
                coreLogic.value.getSessionScope(session.accountInfo.userId).calls.observeRecentlyEndedCallMetadata()
            }
            .collect { metadata ->
                analyticsManager.value.sendEvent(AnalyticsEvent.RecentlyEndedCallEvent(metadata))
            }
    }

    private suspend fun observeAssetUploadState() {
        coreLogic.value.getGlobalScope().session.currentSessionFlow()
            .filterIsInstance<CurrentSessionResult.Success>()
            .map { it.accountInfo.userId }
            .flatMapLatest {
                coreLogic.value.getSessionScope(it).observeAnyUploadInProgress()
            }
            .collect { uploadInProgress ->
                if (uploadInProgress) {
                    workManager.enqueueAssetUploadObserver()
                }
            }
    }

    private fun enableStrictMode() {
        if (BuildConfig.DEBUG) {
            StrictMode.setThreadPolicy(
                StrictMode.ThreadPolicy.Builder()
                    .detectDiskReads()
                    .detectDiskWrites()
                    .penaltyLog()
//                    .penaltyDeath() // Disabled as some devices and libraries are not compliant
                    .build()
            )
            StrictMode.setVmPolicy(
                StrictMode.VmPolicy.Builder()
                    .detectFileUriExposure()
                    .detectLeakedSqlLiteObjects()
                    .detectLeakedClosableObjects()
                    .penaltyLog()
                    // .penaltyDeath() TODO: add it later after fixing reported violations
                    .build()
            )
        }
    }

    private fun setupGlobalExceptionHandler() {
        setupUncaughtExceptionHandler()
        setupHistoricalExitMonitoring()
    }

    @Suppress("TooGenericExceptionCaught")
    private fun setupUncaughtExceptionHandler() {
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, exception ->
            flushLogsBeforeCrash()
            defaultHandler?.uncaughtException(thread, exception)
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun flushLogsBeforeCrash() {
        // Use fire-and-forget approach to avoid blocking the crash handler
        // which could lead to ANRs. We attempt a quick flush but don't wait for it.
        try {
            globalAppScope.launch(Dispatchers.IO) {
                try {
                    // Use a very short timeout to avoid delaying the crash
                    withTimeout(CRASH_FLUSH_TIMEOUT_MS) {
                        logFileWriter.value.forceFlush()
                    }
                    Log.i(TAG, "Logs flushed before crash")
                } catch (e: Exception) {
                    // Log errors but don't block the crash handler
                    Log.e(TAG, "Failed to flush logs before crash", e)
                }
            }
        } catch (e: Exception) {
            // Ignore any launch failures - we don't want to interfere with crash handling
        }
    }

    @Suppress("TooGenericExceptionCaught")
    private fun setupHistoricalExitMonitoring() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val activityManager = getSystemService(ACTIVITY_SERVICE) as android.app.ActivityManager
                activityManager.setProcessStateSummary(ByteArray(0))

                // This will be called after the app exits, so we can't flush here,
                // but we log it for diagnostics
                globalAppScope.launch {
                    activityManager.getHistoricalProcessExitReasons(packageName, 0, MAX_HISTORICAL_EXIT_REASONS)
                        .forEach { info ->
                            logPreviousExitReason(info)
                        }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to setup app exit monitoring", e)
            }
        }
    }

    private fun logPreviousExitReason(info: android.app.ApplicationExitInfo) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            when (info.reason) {
                android.app.ApplicationExitInfo.REASON_ANR -> {
                    Log.w(TAG, "Previous app exit was due to ANR at ${info.timestamp}")
                }
                android.app.ApplicationExitInfo.REASON_CRASH -> {
                    Log.w(TAG, "Previous app exit was due to crash at ${info.timestamp}")
                }
                android.app.ApplicationExitInfo.REASON_LOW_MEMORY -> {
                    Log.w(TAG, "Previous app exit was due to low memory at ${info.timestamp}")
                }
                else -> {
                    Log.i(TAG, "Previous app exit reason: ${info.reason} at ${info.timestamp}")
                }
            }
        }
    }

    @Suppress("EmptyFunctionBlock")
    private fun startActivityLifecycleCallback() {
        registerActivityLifecycleCallbacks(object : ActivityLifecycleCallbacks {
            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {}
            override fun onActivityStarted(activity: Activity) {
                traceStartup("activity.started:${activity::class.java.simpleName}")
                globalAnalyticsManager.onStart(activity)
            }

            override fun onActivityResumed(activity: Activity) {
                traceStartup("activity.resumed:${activity::class.java.simpleName}")
            }
            override fun onActivityPaused(activity: Activity) {}
            override fun onActivityStopped(activity: Activity) {
                globalAnalyticsManager.onStop(activity)
            }

            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}
            override fun onActivityDestroyed(activity: Activity) {}
        })
    }

    private suspend fun initializeApplicationLoggingFrameworks() {
        ExternalLoggerManager.initDatadogLogger(applicationContext)

        val isLoggingEnabled = globalDataStore.value.isLoggingEnabled().firstOrNull() == true
        val config = fullLoggerConfig(isLoggingEnabled, logFileWriter.value.logWriter)

        AppLogger.init(config)
        CoreLogger.init(config)

        if (isLoggingEnabled) {
            logFileWriter.value.start()
        }

        appLogger.i("Logger initialized after splash")
        logDeviceInformation()
        initializeAnonymousAnalytics()
    }

    private fun initializeAnonymousAnalytics() {
        if (!BuildConfig.ANALYTICS_ENABLED) return

        val anonymousAnalyticsRecorder = AnonymousAnalyticsRecorderImpl(BuildConfig.VERSION_NAME, BuildConfig.APP_NAME)
        val analyticsSettings = AnalyticsSettings(
            countlyAppKey = BuildConfig.ANALYTICS_APP_KEY,
            countlyServerUrl = BuildConfig.ANALYTICS_SERVER_URL,
            enableDebugLogging = BuildConfig.DEBUG
        )

        val analyticsResultFlow = ObserveCurrentSessionAnalyticsUseCase(
            currentSessionFlow = coreLogic.value.getGlobalScope().session.currentSessionFlow(),
            getAnalyticsContactsData = { userId ->
                coreLogic.value.getSessionScope(userId).getAnalyticsContactsData()
            },
            observeAnalyticsTrackingIdentifierStatusFlow = { userId ->
                coreLogic.value.getSessionScope(userId).observeAnalyticsTrackingIdentifierStatus()
            },
            analyticsIdentifierManagerProvider = { userId ->
                coreLogic.value.getSessionScope(userId).analyticsIdentifierManager
            },
            userDataStoreProvider = userDataStoreProvider.value,
            globalDataStore = globalDataStore.value,
            currentBackend = { userId ->
                coreLogic.value.getSessionScope(userId).users.serverLinks()
            }
        ).invoke()

        AnonymousAnalyticsManagerImpl.init(
            context = this,
            analyticsSettings = analyticsSettings,
            analyticsResultFlow = analyticsResultFlow,
            anonymousAnalyticsRecorder = anonymousAnalyticsRecorder,
            propagationHandler = { manager, identifier ->
                manager.propagateTrackingIdentifier(identifier)
            },
            migrationHandler = { manager ->
                manager.onMigrationComplete()
            }
        )

        AnonymousAnalyticsManagerImpl.applicationOnCreate()

        // observe the app visibility state and send AppOpen event if the app goes from the background to the foreground
        globalAppScope.launch {
            currentScreenManager
                .isAppVisibleFlow()
                .filter { isVisible -> isVisible }
                .collect {
                    val currentSessionResult = coreLogic.value.getGlobalScope().session.currentSessionFlow().first()
                    val isTeamMember = if (currentSessionResult is CurrentSessionResult.Success) {
                        coreLogic.value.getSessionScope(currentSessionResult.accountInfo.userId).team.isSelfATeamMember()
                    } else {
                        null
                    }

                    AnonymousAnalyticsManagerImpl.sendEvent(
                        AnalyticsEvent.AppOpen(isTeamMember)
                    )
                }
        }
    }

    private fun logDeviceInformation() {
        appLogger.d(
            """
            > Device info: 
                App version=${AppNameUtil.createAppName()} 
                OS version=${Build.VERSION.SDK_INT}
                Phone model=${Build.BRAND}/${Build.MODEL}
                Commit hash=${applicationContext.getGitBuildId()}
        """.trimIndent()
        )
    }

    private fun traceStartup(event: String, startedAt: Long? = null) {
        val elapsed = startedAt?.let { " (+${SystemClock.elapsedRealtime() - it}ms)" }.orEmpty()
        Log.i(TAG, "startup:$event$elapsed")
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        val memoryLevel = MemoryLevel.byLevel(level)
        val message = "onTrimMemory level=$memoryLevel ($level)"
        if (memoryLevel.isPressure) appLogger.w(message) else appLogger.i(message)
    }

    override fun onLowMemory() {
        super.onLowMemory()
        appLogger.w("onLowMemory called - the system is low on memory")
    }

    internal companion object {
        fun minimalLoggerConfig() = KaliumLogger.Config(
            KaliumLogLevel.WARN,
            listOf(platformLogWriter())
        )

        fun fullLoggerConfig(isLoggingEnabled: Boolean, fileLogWriter: LogWriter? = null) = if (isLoggingEnabled) {
            KaliumLogger.Config(
                KaliumLogLevel.VERBOSE,
                listOfNotNull(DataDogLogger, platformLogWriter(), fileLogWriter)
            )
        } else {
            KaliumLogger.Config(
                KaliumLogLevel.WARN,
                listOfNotNull(platformLogWriter(), fileLogWriter)
            )
        }

        /**
         * [isPressure] marks the levels where the system is short of memory. UI_HIDDEN and BACKGROUND
         * arrive on every app exit and while the app is cached, so they are routine.
         * Since API 34 only UI_HIDDEN and BACKGROUND are delivered; the other levels reach API 26-33 only.
         */
        @Suppress("DEPRECATION")
        enum class MemoryLevel(val level: Int, val isPressure: Boolean) {
            TRIM_MEMORY_UI_HIDDEN(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, isPressure = false),
            TRIM_MEMORY_BACKGROUND(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, isPressure = false),
            TRIM_MEMORY_RUNNING_MODERATE(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, isPressure = false),
            TRIM_MEMORY_RUNNING_LOW(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, isPressure = true),
            TRIM_MEMORY_RUNNING_CRITICAL(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, isPressure = true),
            TRIM_MEMORY_MODERATE(ComponentCallbacks2.TRIM_MEMORY_MODERATE, isPressure = true),
            TRIM_MEMORY_COMPLETE(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, isPressure = true),

            @Suppress("MagicNumber")
            TRIM_MEMORY_UNKNOWN(-1, isPressure = true);

            companion object {
                fun byLevel(value: Int) =
                    entries.firstOrNull { it.level == value } ?: TRIM_MEMORY_UNKNOWN
            }
        }

        private const val TAG = "WireApplication"
        private const val CRASH_FLUSH_TIMEOUT_MS = 1000L
        private const val MAX_HISTORICAL_EXIT_REASONS = 5
    }
}
