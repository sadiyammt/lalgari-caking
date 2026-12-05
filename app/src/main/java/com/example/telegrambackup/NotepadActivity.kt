package com.example.telegrambackup

import android.os.Bundle
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.example.telegrambackup.databinding.ActivityNotepadBinding

/**
 * ভুল PIN দেওয়ার পর এই স্ক্রিনটা খোলে। এটা একটা সাধারণ নোটপ্যাড —
 * ব্যবহারকারী এখানে যেকোনো লেখা সেভ করে রাখতে পারে, এবং নিচে কতবার
 * ভুল PIN দেওয়া হয়েছিল তার একটা টাইমস্ট্যাম্প-সহ লগ দেখা যায়।
 */
class NotepadActivity : AppCompatActivity() {

    private lateinit var binding: ActivityNotepadBinding
    private lateinit var prefs: PrefsManager

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityNotepadBinding.inflate(layoutInflater)
        setContentView(binding.root)

        prefs = PrefsManager(this)
        binding.editNoteText.setText(prefs.notepadText)
        binding.txtPinLog.text = prefs.getWrongPinLog().ifBlank { "No attempts logged yet." }

        binding.btnSaveNote.setOnClickListener {
            prefs.notepadText = binding.editNoteText.text.toString()
            Toast.makeText(this, "Note saved", Toast.LENGTH_SHORT).show()
        }
    }
}
