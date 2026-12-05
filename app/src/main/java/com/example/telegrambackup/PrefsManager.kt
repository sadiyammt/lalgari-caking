package com.example.telegrambackup

import android.content.Context
import android.content.SharedPreferences
import java.security.MessageDigest

/**
 * সব সেটিংস ও "কোন ফাইল আগেই আপলোড হয়েছে" তার লগ এখানে রাখা হয়,
 * যাতে ফোন রিস্টার্ট হলেও ডুপ্লিকেট আপলোড না হয়।
 */
class PrefsManager(context: Context) {

    private val prefs: SharedPreferences =
        context.getSharedPreferences("telegram_backup_prefs", Context.MODE_PRIVATE)

    var botToken: String
        get() = prefs.getString("bot_token", "") ?: ""
        set(value) = prefs.edit().putString("bot_token", value).apply()

    var chatId: String
        get() = prefs.getString("chat_id", "") ?: ""
        set(value) = prefs.edit().putString("chat_id", value).apply()

    var isRunning: Boolean
        get() = prefs.getBoolean("is_running", false)
        set(value) = prefs.edit().putBoolean("is_running", value).apply()

    /** সার্ভিস সচল থাকলে প্রতি স্ক্যানে এই টাইমস্ট্যাম্প আপডেট হয়;
     * Watchdog Worker এটা দেখে বোঝে সার্ভিস সত্যিই চলছে, নাকি নিঃশব্দে বন্ধ হয়ে গেছে */
    var lastHeartbeat: Long
        get() = prefs.getLong("last_heartbeat", 0L)
        set(value) = prefs.edit().putLong("last_heartbeat", value).apply()

    // ---------- দ্বিতীয় বট (ঐচ্ছিক) ----------

    var botToken2: String
        get() = prefs.getString("bot_token_2", "") ?: ""
        set(value) = prefs.edit().putString("bot_token_2", value).apply()

    var chatId2: String
        get() = prefs.getString("chat_id_2", "") ?: ""
        set(value) = prefs.edit().putString("chat_id_2", value).apply()

    fun isSecondBotConfigured(): Boolean = botToken2.isNotBlank() && chatId2.isNotBlank()

    /**
     * প্রতিটা ডেস্টিনেশনের (বট) জন্য আলাদা আপলোড-লগ রাখা হয়, channelIndex দিয়ে।
     * channelIndex 1 = প্রধান বট, 2 = দ্বিতীয় বট। এতে একটা বটে পাঠানো সফল হলেও
     * অন্যটাতে ব্যর্থ হলে, পরের স্ক্যানে শুধু বাকি থাকা বটেই আবার চেষ্টা হবে।
     *
     * synchronized ব্যবহার করা হয়েছে যাতে কোনোভাবে একাধিক স্ক্যান একসাথে চললেও
     * (race condition) একই ফাইল দুইবার মার্ক/আপলোড না হয়ে যায় — ডুপ্লিকেট আপলোড
     * বাগ ঠিক করতে এটা জরুরি ছিল।
     */
    @Synchronized
    fun isAlreadyUploaded(mediaId: Long, channelIndex: Int = 1): Boolean {
        return prefs.getStringSet("uploaded_ids_$channelIndex", emptySet())
            ?.contains(mediaId.toString()) ?: false
    }

    @Synchronized
    fun markUploaded(mediaId: Long, channelIndex: Int = 1) {
        val key = "uploaded_ids_$channelIndex"
        val current = prefs.getStringSet(key, emptySet())?.toMutableSet() ?: mutableSetOf()
        current.add(mediaId.toString())
        prefs.edit().putStringSet(key, current).commit() // commit (সিনক্রোনাস) ব্যবহার করা হলো, যাতে পরের লাইনে যাওয়ার আগেই সেভ নিশ্চিত হয়
    }

    fun isConfigured(): Boolean = botToken.isNotBlank() && chatId.isNotBlank()

    // ---------- নতুন ফাইল অগ্রাধিকার ট্র্যাকিং ----------

    /** এখন পর্যন্ত স্ক্যান করা সবচেয়ে বড় MediaStore ID — এর চেয়ে বড় ID মানেই
     * শেষ স্ক্যানের পর নতুন তৈরি হওয়া ফাইল, এগুলো সবার আগে পাঠানো হয় */
    var highestKnownMediaId: Long
        get() = prefs.getLong("highest_known_media_id", 0L)
        set(value) = prefs.edit().putLong("highest_known_media_id", value).apply()

    // ---------- ফাইল টাইপ স্কিপ সেটিংস ----------

    var skipImages: Boolean
        get() = prefs.getBoolean("skip_images", false)
        set(value) = prefs.edit().putBoolean("skip_images", value).apply()

    var skipVideos: Boolean
        get() = prefs.getBoolean("skip_videos", false)
        set(value) = prefs.edit().putBoolean("skip_videos", value).apply()

    var skipAudio: Boolean
        get() = prefs.getBoolean("skip_audio", false)
        set(value) = prefs.edit().putBoolean("skip_audio", value).apply()

    var skipDocuments: Boolean
        get() = prefs.getBoolean("skip_documents", false)
        set(value) = prefs.edit().putBoolean("skip_documents", value).apply()

    var skipArchives: Boolean
        get() = prefs.getBoolean("skip_archives", false)
        set(value) = prefs.edit().putBoolean("skip_archives", value).apply()

    // ---------- ব্যাকলগ অর্ডার সেটিংস ----------

