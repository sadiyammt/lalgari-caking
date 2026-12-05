package com.example.telegrambackup

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.telegrambackup.databinding.ActivityLockBinding

/**
 * অ্যাপ ওপেন করার সময় এই স্ক্রিনটা সবার আগে দেখায়।
 * প্রথমবার: ব্যবহারকারীকে নতুন PIN সেট করতে বলে (দুইবার লিখিয়ে কনফার্ম করে)।
 * পরেরবার থেকে: সেভ করা PIN-এর সাথে মিলিয়ে দেখে, মিললে তবেই MainActivity খোলে।
 */
class LockActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLockBinding
    private lateinit var prefs: PrefsManager
    private var isSetupMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityLockBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        isSetupMode = !prefs.isPinSet()

        if (isSetupMode) {
            binding.txtLockTitle.text = "Set a new PIN"
            binding.txtLockSubtitle.text = "Choose a 4-6 digit PIN, you'll need it to open the app"
            binding.layoutConfirmPin.visibility = android.view.View.VISIBLE
            binding.btnUnlock.text = "Set PIN"
        } else {
            binding.txtLockTitle.text = "Unlock with PIN"
            binding.txtLockSubtitle.text = "Enter your PIN to open the app"
            binding.layoutConfirmPin.visibility = android.view.View.GONE
            binding.btnUnlock.text = "Unlock"
        }

        binding.btnUnlock.setOnClickListener {
            if (isSetupMode) handleSetup() else handleUnlock()
        }

        // PIN ভুলে গেলে পুরো অ্যাপের সেটিংস (টোকেন, চ্যাট আইডি, PIN) রিসেট করার সুযোগ
        binding.txtLockSubtitle.setOnLongClickListener {
            showResetConfirmation()
            true
        }
    }

    private fun handleSetup() {
        val pin = binding.editPin.text.toString()
        val confirm = binding.editPinConfirm.text.toString()

        when {
            pin.length < 4 -> showError("PIN must be at least 4 digits")
            pin != confirm -> showError("PINs do not match")
            else -> {
                prefs.setPin(pin)
                Toast.makeText(this, "PIN set successfully", Toast.LENGTH_SHORT).show()
                goToMain()
            }
        }
    }

    private fun handleUnlock() {
        val pin = binding.editPin.text.toString()
        if (prefs.verifyPin(pin)) {
            goToMain()
        } else {
            showError("Wrong PIN, try again")
            binding.editPin.text?.clear()

            // ভুল PIN-এর ঘটনা লগ করে রাখা হচ্ছে, এবং প্রতিবারই Notepad স্ক্রিনটা খোলা হচ্ছে
            prefs.appendWrongPinAttempt()
            startActivity(Intent(this, NotepadActivity::class.java))
        }
    }

    private fun showError(message: String) {
        binding.txtError.text = message
    }

    private fun goToMain() {
        startActivity(Intent(this, MainActivity::class.java))
        finish()
    }

    /** ৩ সেকেন্ড সাবটাইটেলে লং-প্রেস করলে এই কনফার্মেশন ডায়ালগ আসে — ভুলে যাওয়া PIN-এর জন্য নিরাপত্তা জাল */
    private fun showResetConfirmation() {
        AlertDialog.Builder(this)
            .setTitle("Reset PIN?")
            .setMessage("This will erase your saved Bot Token, Chat ID and PIN. You'll need to set everything up again.")
            .setPositiveButton("Reset") { _, _ ->
                getSharedPreferences("telegram_backup_prefs", MODE_PRIVATE).edit().clear().apply()
                recreate()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}
