package com.example.telegrambackup

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast

/**
 * এই অ্যাপকে Device Admin বানালে, কেউ Settings থেকে সরাসরি আনইনস্টল করতে পারবে না —
 * আগে Device Admin বন্ধ করতে হবে। এতে ভুলবশত বা তাড়াহুড়ায় আনইনস্টল হয়ে যাওয়া আটকায়।
 *
 * মনে রাখবেন: এটা অ্যাপকে "লুকানো" বা অদৃশ্য করে না — অ্যাপ আইকন, নোটিফিকেশন
 * সবকিছু স্বাভাবিকভাবেই দেখা যাবে, শুধু আনইনস্টল প্রসেসে একধাপ বেশি লাগবে।
 */
class BackupDeviceAdminReceiver : DeviceAdminReceiver() {

    override fun onEnabled(context: Context, intent: Intent) {
        super.onEnabled(context, intent)
        Toast.makeText(context, "Device Admin enabled — the app is now protected from accidental uninstall", Toast.LENGTH_LONG).show()
    }

    override fun onDisabled(context: Context, intent: Intent) {
        super.onDisabled(context, intent)
        Toast.makeText(context, "Device Admin disabled", Toast.LENGTH_SHORT).show()
    }
}