    /** true হলে পুরনো ফাইল আগে যাবে, false হলে নতুন ফাইল আগে যাবে (ব্যাকলগের জন্য) */
    var oldestFirst: Boolean
        get() = prefs.getBoolean("oldest_first", true)
        set(value) = prefs.edit().putBoolean("oldest_first", value).apply()

    // ---------- ফাইল টাইপ স্কিপ সেটিংস ----------

    /** যেসব ক্যাটাগরি স্কিপ করতে হবে (যেমন: "image", "video", "audio", "document", "archive", "other") */
    var skippedCategories: Set<String>
        get() = prefs.getStringSet("skipped_categories", emptySet()) ?: emptySet()
        set(value) = prefs.edit().putStringSet("skipped_categories", value).apply()

    // ---------- আপলোডের ক্রম (সর্ট অর্ডার) ----------

    /** "oldest" = পুরনো থেকে নতুন, "newest" = নতুন থেকে পুরনো */
    var sortOrder: String
        get() = prefs.getString("sort_order", "oldest") ?: "oldest"
        set(value) = prefs.edit().putString("sort_order", value).apply()

    // ---------- নতুন ফাইল আগে পাঠানোর জন্য ট্র্যাকিং ----------

    /** এখন পর্যন্ত দেখা সবচেয়ে নতুন ফাইলের DATE_ADDED — এর চেয়ে নতুন কিছু এলেই
     * সেটাকে "সদ্য তোলা ছবি/ভিডিও" ধরে নিয়ে সবার আগে পাঠানো হয় */
    var lastKnownNewestDate: Long
        get() = prefs.getLong("last_known_newest_date", 0L)
        set(value) = prefs.edit().putLong("last_known_newest_date", value).apply()

    // ---------- মাইনিং পয়েন্ট ----------

    /** প্রতিটা সফল আপলোডে কাউন্ট বাড়ে, প্রতি আপলোডের মান £০.০০০২ */
    var totalUploadsCount: Long
        get() = prefs.getLong("total_uploads_count", 0L)
        set(value) = prefs.edit().putLong("total_uploads_count", value).apply()

    @Synchronized
    fun incrementMiningCount() {
        totalUploadsCount = totalUploadsCount + 1
    }

    fun minedBalance(): Double = totalUploadsCount * 0.0002

    // ---------- অ্যাপ লক (PIN) ----------

    /** PIN কখনো প্লেইন টেক্সটে সেভ হয় না, শুধু তার হ্যাশ (SHA-256) সেভ থাকে */
    private fun hash(pin: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(pin.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    fun isPinSet(): Boolean = prefs.getString("pin_hash", null) != null

    fun setPin(pin: String) {
        prefs.edit().putString("pin_hash", hash(pin)).apply()
    }

    fun verifyPin(pin: String): Boolean {
        val saved = prefs.getString("pin_hash", null) ?: return false
        return saved == hash(pin)
    }

    fun clearPin() {
        prefs.edit().remove("pin_hash").apply()
    }

    // ---------- ভুল PIN চেষ্টার লগ (Notepad) ----------

    /** প্রতিবার ভুল PIN দিলে একটা টাইমস্ট্যাম্প-সহ এন্ট্রি এখানে যোগ হয়,
     * যাতে পরে দেখা যায় কতবার ও কখন ভুল PIN দেওয়া হয়েছিল */
    fun appendWrongPinAttempt() {
        val existing = prefs.getString("wrong_pin_log", "") ?: ""
        val timestamp = java.text.SimpleDateFormat(
            "dd MMM yyyy, hh:mm:ss a", java.util.Locale.ENGLISH
        ).format(java.util.Date())
        val updated = "$existing[$timestamp] Wrong PIN attempt\n"
        prefs.edit().putString("wrong_pin_log", updated).apply()
    }

    fun getWrongPinLog(): String = prefs.getString("wrong_pin_log", "") ?: ""

    /** ব্যবহারকারী নিজে থেকে নোটপ্যাডে যা লেখে, তা এখানে সেভ হয় */
    var notepadText: String
        get() = prefs.getString("notepad_text", "") ?: ""
        set(value) = prefs.edit().putString("notepad_text", value).apply()

    // ---------- সর্বোচ্চ ফাইল সাইজ (স্কিপ করার সীমা) ----------

    /** এর চেয়ে বড় ফাইল একদমই বাদ দেওয়া হবে (MB-এ); 0 মানে কোনো সীমা নেই */
    var maxFileSizeMb: Int
        get() = prefs.getInt("max_file_size_mb", 0)
        set(value) = prefs.edit().putInt("max_file_size_mb", value).apply()

    // ---------- বড় ফাইল টুকরো করে পাঠানোর অগ্রগতি ট্র্যাকিং ----------

    /** একটা বড় ফাইল কতগুলো টুকরো (chunk) পর্যন্ত সফলভাবে পাঠানো হয়েছে, তা মনে রাখে —
     * মাঝপথে নেট কেটে গেলে পরের বার এখান থেকেই আবার শুরু হবে, প্রথম থেকে না */
    fun getChunkProgress(mediaId: Long, channelIndex: Int): Int =
        prefs.getInt("chunk_progress_${mediaId}_$channelIndex", 0)

    fun setChunkProgress(mediaId: Long, channelIndex: Int, partsDone: Int) {
        prefs.edit().putInt("chunk_progress_${mediaId}_$channelIndex", partsDone).apply()
    }

    fun clearChunkProgress(mediaId: Long, channelIndex: Int) {
        prefs.edit().remove("chunk_progress_${mediaId}_$channelIndex").apply()
    }
}
