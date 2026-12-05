package com.example.telegrambackup

import android.content.ContentResolver
import android.net.Uri
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Telegram Bot API-র sendDocument এন্ডপয়েন্ট ব্যবহার করে ফাইল পাঠায়।
 * sendDocument ব্যবহার করা হয়েছে (sendPhoto নয়) কারণ এতে ছবি/ভিডিও/যেকোনো
 * ফাইল অরিজিনাল কোয়ালিটিতে যায়, Telegram কম্প্রেস করে না।
 */
class TelegramUploader(private val botToken: String, private val chatId: String) {

    // বড় ফাইলে আপলোড সময় বেশি লাগে — আগে টাইমআউট কম থাকায় সার্ভারে ফাইল
    // পৌঁছানোর পরও ক্লায়েন্ট-সাইডে "ব্যর্থ" ধরে নিয়ে আবার পাঠানোর (ডুপ্লিকেট) সম্ভাবনা ছিল
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(300, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .build()

    /**
     * localFile: আপলোড করার জন্য ক্যাশে কপি করা আসল ফাইল
     * caption: ফাইলের নাম/পাথ ক্যাপশন হিসেবে দেখানো হবে, যাতে কোনটা কী বোঝা যায়
     *
     * রিটার্ন করে true যদি সফল হয়, false হলে কলিং কোড পরে আবার চেষ্টা করবে।
     */
    fun uploadFile(localFile: File, caption: String): Boolean {
        if (!localFile.exists() || localFile.length() == 0L) return false

        // টেলিগ্রামের বট API-তে ফাইল সর্বোচ্চ ৫০ MB পাঠানো যায়
        val maxSizeBytes = 50 * 1024 * 1024
        if (localFile.length() > maxSizeBytes) {
            return false
        }

        val mediaType = guessMediaType(localFile.name)

        val requestBody = MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("chat_id", chatId)
            .addFormDataPart("caption", caption.take(1024))
            .addFormDataPart(
                "document",
                localFile.name,
                localFile.asRequestBody(mediaType)
            )
            .build()

        val request = Request.Builder()
            .url("https://api.telegram.org/bot$botToken/sendDocument")
            .post(requestBody)
            .build()

        return try {
            client.newCall(request).execute().use { response ->
                // শুধু HTTP স্ট্যাটাস না, Telegram-এর রেসপন্স বডিতে "ok":true
                // আছে কিনা সেটাও যাচাই করা হচ্ছে — আরও নিশ্চিতভাবে বোঝার জন্য
                // যে ফাইলটা সত্যিই গ্রহণ হয়েছে
                val body = response.body?.string() ?: ""
                response.isSuccessful && body.contains("\"ok\":true")
            }
        } catch (e: Exception) {
            false
        }
    }

    private fun guessMediaType(fileName: String) = when {
        fileName.endsWith(".jpg", true) || fileName.endsWith(".jpeg", true) -> "image/jpeg".toMediaTypeOrNull()
        fileName.endsWith(".png", true) -> "image/png".toMediaTypeOrNull()
        fileName.endsWith(".mp4", true) -> "video/mp4".toMediaTypeOrNull()
        fileName.endsWith(".pdf", true) -> "application/pdf".toMediaTypeOrNull()
        else -> "application/octet-stream".toMediaTypeOrNull()
    }
}
