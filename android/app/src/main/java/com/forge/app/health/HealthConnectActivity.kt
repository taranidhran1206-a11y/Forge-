package com.forge.app.health

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.health.connect.client.PermissionController
import com.forge.app.ui.kit.Kit

/**
 * Asks Health Connect to let Forge write meals, workouts and weight, and explains what Forge does with
 * it. Health Connect also opens this screen itself when you tap "Read privacy policy" or check Forge's
 * permissions there, which is why it's an activity of its own.
 */
class HealthConnectActivity : AppCompatActivity() {

    private val ask = registerForActivityResult(PermissionController.createRequestPermissionResultContract()) { granted ->
        val mine = granted.intersect(HealthExport.PERMISSIONS)
        HealthExport.setEnabled(this, mine.isNotEmpty())
        Toast.makeText(
            this,
            when {
                mine.containsAll(HealthExport.PERMISSIONS) -> "Forge will send your meals, workouts and weight to Health Connect"
                mine.isNotEmpty() -> "Forge will send what you allowed to Health Connect"
                else -> "Health Connect wasn't allowed, so nothing is sent"
            },
            Toast.LENGTH_LONG
        ).show()
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val askNow = intent.getBooleanExtra(EXTRA_ASK, false)
        val (root, page) = Kit.sheet(this, "Health Connect", "Forge and Health Connect") { finish() }
        page.addView(Kit.body(this, "Forge sends what you log to Health Connect, so other apps on this phone can use it: " +
            "Samsung Health, Google Health, or a gym or coaching app that reads from Health Connect."))
        page.addView(Kit.spacer(this, 12))
        val what = Kit.card(this)
        what.addView(Kit.row(this, "Meals"))
        what.addView(Kit.sub(this, "Each meal's name, calories, protein, carbs, fat and fiber"))
        what.addView(Kit.spacer(this, 10))
        what.addView(Kit.row(this, "Workouts"))
        what.addView(Kit.sub(this, "Finished gym sessions as strength training, with their sets"))
        what.addView(Kit.spacer(this, 10))
        what.addView(Kit.row(this, "Body weight"))
        what.addView(Kit.sub(this, "One reading a day, from Gym"))
        page.addView(what)
        page.addView(Kit.sub(this, "Forge only writes. It doesn't read anything from Health Connect. Edit or delete a meal in Forge " +
            "and it changes there too. Health Connect keeps the data on this phone; you can see it and take Forge's " +
            "access away in Health Connect at any time."))
        page.addView(Kit.spacer(this, 16))
        if (HealthExport.available(this)) {
            page.addView(Kit.primary(this, if (HealthExport.enabled(this)) "Check permissions" else "Allow in Health Connect") { request() })
        } else {
            page.addView(Kit.primary(this, "Get Health Connect") {
                try { startActivity(HealthExport.installIntent()) } catch (_: Exception) {}
            })
        }
        page.addView(Kit.quiet(this, "Not now") { finish() })
        setContentView(root)
        window.statusBarColor = 0xFF0A0A0A.toInt()
        window.navigationBarColor = 0xFF0A0A0A.toInt()
        if (askNow && savedInstanceState == null && HealthExport.available(this)) request()
    }

    private fun request() {
        try {
            ask.launch(HealthExport.PERMISSIONS)
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't open Health Connect: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }

    companion object {
        private const val EXTRA_ASK = "ask"

        fun open(c: Context, ask: Boolean) {
            c.startActivity(Intent(c, HealthConnectActivity::class.java).putExtra(EXTRA_ASK, ask)
                .addFlags(if (c is android.app.Activity) 0 else Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }
}
