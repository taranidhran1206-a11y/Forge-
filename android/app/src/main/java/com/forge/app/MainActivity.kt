package com.forge.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.navigation.fragment.NavHostFragment
import androidx.navigation.ui.setupWithNavController
import com.forge.app.data.ForgeDatabase
import com.forge.app.data.ForgeRepository
import com.forge.app.data.model.Labor
import com.forge.app.databinding.ActivityMainBinding
import com.forge.app.data.model.RankSystem
import com.forge.app.focus.FocusState
import com.forge.app.util.WidgetHelper
import com.google.android.material.navigation.NavigationBarView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    lateinit var repository: ForgeRepository
        private set

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        // Wake-up alarms are lost if Android force-stops Forge; book them again
        com.forge.app.alarm.AlarmStore.rescheduleAll(this)

        // Dark status & nav bars
        window.statusBarColor = 0xFF0A0A0A.toInt()
        window.navigationBarColor = 0xFF0A0A0A.toInt()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(0, 0)
        } else {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }


        // Initialize database and repository
        val db = ForgeDatabase.getDatabase(applicationContext)
        repository = ForgeRepository(db)

        // Create notification channels
        createNotificationChannels()

        // Set up navigation
        val navHostFragment = supportFragmentManager
            .findFragmentById(R.id.nav_host_fragment) as NavHostFragment
        val navController = navHostFragment.navController
        // Bottom bar in portrait, side rail in landscape: both are NavigationBarViews
        val navView = binding.bottomNav as NavigationBarView
        navView.setupWithNavController(navController)
        navView.isItemActiveIndicatorEnabled = false
        openTab(intent)
        // The daily reflection reminder (booked again here for anyone updating from before 2.5)
        com.forge.app.ui.reflect.ReflectReminder.schedule(this)

        // Carry yesterday's labors into today; seed defaults only on a truly empty first run
        val prefs = getSharedPreferences("forge_prefs", MODE_PRIVATE)
        lifecycleScope.launch(Dispatchers.IO) {
            val today = repository.getTodayDate()
            if (prefs.getString("labors_rolled_day", "") != today) {
                // Once per day, so labors deleted on purpose today stay deleted
                val hasLabors = try { repository.ensureTodayLabors() } catch (_: Exception) { true }
                if (!hasLabors && !prefs.getBoolean("labors_seeded", false)) {
                    seedDefaultLabors()
                }
                prefs.edit()
                    .putBoolean("labors_seeded", true)
                    .putString("labors_rolled_day", today)
                    .apply()
            }
            WidgetHelper.updateAllWidgets(this@MainActivity, repository)
        }
        // Send this session's changes to other devices
        com.forge.app.sync.SyncWorker.kick(this, force = true)

        // Updates: tidy the last download, check now and then, and offer a newer Forge
        com.forge.app.update.Updater.cleanUp(this)
        com.forge.app.update.Updater.schedule(this)
        val fromNotification = intent?.getBooleanExtra("forge_update", false) == true
        lifecycleScope.launch {
            val r = com.forge.app.update.Updater.check(this@MainActivity, force = fromNotification) ?: return@launch
            if (!isFinishing) com.forge.app.update.Updater.prompt(this@MainActivity, lifecycleScope, r, always = fromNotification)
        }
    }

    @Deprecated("Still how a permission asked from a dialog comes back")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<String>, grantResults: IntArray) {
        @Suppress("DEPRECATION")
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        // Calendar access for the Today's plan widget: redraw it with your next event
        if (requestCode == 7960) WidgetHelper.pushAll(this)
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openTab(intent)
    }

    /** A notification or widget can ask for a tab: the reflection reminder opens Reflect, the widgets their screens. */
    private fun openTab(intent: android.content.Intent?) {
        val tab = intent?.getStringExtra(SplashActivity.EXTRA_TAB) ?: return
        intent?.removeExtra(SplashActivity.EXTRA_TAB)
        val nav = binding.bottomNav as NavigationBarView
        nav.post {
            when (tab) {
                SplashActivity.TAB_REFLECT -> nav.selectedItemId = R.id.nav_reflect
                SplashActivity.TAB_RANK -> nav.selectedItemId = R.id.nav_progress
                SplashActivity.TAB_FOCUS -> nav.selectedItemId = R.id.nav_focus
                SplashActivity.TAB_FUEL -> try {
                    (supportFragmentManager.findFragmentById(R.id.nav_host_fragment) as NavHostFragment).navController.navigate(R.id.nav_fuel)
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        // Keeps the watch running after the system or the user stopped it
        com.forge.app.focus.DistractionService.start(this)
        // Bring in changes made on other devices
        com.forge.app.sync.SyncWorker.kick(this)
    }

    override fun onStart() {
        super.onStart()
        FocusState.appInForeground = true
    }

    override fun onStop() {
        FocusState.appInForeground = false
        super.onStop()
    }

    override fun onPause() {
        super.onPause()
        // Update widgets when app goes to background
        lifecycleScope.launch(Dispatchers.IO) {
            WidgetHelper.updateAllWidgets(this@MainActivity, repository)
        }
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = getSystemService(NotificationManager::class.java)

            // General notifications
            val generalChannel = NotificationChannel(
                "forge_notifications",
                "Forge Notifications",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "General Forge notifications"
            }
            notificationManager.createNotificationChannel(generalChannel)

            // Time tracking
            val trackingChannel = NotificationChannel(
                "forge_time_tracking",
                "Time Tracking",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Active time tracking notification"
                setShowBadge(false)
            }
            notificationManager.createNotificationChannel(trackingChannel)

            // XP notifications
            val xpChannel = NotificationChannel(
                "forge_xp",
                "XP Earned",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "XP earned notifications"
            }
            notificationManager.createNotificationChannel(xpChannel)
        }
    }

    private fun seedDefaultLabors() {
        lifecycleScope.launch(Dispatchers.IO) {
            val today = repository.getTodayDate()
            val defaultLabors = listOf(
                Labor(
                    name = "Morning Brief",
                    emoji = "",
                    description = "Review today's plan",
                    time = "06:00",
                    timeOfDay = "MORNING",
                    xpReward = 10,
                    date = today,
                    sortOrder = 0
                ),
                Labor(
                    name = "Meditate",
                    emoji = "",
                    description = "10 minutes mindfulness",
                    time = "06:30",
                    timeOfDay = "MORNING",
                    xpReward = 15,
                    date = today,
                    sortOrder = 1
                ),
                Labor(
                    name = "Exercise",
                    emoji = "",
                    description = "Workout session",
                    time = "07:00",
                    timeOfDay = "MORNING",
                    xpReward = 20,
                    date = today,
                    sortOrder = 2
                ),
                Labor(
                    name = "Deep Work Block",
                    emoji = "",
                    description = "Main task focus",
                    time = "09:00",
                    timeOfDay = "AFTERNOON",
                    xpReward = 25,
                    date = today,
                    sortOrder = 3
                ),
                Labor(
                    name = "Learn",
                    emoji = "",
                    description = "Study or read",
                    time = "14:00",
                    timeOfDay = "AFTERNOON",
                    xpReward = 20,
                    date = today,
                    sortOrder = 4
                ),
                Labor(
                    name = "Admin",
                    emoji = "",
                    description = "Emails and comms",
                    time = "16:00",
                    timeOfDay = "AFTERNOON",
                    xpReward = 10,
                    date = today,
                    sortOrder = 5
                ),
                Labor(
                    name = "Evening Reflection",
                    emoji = "",
                    description = "Journal and reflect",
                    time = "20:00",
                    timeOfDay = "EVENING",
                    xpReward = 15,
                    date = today,
                    sortOrder = 6
                ),
                Labor(
                    name = "Shield Wall",
                    emoji = "",
                    description = "Review and plan tomorrow",
                    time = "21:00",
                    timeOfDay = "EVENING",
                    xpReward = 15,
                    date = today,
                    sortOrder = 7
                ),
                Labor(
                    name = "Wind Down",
                    emoji = "",
                    description = "Prepare for rest",
                    time = "22:00",
                    timeOfDay = "EVENING",
                    xpReward = 10,
                    date = today,
                    sortOrder = 8
                )
            )
            defaultLabors.forEach { repository.insertLabor(it) }
        }
    }
}
