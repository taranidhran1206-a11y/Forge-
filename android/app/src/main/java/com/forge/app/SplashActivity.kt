package com.forge.app

import android.annotation.SuppressLint
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {

    companion object {
        /** Which tab to open on, from a notification (the reflection reminder). */
        const val EXTRA_TAB = "open_tab"
        const val TAB_REFLECT = "reflect"
        const val TAB_RANK = "rank"
        const val TAB_FOCUS = "focus"
        const val TAB_FUEL = "fuel"
    }

    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        window.statusBarColor = 0xFF0A0A0A.toInt()
        window.navigationBarColor = 0xFF0A0A0A.toInt()
        window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS)

        val enter = findViewById<TextView>(R.id.tv_enter_forge)
        enter.animate().alpha(1f).setDuration(450).start()
        enter.setOnClickListener { navigateToMain() }
        handler.postDelayed({ navigateToMain() }, 1400)
    }

    private fun navigateToMain() {
        if (isFinishing) return
        handler.removeCallbacksAndMessages(null)
        // First run (and once for anyone who updated from before onboarding existed): the welcome and sign-in
        if (OnboardingActivity.needed(this)) startActivity(Intent(this, OnboardingActivity::class.java))
        else startActivity(Intent(this, MainActivity::class.java)
            .putExtra("forge_update", intent?.getBooleanExtra("forge_update", false) == true)
            .putExtra(EXTRA_TAB, intent?.getStringExtra(EXTRA_TAB)))
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        finish()
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
    }
}
