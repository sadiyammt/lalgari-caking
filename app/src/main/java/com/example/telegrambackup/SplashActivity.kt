package com.example.telegrambackup

import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.appcompat.app.AppCompatActivity

/**
 * অ্যাপ ওপেন করলে সবার প্রথমে এই স্ক্রিনটা দেখা যায় — "Syncora" লেখাটা
 * তিনটা রঙে, কিছুক্ষণ পর নিজে থেকেই PIN লক স্ক্রিনে চলে যায়।
 */
class SplashActivity : AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_splash)

        Handler(Looper.getMainLooper()).postDelayed({
            startActivity(Intent(this, LockActivity::class.java))
            finish()
        }, 1200) // ১.২ সেকেন্ড দেখানো হবে
    }
}
