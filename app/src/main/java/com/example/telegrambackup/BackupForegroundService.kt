package com.example.telegrambackup

import android.app.*
import android.content.pm.ServiceInfo
import android.content.Intent
import android.database.ContentObserver
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.util.concurrent.Executors
import kotlin.math.ceil
import kotlin.math.min

/**
 * এই সার্ভিসটা ব্যাকগ্রাউন্ডে সবসময় চলে এবং MediaStore-এ নতুন কোনো ফাইল
 * (ছবি, ভিডিও, ডকুমেন্ট ইত্যাদি) যোগ হলেই সেটা ডিটেক্ট করে Telegram-এ পাঠায়।
 */
class BackupForegroundService : Service() {

    private lateinit var prefs: PrefsManager
    private lateinit var observer: ContentObserver
    private val workExecutor = Executors.newSingleThreadExecutor()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    companion object {
        const val CHANNEL_ID = "backup_channel"
        const val NOTIF_ID = 1001
    }

    /** নতুন ফাইলের নিরাপদ, স্থায়ী কপি রাখার ফোল্ডার — ক্যাশের মতো সিস্টেম
     * নিজে থেকে মুছে দেয় না, তাই এখানে রাখা কপি নির্ভরযোগ্য */
    private val pendingUploadsDir: File
        get() = File(filesDir, "pending_uploads")

