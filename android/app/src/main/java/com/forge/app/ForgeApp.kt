package com.forge.app

import android.app.Application
import androidx.room.InvalidationTracker
import com.forge.app.data.ForgeDatabase
import com.forge.app.data.ForgeRepository
import com.forge.app.util.WidgetHelper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Whenever labors, XP or daily stats change anywhere in the app, the widgets are
 * rewritten from the database shortly after. No screen has to remember to do it.
 */
class ForgeApp : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pendingRefresh: Job? = null

    override fun onCreate() {
        super.onCreate()
        val database = ForgeDatabase.getDatabase(this)
        val repository = ForgeRepository(database)

        database.invalidationTracker.addObserver(object :
            InvalidationTracker.Observer(arrayOf("labors", "xp_events", "daily_stats")) {
            override fun onInvalidated(tables: Set<String>) {
                pendingRefresh?.cancel()
                pendingRefresh = scope.launch {
                    delay(400) // one refresh for a burst of writes
                    try {
                        WidgetHelper.updateAllWidgets(this@ForgeApp, repository)
                    } catch (_: Exception) {
                    }
                }
            }
        })

        // Meals live in Fuel's own database: the Fuel widget follows it the same way
        try {
            com.forge.app.fuel.FuelDatabase.get(this).invalidationTracker.addObserver(object :
                InvalidationTracker.Observer(arrayOf("meals")) {
                override fun onInvalidated(tables: Set<String>) {
                    scope.launch {
                        try { WidgetHelper.refreshFuel(this@ForgeApp) } catch (_: Exception) {}
                    }
                }
            })
        } catch (_: Exception) {
        }

        // Meals, workouts and weight follow to Health Connect when that's turned on in Settings
        try { com.forge.app.health.HealthExport.watch(this) } catch (_: Exception) {}

        // A new process has no focus session (FocusService doesn't restart itself): the widget says so
        com.forge.app.widget.FocusWidget.saveIdle(this)

        scope.launch {
            try {
                WidgetHelper.updateAllWidgets(this@ForgeApp, repository)
            } catch (_: Exception) {
            }
        }
    }
}
