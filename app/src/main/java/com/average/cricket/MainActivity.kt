package com.average.cricket

import android.os.Bundle
import android.os.Build
import android.Manifest
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.net.Uri
import android.graphics.Bitmap
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.core.content.ContextCompat
import android.content.ContentUris
import android.provider.MediaStore.Images
import androidx.appcompat.app.AppCompatActivity
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private val prefs by lazy { getSharedPreferences("average_store", MODE_PRIVATE) }
    private val matches = mutableListOf<MatchRecord>()
    private lateinit var teamOne: Spinner
    private lateinit var teamTwo: Spinner
    private lateinit var report: TextView
    private val recognizer by lazy { TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS) }

    private val galleryPicker = registerForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isNullOrEmpty()) {
            Toast.makeText(this, "No screenshots selected. You can select multiple images in Gallery.", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "${uris.size} screenshot(s) selected.", Toast.LENGTH_SHORT).show()
            processScreenshots(uris)
        }
    }

    private fun openGallery() {
        galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }

    private fun processScreenshots(uris: List<Uri>) {
        val progress = android.app.ProgressDialog(this).apply {
            setMessage("Reading screenshot 1 of ${uris.size}...")
            setCancelable(false)
            setProgressStyle(android.app.ProgressDialog.STYLE_SPINNER)
            show()
        }
        val results = MutableList(uris.size) { "" }
        var index = 0
        // Read sequentially to avoid memory pressure from 50 simultaneous OCR jobs.
        fun readNext() {
            if (index >= uris.size) {
                if (!isFinishing && !isDestroyed) {
                    progress.dismiss()
                    review(results.joinToString("\n\n--- NEXT SCREENSHOT ---\n\n"))
                } else progress.dismiss()
                return
            }
            val current = index
            progress.setMessage("Reading screenshot ${current + 1} of ${uris.size}...")
            try {
                recognizer.process(InputImage.fromFilePath(this, uris[current]))
                    .addOnSuccessListener { results[current] = it.text }
                    .addOnFailureListener { error ->
                        results[current] = "OCR_ERROR_SCREENSHOT_${current + 1}: ${error.localizedMessage ?: "Could not recognize text"}"
                    }
                    .addOnCompleteListener {
                        index = current + 1
                        readNext()
                    }
            } catch (error: Exception) {
                results[current] = "OCR_ERROR_SCREENSHOT_${current + 1}: ${error.localizedMessage ?: "Could not open image"}"
                index = current + 1
                readNext()
            }
        }
        readNext()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        loadMatches()
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(20, 20, 20, 24)
            setBackgroundColor(0xFFF1F6FF.toInt())
        }
        root.addView(TextView(this).apply {
            text = "Average"; textSize = 28f; setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER_VERTICAL; setPadding(20, 18, 20, 18)
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            setBackgroundColor(0xFF092B63.toInt())
        })
        root.addView(Button(this).apply {
            text = "Select Multiple Screenshots (up to 50)"
            setTextColor(0xFFFFFFFF.toInt())
            backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF123C78.toInt())
            setOnClickListener { openGallery() }
        })
        root.addView(TextView(this).apply {
            text = "In Gallery, tap the selection circles on multiple screenshots, then tap Add/Done. All selected images will be read one by one."
            textSize = 13f
            setTextColor(0xFF526B87.toInt())
            setPadding(4, 6, 4, 12)
        })
        root.addView(TextView(this).apply { text = "Team 1"; textSize = 16f; setTextColor(0xFF102B55.toInt()); setPadding(0, 16, 0, 4) })
        teamOne = Spinner(this); root.addView(teamOne)
        root.addView(TextView(this).apply {
            text = "VS"; textSize = 22f; setTextColor(0xFF174A91.toInt()); gravity = Gravity.CENTER; setPadding(0, 8, 0, 8)
        })
        root.addView(TextView(this).apply { text = "Team 2"; textSize = 16f; setTextColor(0xFF102B55.toInt()) })
        teamTwo = Spinner(this); root.addView(teamTwo)
        root.addView(Button(this).apply {
            text = "Calculate Averages"; setTextColor(0xFFFFFFFF.toInt()); backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF219653.toInt()); setOnClickListener { calculate() }
        })
        root.addView(Button(this).apply {
            text = "Match History / Manage Records"
            setTextColor(0xFFFFFFFF.toInt())
            backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF174A91.toInt())
            setOnClickListener { showHistory() }
        })
        report = TextView(this).apply {
            textSize = 17f; setTextColor(0xFF102B55.toInt()); setPadding(12, 20, 12, 8)
        }
        root.addView(report)
        setContentView(ScrollView(this).apply { addView(root) })
        refreshTeams()
    }

    private fun review(ocr: String) {
        val screenshotBlocks = ocr.split("\n\n--- NEXT SCREENSHOT ---\n\n")
        val parsedPerScreenshot = screenshotBlocks.map { ScoreParser.parse(it) }
        val autoParsed = parsedPerScreenshot.flatten()
        val unreadableBlocks = screenshotBlocks.mapIndexedNotNull { index, raw ->
            if (parsedPerScreenshot[index].isEmpty()) "UNREADABLE SCREENSHOT ${index + 1}:\n$raw" else null
        }

        fun saveRecords(records: List<MatchRecord>, corrected: Boolean) {
            if (records.isEmpty()) {
                Toast.makeText(this, "No complete match could be read. Open Review Unreadable to correct the text.", Toast.LENGTH_LONG).show()
                return
            }
            var added = 0
            var duplicates = 0
            records.forEach { parsedMatch ->
                if (matches.none { sameMatch(it, parsedMatch) }) {
                    matches.add(parsedMatch)
                    added++
                } else duplicates++
            }
            saveMatches()
            refreshTeams()
            Toast.makeText(
                this,
                "Saved: $added | Already saved: $duplicates" +
                    if (corrected) " | Corrections included" else "",
                Toast.LENGTH_LONG
            ).show()
        }

        val summary = "Selected screenshots: ${screenshotBlocks.size}\n" +
            "Automatically read: ${screenshotBlocks.size - unreadableBlocks.size}\n" +
            "Matches found: ${autoParsed.size}\n" +
            "Need correction: ${unreadableBlocks.size}\n\n" +
            "Tap Save All to store every match that was read successfully. Unreadable screenshots can be reviewed separately."
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Screenshot Reading Complete")
            .setMessage(summary)
            .setPositiveButton("Save All Read Matches") { _, _ -> saveRecords(autoParsed, false) }
            .setNegativeButton("Close", null)

        if (unreadableBlocks.isNotEmpty()) {
            dialog.setNeutralButton("Review Unreadable") { _, _ ->
                val input = EditText(this).apply {
                    setText(unreadableBlocks.joinToString("\n\n--- NEXT SCREENSHOT ---\n\n"))
                    minLines = 6
                    maxLines = 12
                    gravity = Gravity.TOP
                    textSize = 14f
                    setPadding(16, 12, 16, 12)
                    hint = "Correct team names and scores for screenshots that could not be read."
                }
                val scroll = ScrollView(this).apply {
                    addView(input)
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        (resources.displayMetrics.heightPixels * 0.55f).toInt()
                    )
                }
                android.app.AlertDialog.Builder(this)
                    .setTitle("Review Unreadable Screenshots")
                    .setView(scroll)
                    .setMessage("Only unreadable screenshots are shown here. Successfully read matches are already preserved.")
                    .setPositiveButton("Save Corrections") { _, _ ->
                        val corrected = ScoreParser.parse(input.text.toString())
                        saveRecords(autoParsed + corrected, true)
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        }
        dialog.show()
    }

    private fun sameMatch(a: MatchRecord, b: MatchRecord): Boolean {
        val aMap = listOf(a.first, a.second).associateBy { ScoreParser.key(it.team) }
        val bMap = listOf(b.first, b.second).associateBy { ScoreParser.key(it.team) }
        if (aMap.keys != bMap.keys) return false
        return aMap.all { (team, innings) ->
            val other = bMap[team] ?: return@all false
            innings.runs == other.runs && innings.wickets == other.wickets
        }
    }

    private fun refreshTeams() {
        val oldOne = teamOne.selectedItem?.toString()
        val oldTwo = teamTwo.selectedItem?.toString()
        val teams = matches.flatMap { listOf(it.first.team, it.second.team) }
            .distinctBy { ScoreParser.key(it) }.sorted()
        val values = if (teams.isEmpty()) listOf("Add screenshots first") else teams
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, values)
            .also { it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item) }
        teamOne.adapter = adapter; teamTwo.adapter = adapter
        oldOne?.let { v -> values.indexOfFirst { ScoreParser.key(it) == ScoreParser.key(v) }.takeIf { it >= 0 }?.let { teamOne.setSelection(it) } }
        oldTwo?.let { v -> values.indexOfFirst { ScoreParser.key(it) == ScoreParser.key(v) }.takeIf { it >= 0 }?.let { teamTwo.setSelection(it) } }
        if (values.size > 1 && teamTwo.selectedItemPosition == teamOne.selectedItemPosition) teamTwo.setSelection(1)
        report.text = "Saved matches: ${matches.size}\nSelect two teams to view their head-to-head averages."
    }

    private fun calculate() {
        val a = teamOne.selectedItem?.toString() ?: return
        val b = teamTwo.selectedItem?.toString() ?: return
        if (matches.isEmpty() || ScoreParser.key(a) == ScoreParser.key(b) || a == "Add screenshots first") {
            report.text = "Select two different teams and add match screenshots."; return
        }
        val head = matches.filter {
            setOf(ScoreParser.key(it.first.team), ScoreParser.key(it.second.team)) == setOf(ScoreParser.key(a), ScoreParser.key(b))
        }
        if (head.isEmpty()) { report.text = "Head-to-head matches between $a and $b are not available."; return }
        fun average(team: String, field: (Innings) -> Int): Double {
            val scores = head.mapNotNull { m ->
                listOf(m.first, m.second).firstOrNull { ScoreParser.key(it.team) == ScoreParser.key(team) }?.let(field)
            }
            return if (scores.isEmpty()) 0.0 else scores.average()
        }
        report.text = "$a vs $b\nHead-to-head matches: ${head.size}\n\n$a\nAverage Runs: ${"%.2f".format(Locale.ROOT, average(a) { it.runs })}\nAverage Wickets: ${"%.2f".format(Locale.ROOT, average(a) { it.wickets })}\n\n$b\nAverage Runs: ${"%.2f".format(Locale.ROOT, average(b) { it.runs })}\nAverage Wickets: ${"%.2f".format(Locale.ROOT, average(b) { it.wickets })}"
    }

    private fun showHistory() {
        if (matches.isEmpty()) {
            Toast.makeText(this, "No matches have been saved yet.", Toast.LENGTH_SHORT).show(); return
        }
        val labels = matches.mapIndexed { i, m ->
            "${i + 1}. ${m.first.team} ${m.first.runs}/${m.first.wickets}  vs  ${m.second.team} ${m.second.runs}/${m.second.wickets}"
        }.toTypedArray()
        android.app.AlertDialog.Builder(this)
            .setTitle("Match History — ${matches.size} matches")
            .setItems(labels) { _, which -> showMatchDetails(which) }
            .setPositiveButton("Close", null)
            .setNeutralButton("Delete All") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Delete All Matches?")
                    .setMessage("This will permanently delete all saved match records from this phone.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        matches.clear(); saveMatches(); refreshTeams()
                        Toast.makeText(this, "All records deleted.", Toast.LENGTH_SHORT).show()
                    }.show()
            }.show()
    }

    private fun showMatchDetails(index: Int) {
        if (index !in matches.indices) return
        val m = matches[index]
        android.app.AlertDialog.Builder(this)
            .setTitle("Match Details")
            .setMessage(
                "${m.first.team}: ${m.first.runs}/${m.first.wickets}\n" +
                "${m.second.team}: ${m.second.runs}/${m.second.wickets}"
            )
            .setNegativeButton("Close", null)
            .setPositiveButton("Delete Match") { _, _ ->
                android.app.AlertDialog.Builder(this)
                    .setTitle("Delete This Match?")
                    .setMessage("This match record will be removed from this phone.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete") { _, _ ->
                        if (index in matches.indices) {
                            matches.removeAt(index)
                            saveMatches()
                            refreshTeams()
                            Toast.makeText(this, "Match deleted.", Toast.LENGTH_SHORT).show()
                        }
                    }.show()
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
            val first = read("first")
            val second = read("second")
            if (ScoreParser.isValidTeam(first.team) && ScoreParser.isValidTeam(second.team)) {
                val normalized = MatchRecord(
                    first.copy(team = ScoreParser.canonical(first.team)),
                    second.copy(team = ScoreParser.canonical(second.team))
                )
                if (matches.none { sameMatch(it, normalized) }) matches.add(normalized)
            }
        }
    }
}