    override fun onCreate() {
        super.onCreate()
        prefs = PrefsManager(this)
        prefs.lastHeartbeat = System.currentTimeMillis()
        startForeground(NOTIF_ID, buildNotification("Backup service is running"))

        // নতুন ফাইল এলে Android এই observer-কে নোটিফাই করবে
        observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                super.onChange(selfChange, uri)
                workExecutor.execute { scanForNewFiles() }
            }
        }

        // সব ধরনের ফাইল (ছবি, ভিডিও, ডকুমেন্ট) কভার করতে external files URI তে observer বসানো হলো
        contentResolver.registerContentObserver(
            MediaStore.Files.getContentUri("external"),
            true,
            observer
        )

        // সার্ভিস চালু হওয়ার সাথে সাথে একবার পুরনো/মিস হওয়া ফাইলও চেক করে নেওয়া হলো
        workExecutor.execute { scanForNewFiles() }

        // "pending_uploads" ফোল্ডারটা অ্যাপের নিজস্ব স্থায়ী জায়গা (cache না, filesDir-এ) —
        // নতুন ছবি/ভিডিও ধরা পড়লে ইন্টারনেট থাকুক বা না থাকুক সাথে সাথেই এখানে একটা কপি
        // রাখা হয়, যাতে মূল ফাইল পরে কোনোভাবে ডিলিট হয়ে গেলেও ব্যাকআপ করা যায়
        pendingUploadsDir.mkdirs()

        // ইন্টারনেট ফিরে এলে সাথে সাথে বকেয়া ফাইলগুলো আপলোড করার জন্য শোনা হচ্ছে।
        // এতে নতুন কোনো ফাইল আসার জন্য অপেক্ষা করতে হয় না, নেট ফিরলেই আপলোড শুরু হয়ে যায়।
        val connectivityManager = getSystemService(ConnectivityManager::class.java)
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        networkCallback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                super.onAvailable(network)
                workExecutor.execute { scanForNewFiles() }
            }
        }
        connectivityManager.registerNetworkCallback(request, networkCallback!!)
    }

    /** ইন্টারনেট সংযোগ আছে কিনা চেক করে — না থাকলে অকারণে আপলোড চেষ্টা করা হয় না */
    private fun isInternetAvailable(): Boolean {
        val connectivityManager = getSystemService(ConnectivityManager::class.java)
        val network = connectivityManager.activeNetwork ?: return false
        val capabilities = connectivityManager.getNetworkCapabilities(network) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // সিস্টেম মেমোরির চাপে সার্ভিস কিল করলে, এটা শেষবার দেওয়া ইন্টেন্ট সহ আবার চালু হবে
        return START_REDELIVER_INTENT
    }

    override fun onDestroy() {
        super.onDestroy()
        contentResolver.unregisterContentObserver(observer)
        networkCallback?.let {
            try {
                getSystemService(ConnectivityManager::class.java).unregisterNetworkCallback(it)
            } catch (e: Exception) {
                // সার্ভিস আগেই বন্ধ হয়ে গেলে callback আনরেজিস্টার করতে গিয়ে এরর হতে পারে, উপেক্ষা করা হলো
            }
        }
        workExecutor.shutdown()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /**
     * MediaStore-এ থাকা সব ফাইল দেখে, যেগুলো এখনো আপলোড হয়নি সেগুলো আপলোড করে।
     */
    private fun scanForNewFiles() {
        // সার্ভিস যে এখনো বেঁচে আছে ও কাজ করছে, তার প্রমাণ হিসেবে সময় লিখে রাখা হলো।
        // Watchdog Worker এটা দেখে বুঝবে সার্ভিস নিঃশব্দে বন্ধ হয়ে গেছে কিনা।
        prefs.lastHeartbeat = System.currentTimeMillis()

        // ইন্টারনেট থাকুক বা না থাকুক, নতুন ফাইলের একটা নিরাপদ কপি সাথে সাথেই
        // pendingUploadsDir-এ রাখা হয়। এতে ইন্টারনেট ফেরার আগেই যদি মূল ফাইল
        // (গ্যালারি থেকে) ডিলিট হয়ে যায়, তাও ব্যাকআপ করা সম্ভব হবে।
        try {
            secureNewFilesLocally()
        } catch (e: Exception) {
            // নিরাপদ কপি করতে সমস্যা হলেও সার্ভিস চলতে থাকবে, পরের স্ক্যানে আবার চেষ্টা হবে
        }

        // ইন্টারনেট না থাকলে এখানেই থেমে যাওয়া হচ্ছে — অকারণে আপলোড
        // চেষ্টা করে ব্যাটারি/ডেটা নষ্ট করবে না। নেট ফিরলে networkCallback
        // (onCreate-এ রেজিস্টার করা) নিজে থেকেই আবার স্ক্যান চালাবে।
        if (!isInternetAvailable()) {
            updateNotification("Waiting for internet connection…")
            return
        }

        // পুরো স্ক্যানটা try-catch এ মোড়ানো হলো, যাতে কোনো একটা ফাইলে
        // অপ্রত্যাশিত সমস্যা হলেও (করাপ্ট ফাইল, নেটওয়ার্ক এক্সসেপশন ইত্যাদি)
        // পুরো সার্ভিস ক্র্যাশ করে বন্ধ হয়ে না যায়
        try {
            doScanForNewFiles()
        } catch (e: Exception) {
            updateNotification("Backup running (recovered from an error)")
        }
    }

    /** নতুন ফাইল (আগের সর্বোচ্চ ID-এর চেয়ে বড়) খুঁজে তার একটা কপি নিরাপদে
     * pendingUploadsDir-এ রাখে — এটা নেট থাকা না-থাকা নির্বিশেষে চলে */
    private fun secureNewFilesLocally() {
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE
        )
        val previousHighestId = prefs.highestKnownMediaId
        var newHighestId = previousHighestId

        contentResolver.query(
            collection, projection,
            "${MediaStore.Files.FileColumns.SIZE} > 0 AND ${MediaStore.Files.FileColumns._ID} > ?",
            arrayOf(previousHighestId.toString()),
            "${MediaStore.Files.FileColumns._ID} ASC"
        )?.use { cursor ->
            val idColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val mimeColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val sizeColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColIdx)
                if (id > newHighestId) newHighestId = id
                val name = cursor.getString(nameColIdx) ?: "file_$id"
                val mimeType = cursor.getString(mimeColIdx)
                val sizeBytes = cursor.getLong(sizeColIdx)
                if (shouldSkipFile(mimeType, name, sizeBytes)) continue
                if (prefs.isAlreadyUploaded(id, 1)) continue

                val holdingFile = File(pendingUploadsDir, "${id}_$name")
                if (holdingFile.exists()) continue // আগেই নিরাপদে কপি করা আছে

                val fileUri = Uri.withAppendedPath(collection, id.toString())
                try {
                    contentResolver.openInputStream(fileUri)?.use { input ->
                        FileOutputStream(holdingFile).use { output -> input.copyTo(output) }
                    }
                } catch (e: Exception) {
                    holdingFile.delete() // আধা-কপি হয়ে থাকলে মুছে ফেলা, পরে আবার চেষ্টা হবে
                }
            }
        }

        if (newHighestId > previousHighestId) {
            prefs.highestKnownMediaId = newHighestId
        }
    }

    private fun doScanForNewFiles() {
        if (!prefs.isConfigured()) return

        // একটামাত্র বট — জটিলতা এড়াতে দ্বিতীয় বট ফিচার সরিয়ে ফেলা হয়েছে
        val destinations = listOf(1 to TelegramUploader(prefs.botToken, prefs.chatId))

        // ---------- ধাপ ১: আগে নিরাপদে রাখা (নতুন) ফাইলগুলো সবার আগে পাঠানো ----------
        uploadPendingHeldFiles(destinations)

        // ---------- ধাপ ২: বাকি ব্যাকলগ, ব্যবহারকারীর বাছাই করা অর্ডারে ----------
        val collection = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.DATE_ADDED,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE
        )
        val selection = "${MediaStore.Files.FileColumns.SIZE} > 0 AND ${MediaStore.Files.FileColumns._ID} <= ?"
        val backlogOrder = if (prefs.oldestFirst) "ASC" else "DESC"

        contentResolver.query(
            collection, projection, selection,
            arrayOf(prefs.highestKnownMediaId.toString()),
            "${MediaStore.Files.FileColumns.DATE_ADDED} $backlogOrder"
        )?.use { cursor ->
            val idColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val mimeColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val sizeColIdx = cursor.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idColIdx)
                val name = cursor.getString(nameColIdx) ?: "file_$id"
                val mimeType = cursor.getString(mimeColIdx)
                val sizeBytes = cursor.getLong(sizeColIdx)
                if (shouldSkipFile(mimeType, name, sizeBytes)) continue
                if (uploadToAllPending(collection, id, name, destinations)) {
                    sleepBetweenUploads()
                }
            }
        }
    }

    /** আগে নিরাপদে কপি করে রাখা ফাইলগুলো (pendingUploadsDir) আপলোড করে।
     * সফল হলে, বা আগেই সব ডেস্টিনেশনে পাঠানো হয়ে থাকলে, কপিটা মুছে ফেলা হয়। */
    private fun uploadPendingHeldFiles(destinations: List<Pair<Int, TelegramUploader>>) {
        val files = pendingUploadsDir.listFiles() ?: return
        for (file in files) {
            val id = file.name.substringBefore('_').toLongOrNull() ?: continue
            val name = file.name.substringAfter('_', file.name)

            val pendingDestinations = destinations.filter { (ch, _) -> !prefs.isAlreadyUploaded(id, ch) }
            if (pendingDestinations.isEmpty()) {
                file.delete() // আগেই সব জায়গায় পাঠানো হয়ে গেছে
                continue
            }

            var attempted = false
            for ((channelIndex, uploader) in pendingDestinations) {
                val success = uploadFileMaybeChunked(file, name, id, channelIndex, uploader)
                attempted = true
                if (success) {
                    prefs.markUploaded(id, channelIndex)
                    updateNotification("Last uploaded: $name")
                }
            }
            if (attempted) sleepBetweenUploads()

            val stillPending = destinations.any { (ch, _) -> !prefs.isAlreadyUploaded(id, ch) }
            if (!stillPending) file.delete()
        }
    }

    /** Telegram-এর API পলিসি অনুযায়ী সেকেন্ডে ১টার বেশি মেসেজ পাঠানো উচিত না —
     * তাই প্রতিটা সফল আপলোডের পর ১ সেকেন্ড বিরতি দেওয়া হয়, যাতে রেট-লিমিটে
     * (429 Too Many Requests) না পড়ে */
    private fun sleepBetweenUploads() {
        try {
            Thread.sleep(1000)
        } catch (e: InterruptedException) {
            // কিছু করার দরকার নেই
        }
    }

    /** mime type, এক্সটেনশন ও সাইজ দেখে, ইউজারের সেটিংস অনুযায়ী এই ফাইল স্কিপ করা উচিত কিনা তা ঠিক করে */
    private fun shouldSkipFile(mimeType: String?, fileName: String, sizeBytes: Long = 0L): Boolean {
        val mime = mimeType ?: ""
        val ext = fileName.substringAfterLast('.', "").lowercase()

        // সর্বোচ্চ ফাইল সাইজ সেটিংস (0 মানে কোনো সীমা নেই) — এর চেয়ে বড় হলে
        // সরাসরি বাদ, চাঙ্ক করেও পাঠানো হবে না
        if (prefs.maxFileSizeMb > 0 && sizeBytes > prefs.maxFileSizeMb.toLong() * 1024 * 1024) {
            return true
        }

        return when {
            prefs.skipImages && mime.startsWith("image/") -> true
            prefs.skipVideos && mime.startsWith("video/") -> true
            prefs.skipAudio && mime.startsWith("audio/") -> true
            prefs.skipArchives && ext in setOf("zip", "rar", "7z", "tar", "gz") -> true
            prefs.skipDocuments && (
                mime.startsWith("application/pdf") ||
                    mime.startsWith("text/") ||
                    mime.contains("document") ||
                    ext in setOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt")
                ) -> true
            else -> false
        }
    }

    /** একটা নির্দিষ্ট ফাইল, যেসব ডেস্টিনেশনে এখনো যায়নি সেখানে পাঠায়।
     * রিটার্ন করে true যদি অন্তত একবার আপলোডের চেষ্টা হয় (তখনই বিরতি দেওয়ার দরকার হয়) */
    private fun uploadToAllPending(
        collection: Uri,
        id: Long,
        name: String,
        destinations: List<Pair<Int, TelegramUploader>>
    ): Boolean {
        val pendingDestinations = destinations.filter { (channelIndex, _) ->
            !prefs.isAlreadyUploaded(id, channelIndex)
        }
        if (pendingDestinations.isEmpty()) return false // সবগুলোতেই আগে পাঠানো হয়ে গেছে

        val fileUri = Uri.withAppendedPath(collection, id.toString())
        val localCopy = copyToCache(fileUri, name) ?: return false

        var attempted = false
        for ((channelIndex, uploader) in pendingDestinations) {
            val success = uploadFileMaybeChunked(localCopy, name, id, channelIndex, uploader)
            attempted = true
            if (success) {
                prefs.markUploaded(id, channelIndex)
                updateNotification("Last uploaded: $name")
            }
            // ব্যর্থ হলে মার্ক করা হচ্ছে না, পরের স্ক্যানে শুধু এই চ্যানেলেই আবার চেষ্টা হবে
        }

        localCopy.delete() // ক্যাশ থেকে মুছে ফেলা, ফোনের আসল ফাইল অক্ষত থাকে
        return attempted
    }

    // Telegram Bot API-তে একটা ফাইল সর্বোচ্চ ৫০ MB পাঠানো যায়; নিরাপদ মার্জিন
    // রাখতে ৪৫ MB-কে এক-একটা টুকরোর (chunk) সাইজ হিসেবে ব্যবহার করা হচ্ছে
    private val chunkSizeBytes = 45L * 1024 * 1024

    /** ফাইলের সাইজ অনুযায়ী ঠিক করে সরাসরি পাঠাবে, নাকি টুকরো টুকরো করে পাঠাবে */
    private fun uploadFileMaybeChunked(
        file: File,
        name: String,
        id: Long,
        channelIndex: Int,
        uploader: TelegramUploader
    ): Boolean {
        return if (file.length() > chunkSizeBytes) {
            uploadInChunks(file, name, id, channelIndex, uploader)
        } else {
            uploader.uploadFile(file, name)
        }
    }

    /** ৫০ MB-এর বেশি সাইজের ফাইল একাধিক টুকরোয় ভাগ করে আলাদা আলাদা মেসেজ হিসেবে
     * পাঠায় (যেমন photo.mp4.part001of015, photo.mp4.part002of015 ...)। মাঝপথে
     * নেট কেটে গেলে বা ব্যর্থ হলে, কোন টুকরো পর্যন্ত গেছে তা মনে রাখা হয় — পরের
     * স্ক্যানে প্রথম থেকে না, সেখান থেকেই আবার শুরু হবে। */
    private fun uploadInChunks(
        sourceFile: File,
        originalName: String,
        id: Long,
        channelIndex: Int,
        uploader: TelegramUploader
    ): Boolean {
        val totalParts = ceil(sourceFile.length().toDouble() / chunkSizeBytes).toInt().coerceAtLeast(1)
        val alreadyDone = prefs.getChunkProgress(id, channelIndex)

        for (partIndex in alreadyDone until totalParts) {
            val start = partIndex * chunkSizeBytes
            val end = min(start + chunkSizeBytes, sourceFile.length())
            val chunkFile = File(cacheDir, "chunk_${id}_${channelIndex}_${partIndex}.part")

            try {
                RandomAccessFile(sourceFile, "r").use { raf ->
                    raf.seek(start)
                    val buffer = ByteArray((end - start).toInt())
                    raf.readFully(buffer)
                    FileOutputStream(chunkFile).use { it.write(buffer) }
                }
            } catch (e: Exception) {
                chunkFile.delete()
                return false // পরের স্ক্যানে এই অংশ থেকেই আবার চেষ্টা হবে (alreadyDone অপরিবর্তিত)
            }

            val partNumber = (partIndex + 1).toString().padStart(3, '0')
            val totalLabel = totalParts.toString().padStart(3, '0')
            val partLabel = "$originalName.part${partNumber}of$totalLabel"

            val success = uploader.uploadFile(chunkFile, partLabel)
            chunkFile.delete()

            if (!success) return false // রেজ্যুম-পয়েন্ট সেভ করা রইল, এখান থেকেই পরে আবার চেষ্টা হবে

            prefs.setChunkProgress(id, channelIndex, partIndex + 1)
            sleepBetweenUploads() // প্রতিটা টুকরোর পরও রেট-লিমিট এড়াতে বিরতি
        }

        prefs.clearChunkProgress(id, channelIndex) // সব টুকরো সফল, রেজ্যুম তথ্যের আর দরকার নেই
        return true
    }

    /** কনটেন্ট URI থেকে ফাইলটা অ্যাপের ক্যাশে কপি করে, কারণ আপলোডের জন্য একটা real File লাগে */
    private fun copyToCache(uri: Uri, displayName: String): File? {
        return try {
            val outFile = File(cacheDir, displayName)
            contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(outFile).use { output ->
                    input.copyTo(output)
                }
            }
            outFile
        } catch (e: Exception) {
            null
        }
    }

    private fun buildNotification(text: String): Notification {
        val channel = NotificationChannel(
            CHANNEL_ID, "Backup Service", NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Syncora")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_upload)
            .setOngoing(true)
            .build()
    }

    private fun updateNotification(text: String) {
        val notification = buildNotification(text)
        getSystemService(NotificationManager::class.java).notify(NOTIF_ID, notification)
    }
}
