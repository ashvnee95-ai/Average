package com.average.cricket

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

data class Innings(val team: String, val runs: Int, val wickets: Int)
data class MatchRecord(val first: Innings, val second: Innings)

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("average_store", MODE_PRIVATE) }
    private val matches = mutableListOf<MatchRecord>()
    private lateinit var teamOne: Spinner
    private lateinit var teamTwo: Spinner
    private lateinit var report: TextView
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    private val picker = registerForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNullOrEmpty()) return@registerForActivityResult
        val results = java.util.Collections.synchronizedList(mutableListOf<String>())
        var remaining = uris.size
        uris.forEach { uri ->
            try {
                recognizer.process(InputImage.fromFilePath(this, uri))
                    .addOnSuccessListener { results.add(it.text) }
                    .addOnFailureListener { results.add("OCR त्रुटि: " + (it.localizedMessage ?: "अज्ञात")) }
                    .addOnCompleteListener {
                        remaining--
                        if (remaining == 0) runOnUiThread { review(results.joinToString("\n\n--- अगला स्क्रीनशॉट ---\n\n")) }
                    }
            } catch (e: Exception) {
                results.add("तस्वीर नहीं पढ़ सके: " + (e.localizedMessage ?: ""))
                remaining--
                if (remaining == 0) review(results.joinToString("\n\n"))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadMatches()
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(24, 28, 24, 24); setBackgroundColor(0xFFF7F8F6.toInt()) }
        root.addView(TextView(this).apply { text = "AVERAGE"; textSize = 28f; setTextColor(0xFF176B45.toInt()); gravity = Gravity.CENTER; setPadding(0, 8, 0, 20) })
        root.addView(Button(this).apply { text = "स्क्रीनशॉट जोड़ें"; setOnClickListener { picker.launch("image/*") } })
        root.addView(TextView(this).apply { text = "पहली टीम"; textSize = 16f; setPadding(0, 16, 0, 4) })
        teamOne = Spinner(this); root.addView(teamOne)
        root.addView(TextView(this).apply { text = "VS"; textSize = 22f; gravity = Gravity.CENTER; setPadding(0, 8, 0, 8) })
        root.addView(TextView(this).apply { text = "दूसरी टीम"; textSize = 16f })
        teamTwo = Spinner(this); root.addView(teamTwo)
        root.addView(Button(this).apply { text = "औसत दिखाएँ"; setOnClickListener { calculate() } })
        report = TextView(this).apply { textSize = 17f; setTextColor(0xFF202820.toInt()); setPadding(4, 20, 4, 8) }
        root.addView(report)
        setContentView(ScrollView(this).apply { addView(root) })
        refreshTeams()
    }

    private fun canonical(name: String): String = name.replace(Regex("\\s*\\([^)]*\\)"), "").trim().replace(Regex("\\s+"), " ")
    private fun key(name: String) = canonical(name).lowercase(Locale.ROOT)

    private fun review(ocr: String) {
        val input = EditText(this).apply { setText(ocr); minLines = 9; gravity = Gravity.TOP; hint = "पहचाना गया टेक्स्ट जाँचें और सुधारें" }
        android.app.AlertDialog.Builder(this).setTitle("स्कोर जाँचें")
            .setMessage("OCR में गलती हो सकती है। सेव करने से पहले टेक्स्ट जाँचें।")
            .setView(input).setPositiveButton("रिकॉर्ड सेव करें") { _, _ ->
                val parsed = parseRecords(input.text.toString())
                if (parsed.isEmpty()) Toast.makeText(this, "दोनों टीमों के स्कोर पहचान नहीं हुए। रिकॉर्ड सेव नहीं हुआ।", Toast.LENGTH_LONG).show()
                else {
                    val added = parsed.filterNot { p -> matches.any { sameMatch(it, p) } }
                    matches.addAll(added); saveMatches(); refreshTeams()
                    Toast.makeText(this, "नए मैच जोड़े: ${added.size}", Toast.LENGTH_LONG).show()
                }
            }.setNegativeButton("रद्द करें", null).show()
    }

    private fun sameMatch(a: MatchRecord, b: MatchRecord): Boolean {
        val ak = setOf(key(a.first.team), key(a.second.team))
        val bk = setOf(key(b.first.team), key(b.second.team))
        return ak == bk && a.first.runs == b.first.runs && a.first.wickets == b.first.wickets &&
            a.second.runs == b.second.runs && a.second.wickets == b.second.wickets
    }

    private fun parseRecords(text: String): List<MatchRecord> {
        val pattern = Regex("(?m)^\\s*([A-Za-z][A-Za-z .’'()_-]{1,35}?)\\s+(\\d{1,3})\\s*[/ -]\\s*(\\d)\\b")
        val rows = pattern.findAll(text).mapNotNull {
            val team = canonical(it.groupValues[1])
            val runs = it.groupValues[2].toIntOrNull()
            val wickets = it.groupValues[3].toIntOrNull()
            if (team.isBlank() || runs == null || wickets == null || wickets > 10) null else Innings(team, runs, wickets)
        }.toList()
        return rows.chunked(2).filter { it.size == 2 && key(it[0].team) != key(it[1].team) }
            .map { MatchRecord(it[0], it[1]) }
    }

    private fun refreshTeams() {
        val teams = matches.flatMap { listOf(it.first.team, it.second.team) }.distinctBy { key(it) }.sorted()
        val values = if (teams.isEmpty()) listOf("पहले स्क्रीनशॉट जोड़ें") else teams
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, values).also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        teamOne.adapter = adapter; teamTwo.adapter = adapter
        if (values.size > 1) teamTwo.setSelection(1)
        report.text = "सहेजे गए मैच: ${matches.size}\nदो टीमें चुनकर केवल उनके आपसी मैचों का औसत देखें।"
    }

    private fun calculate() {
        val a = teamOne.selectedItem?.toString() ?: return
        val b = teamTwo.selectedItem?.toString() ?: return
        if (a == b || matches.isEmpty()) { report.text = "दो अलग टीमें चुनें और मैच जोड़ें।"; return }
        val head = matches.filter { setOf(key(it.first.team), key(it.second.team)) == setOf(key(a), key(b)) }
        if (head.isEmpty()) { report.text = "$a और $b के आपसी मैच उपलब्ध नहीं हैं।"; return }
        fun average(team: String, field: (Innings) -> Int): Double {
            val scores = head.mapNotNull { m -> listOf(m.first, m.second).firstOrNull { key(it.team) == key(team) }?.let(field) }
            return if (scores.isEmpty()) 0.0 else scores.average()
        }
        report.text = "$a vs $b\nआपसी मैच: ${head.size}\n\n$a\nऔसत रन: ${"%.2f".format(average(a) { it.runs })}\nऔसत विकेट: ${"%.2f".format(average(a) { it.wickets })}\n\n$b\nऔसत रन: ${"%.2f".format(average(b) { it.runs })}\nऔसत विकेट: ${"%.2f".format(average(b) { it.wickets })}"
    }

    private fun saveMatches() {
        val arr = JSONArray()
        matches.forEach { m -> arr.put(JSONObject().put("first", json(m.first)).put("second", json(m.second))) }
        prefs.edit().putString("matches", arr.toString()).apply()
    }
    private fun json(i: Innings) = JSONObject().put("team", i.team).put("runs", i.runs).put("wickets", i.wickets)
    private fun loadMatches() {
        val arr = runCatching { JSONArray(prefs.getString("matches", "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) runCatching {
            val o = arr.getJSONObject(i)
            fun read(k: String): Innings { val x = o.getJSONObject(k); return Innings(x.getString("team"), x.getInt("runs"), x.getInt("wickets")) }
            matches.add(MatchRecord(read("first"), read("second")))
        }
    }
}
