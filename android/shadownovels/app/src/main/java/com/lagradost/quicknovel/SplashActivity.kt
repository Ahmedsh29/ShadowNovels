package com.lagradost.quicknovel

import android.annotation.SuppressLint
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import androidx.appcompat.app.AppCompatActivity

@SuppressLint("CustomSplashScreen")
class SplashActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.apply {
            clearFlags(WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
            addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
            decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
        }

        setContentView(R.layout.activity_splash)

        val logo = findViewById<View>(R.id.splash_logo)
        val name = findViewById<View>(R.id.splash_word_shadow)
        val rule = findViewById<View>(R.id.splash_rule)

        logo.post {
            logo.scaleX = 0.92f
            logo.scaleY = 0.92f
            logo.animate().scaleX(1f).scaleY(1f).setDuration(420)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()

            name.translationY = 12f
            name.animate().translationY(0f).setDuration(420).setStartDelay(60)
                .setInterpolator(DecelerateInterpolator(1.6f)).start()

            rule.scaleX = 0f
            rule.animate().scaleX(1f).setDuration(360).setStartDelay(140)
                .setInterpolator(DecelerateInterpolator(1.4f)).start()
        }

        // Dwell matches the intro animations above (last one ends at
        // 140ms delay + 360ms duration). Nothing functional waits on this:
        // plugins load async from BaseApplication and the library is
        // DB-backed, both verified with a direct MainActivity launch.
        Handler(Looper.getMainLooper()).postDelayed({
            val intent = Intent(this, MainActivity::class.java)
            intent.putExtras(this.intent)
            startActivity(intent)
            finish()
            overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out)
        }, 500)
    }
}
