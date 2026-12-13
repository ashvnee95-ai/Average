package com.average.cricket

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
        val results = arrayOfNulls<String>(uris.size)
        var remaining = uris.size
        uris.forEachIndexed { index, uri ->
            try {
                recognizer.process(InputImage.fromFilePath(this, uri))
                    .addOnSuccessListener { results[index] = it.text }
                    .addOnFailureListener { results[index] = "OCR त्रुटि: " + (it.localizedMessage ?: "अज्ञात") }
                    .addOnCompleteListener {
                        remaining--
                        if (remaining == 0) runOnUiThread {
                            review(results.filterNotNull().joinToString("\n\n--- अगला स्क्रीनशॉट ---\n\n"))
                        }
                    }
            } catch (e: Exception) {
                results[index] = "तस्वीर नहीं पढ़ सके: " + (e.localizedMessage ?: "")
                remaining--
                if (remaining == 0) review(results.filterNotNull().joinToString("\n\n"))
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadMatches()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 28, 24, 24)
            setBackgroundColor(0xFFF7F8F6.toInt())
        }
        root.addView(TextView(this).apply {
            text = "AVERAGE"; textSize = 28f; setTextColor(0xFF176B45.toInt())
            gravity = Gravity.CENTER; setPadding(0, 8, 0, 20)
        })
        root.addView(Button(this).apply {
            text = "स्क्रीनशॉट जोड़ें"
            setOnClickListener { picker.launch("image/*") }
        })
        root.addView(TextView(this).apply { text = "पहली टीम"; textSize = 16f; setPadding(0, 16, 0, 4) })
        teamOne = Spinner(this); root.addView(teamOne)
        root.addView(TextView(this).apply {
            text = "VS"; textSize = 22f; gravity = Gravity.CENTER; setPadding(0, 8, 0, 8)
        })
        root.addView(TextView(this).apply { text = "दूसरी टीम"; textSize = 16f })
        teamTwo = Spinner(this); root.addView(teamTwo)
        root.addView(Button(this).apply {
            text = "औसत दिखाएँ"; setOnClickListener { calculate() }
        })
        root.addView(Button(this).apply {
            text = "मैच हिस्ट्री / रिकॉर्ड प्रबंधित करें"
            setOnClickListener { showHistory() }
        })
        report = TextView(this).apply {
            textSize = 17f; setTextColor(0xFF202820.toInt()); setPadding(4, 20, 4, 8)
        }
        root.addView(report)
        setContentView(ScrollView(this).apply { addView(root) })
        refreshTeams()
    }

    private fun canonical(name: String): String =
        name.replace(Regex("\\s*\\([^)]*\\)"), "").trim().replace(Regex("\\s+"), " ")
    private fun key(name: String) = canonical(name).lowercase(Locale.ROOT)

    private fun review(ocr: String) {
        val input = EditText(this).apply {
            setText(ocr); minLines = 10; gravity = Gravity.TOP
            hint = "टीम और स्कोर जाँचें। जरूरत हो तो सुधारें।"
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("स्कोर जाँचें")
            .setMessage("हर स्क्रीनशॉट का टेक्स्ट अलग रखा गया है। OCR में गलती हो सकती है; सेव करने से पहले जाँचें।")
            .setView(input)
            .setPositiveButton("रिकॉर्ड सेव करें") { _, _ ->
                val parsed = parseRecords(input.text.toString())
                if (parsed.isEmpty()) {
                    Toast.makeText(this, "टीम और स्कोर पहचान नहीं हुए। उदाहरण: India 182/5", Toast.LENGTH_LONG).show()
                } else {
                    var added = 0
                    parsed.forEach { p ->
                        if (matches.none { sameMatch(it, p) }) { matches.add(p); added++ }
                    }
                    saveMatches(); refreshTeams()
                    Toast.makeText(this, "नए मैच जोड़े: $added | पहले से मौजूद: ${parsed.size - added}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("रद्द करें", null)
            .show()
    }

    private fun sameMatch(a: MatchRecord, b: MatchRecord): Boolean {
        val aMap = listOf(a.first, a.second).associateBy { key(it.team) }
        val bMap = listOf(b.first, b.second).associateBy { key(it.team) }
        if (aMap.keys != bMap.keys) return false
        return aMap.all { (team, innings) ->
            val other = bMap[team] ?: return@all false
            innings.runs == other.runs && innings.wickets == other.wickets
        }
    }

    private fun parseRecords(text: String): List<MatchRecord> {
        val output = mutableListOf<MatchRecord>()
        val blocks = text.split(Regex("(?i)---\\s*अगला स्क्रीनशॉट\\s*---"))
        val score = Regex("^(.*?)[ :|]+(\\d{1,3})\\s*[/\\-–]\\s*(\\d{1,2})(?:\\s*\\(.*\\))?$")
        val scoreOnly = Regex("^(\\d{1,3})\\s*[/\\-–]\\s*(\\d{1,2})(?:\\s*\\(.*\\))?$")
        for (block in blocks) {
            val found = mutableListOf<Innings>()
            val lines = block.lines().map { it.trim().replace(Regex("\\s+"), " ") }.filter { it.isNotBlank() }
            for (i in lines.indices) {
                val line = lines[i]
                val inline = score.matchEntire(line)
                val parsed = if (inline != null) {
                    val team = cleanTeam(inline.groupValues[1])
                    makeInnings(team, inline.groupValues[2], inline.groupValues[3])
                } else {
                    val only = scoreOnly.matchEntire(line)
                    if (only != null && i > 0) {
                        val team = cleanTeam(lines[i - 1])
                        makeInnings(team, only.groupValues[1], only.groupValues[2])
                    } else null
                }
                if (parsed != null && found.none { key(it.team) == key(parsed.team) }) found.add(parsed)
            }
            if (found.size >= 2) {
                // A scorecard may contain extra rows; keep the first two distinct team innings.
                val a = found[0]; val b = found[1]
                if (key(a.team) != key(b.team)) output.add(MatchRecord(a, b))
            }
        }
        return output
    }

    private fun cleanTeam(raw: String): String {
        return raw.replace(Regex("(?i)\\b(innings|scorecard|batting|bowling|total|result)\\b.*$"), "")
            .replace(Regex("[^A-Za-z .’'()_-]"), " ").trim().replace(Regex("\\s+"), " ")
    }

    private fun makeInnings(team: String, runsText: String, wicketsText: String): Innings? {
        val runs = runsText.toIntOrNull() ?: return null
        val wickets = wicketsText.toIntOrNull() ?: return null
        if (team.length < 2 || runs > 999 || wickets !in 0..10) return null
        return Innings(canonical(team), runs, wickets)
    }

    private fun refreshTeams() {
        val oldOne = teamOne.selectedItem?.toString()
        val oldTwo = teamTwo.selectedItem?.toString()
        val teams = matches.flatMap { listOf(it.first.team, it.second.team) }
            .distinctBy { key(it) }.sorted()
        val values = if (teams.isEmpty()) listOf("पहले स्क्रीनशॉट जोड़ें") else teams
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, values)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        teamOne.adapter = adapter; teamTwo.adapter = adapter
        oldOne?.let { v -> values.indexOfFirst { key(it) == key(v) }.takeIf { it >= 0 }?.let { teamOne.setSelection(it) } }
        oldTwo?.let { v -> values.indexOfFirst { key(it) == key(v) }.takeIf { it >= 0 }?.let { teamTwo.setSelection(it) } }
        if (values.size > 1 && teamTwo.selectedItemPosition == teamOne.selectedItemPosition) teamTwo.setSelection(1)
        report.text = "सहेजे गए मैच: ${matches.size}\nदो टीमें चुनकर केवल उनके आपसी मैचों का औसत देखें।"
    }

    private fun calculate() {
        val a = teamOne.selectedItem?.toString() ?: return
        val b = teamTwo.selectedItem?.toString() ?: return
        if (matches.isEmpty() || key(a) == key(b) || a == "पहले स्क्रीनशॉट जोड़ें") {
            report.text = "दो अलग टीमें चुनें और मैच जोड़ें।"; return
        }
        val head = matches.filter {
            setOf(key(it.first.team), key(it.second.team)) == setOf(key(a), key(b))
        }
        if (head.isEmpty()) { report.text = "$a और $b के आपसी मैच उपलब्ध नहीं हैं।"; return }
        fun average(team: String, field: (Innings) -> Int): Double {
            val scores = head.mapNotNull { m ->
                listOf(m.first, m.second).firstOrNull { key(it.team) == key(team) }?.let(field)
            }
            return if (scores.isEmpty()) 0.0 else scores.average()
        }
        report.text = "$a vs $b\nआपसी मैच: ${head.size}\n\n$a\nऔसत रन: ${"%.2f".format(Locale.ROOT, average(a) { it.runs })}\nऔसत विकेट: ${"%.2f".format(Locale.ROOT, average(a) { it.wickets })}\n\n$b\nऔसत रन: ${"%.2f".format(Locale.ROOT, average(b) { it.runs })}\nऔसत विकेट: ${"%.2f".format(Locale.ROOT, average(b) { it.wickets })}"
    }

    private fun showHistory() {
        if (matches.isEmpty()) {
            Toast.makeText(this, "अभी कोई मैच सेव नहीं है।", Toast.LENGTH_SHORT).show(); return
        }
        val labels = matches.mapIndexed { i, m ->
            "${i + 1}. ${m.first.team} ${m.first.runs}/${m.first.wickets}  vs  ${m.second.team} ${m.second.runs}/${m.second.wickets}"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle("मैच हिस्ट्री — ${matches.size} मैच")
            .setItems(labels) { _, which -> confirmDelete(which) }
            .setPositiveButton("बंद करें", null)
            .setNeutralButton("सभी हटाएँ") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("सभी मैच हटाएँ?")
                    .setMessage("यह आपके फोन में सेव सभी मैच रिकॉर्ड हटा देगा।")
                    .setNegativeButton("रद्द", null)
                    .setPositiveButton("हटाएँ") { _, _ ->
                        matches.clear(); saveMatches(); refreshTeams()
                        Toast.makeText(this, "सभी रिकॉर्ड हटा दिए गए।", Toast.LENGTH_SHORT).show()
                    }.show()
            }.show()
    }

    private fun confirmDelete(index: Int) {
        if (index !in matches.indices) return
        val m = matches[index]
        android.app.AlertDialog.Builder(this)
            .setTitle("यह मैच हटाएँ?")
            .setMessage("${m.first.team} vs ${m.second.team}")
            .setNegativeButton("रद्द", null)
            .setPositiveButton("हटाएँ") { _, _ ->
                matches.removeAt(index); saveMatches(); refreshTeams()
                Toast.makeText(this, "मैच हटा दिया गया।", Toast.LENGTH_SHORT).show()
            }.show()
    }

    private fun saveMatches() {
        val arr = JSONArray()
        matches.forEach { m ->
            arr.put(JSONObject().put("first", json(m.first)).put("second", json(m.second)))
        }
        prefs.edit().putString("matches", arr.toString()).apply()
    }
    private fun json(i: Innings) =
        JSONObject().put("team", i.team).put("runs", i.runs).put("wickets", i.wickets)

    private fun loadMatches() {
        val arr = runCatching { JSONArray(prefs.getString("matches", "[]")) }.getOrDefault(JSONArray())
        for (i in 0 until arr.length()) runCatching {
            val o = arr.getJSONObject(i)
            fun read(k: String): Innings {
                val x = o.getJSONObject(k)
                return Innings(x.getString("team"), x.getInt("runs"), x.getInt("wickets"))
            }
            matches.add(MatchRecord(read("first"), read("second")))
        }
    }
}
