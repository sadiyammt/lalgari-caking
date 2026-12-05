package com.example.telegrambackup

/**
 * ফাইলের নাম দেখে এটা কোন ক্যাটাগরির (ছবি/ভিডিও/অডিও/ডকুমেন্ট/আর্কাইভ/অন্যান্য)
 * তা বের করে। Settings স্ক্রিনে ব্যবহারকারী যে ক্যাটাগরি স্কিপ করতে চান,
 * সেটা বাছাই করলে এখান থেকেই মিলিয়ে দেখা হয়।
 */
object FileCategory {

    const val IMAGE = "image"
    const val VIDEO = "video"
    const val AUDIO = "audio"
    const val DOCUMENT = "document"
    const val ARCHIVE = "archive"
    const val OTHER = "other"

    // UI-তে দেখানোর জন্য সুন্দর নাম
    val displayNames = mapOf(
        IMAGE to "Images (jpg, png, etc.)",
        VIDEO to "Videos (mp4, mov, etc.)",
        AUDIO to "Audio (mp3, m4a, etc.)",
        DOCUMENT to "Documents (pdf, txt, doc, etc.)",
        ARCHIVE to "Archives (zip, rar, etc.)",
        OTHER to "Other / unknown file types"
    )

    val allCategories = listOf(IMAGE, VIDEO, AUDIO, DOCUMENT, ARCHIVE, OTHER)

    private val imageExt = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
    private val videoExt = setOf("mp4", "mkv", "mov", "avi", "3gp", "webm", "m4v")
    private val audioExt = setOf("mp3", "m4a", "wav", "ogg", "flac", "aac", "opus")
    private val documentExt = setOf("pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv")
    private val archiveExt = setOf("zip", "rar", "7z", "tar", "gz")

    fun categoryFor(fileName: String): String {
        val ext = fileName.substringAfterLast('.', "").lowercase()
        return when (ext) {
            in imageExt -> IMAGE
            in videoExt -> VIDEO
            in audioExt -> AUDIO
            in documentExt -> DOCUMENT
            in archiveExt -> ARCHIVE
            else -> OTHER
        }
    }
}
