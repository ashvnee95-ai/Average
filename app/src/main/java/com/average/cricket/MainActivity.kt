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

    private val permissionRequest = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasGalleryPermission()) showGallery() else Toast.makeText(this, "Gallery access is required to choose screenshots.", Toast.LENGTH_LONG).show()
    }

    private fun requiredGalleryPermissions(): Array<String> = when {
        Build.VERSION.SDK_INT >= 34 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED)
        Build.VERSION.SDK_INT >= 33 -> arrayOf(Manifest.permission.READ_MEDIA_IMAGES)
        else -> arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }

    private fun hasGalleryPermission(): Boolean = when {
        Build.VERSION.SDK_INT >= 34 -> ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED) == PackageManager.PERMISSION_GRANTED
        Build.VERSION.SDK_INT >= 33 -> ContextCompat.checkSelfPermission(this, Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
        else -> ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED
    }

    private fun openGallery() {
        if (hasGalleryPermission()) showGallery() else permissionRequest.launch(requiredGalleryPermissions())
    }

    private fun showGallery() {
        val imageUris = mutableListOf<Uri>()
        val projection = arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.DATE_ADDED)
        contentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, projection, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC")?.use { cursor ->
            val idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) {
                imageUris.add(ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, cursor.getLong(idColumn)))
            }
        }
        if (imageUris.isEmpty()) {
            Toast.makeText(this, "No images found in the accessible gallery.", Toast.LENGTH_SHORT).show()
            return
        }

        val selected = linkedSetOf<Uri>()
        val grid = GridView(this).apply {
            numColumns = 3
            verticalSpacing = 8
            horizontalSpacing = 8
            stretchMode = GridView.STRETCH_COLUMN_WIDTH
            setPadding(12, 12, 12, 12)
            adapter = GalleryAdapter(imageUris, selected)
            setOnItemClickListener { _, _, position, _ ->
                val uri = imageUris[position]
                if (!selected.add(uri)) selected.remove(uri)
                (adapter as GalleryAdapter).notifyDataSetChanged()
            }
        }
        val count = TextView(this).apply {
            text = "Selected: 0"
            textSize = 16f
            setTextColor(0xFF102B55.toInt())
            setPadding(16, 10, 16, 10)
        }
        grid.setOnItemClickListener { _, _, position, _ ->
            val uri = imageUris[position]
            if (!selected.add(uri)) selected.remove(uri)
            count.text = "Selected: ${selected.size}"
            (grid.adapter as GalleryAdapter).notifyDataSetChanged()
        }
        val selectAll = Button(this).apply { text = "Select All" }
        selectAll.setOnClickListener {
            if (selected.size == imageUris.size) {
                selected.clear()
                selectAll.text = "Select All"
            } else {
                selected.addAll(imageUris)
                selectAll.text = "Deselect All"
            }
            count.text = "Selected: ${selected.size}"
            (grid.adapter as GalleryAdapter).notifyDataSetChanged()
        }
        val choose = Button(this).apply { text = "Process Selected Screenshots"; isEnabled = false }
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(count)
            addView(selectAll)
            addView(grid, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(choose)
        }
        val dialog = android.app.AlertDialog.Builder(this)
            .setTitle("Choose Match Screenshots")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .create()
        choose.setOnClickListener {
            if (selected.isEmpty()) {
                Toast.makeText(this, "Select at least one screenshot.", Toast.LENGTH_SHORT).show()
            } else {
                val chosen = selected.toList()
                dialog.dismiss()
                processScreenshots(chosen)
            }
        }
        grid.setOnItemClickListener { _, _, position, _ ->
            val uri = imageUris[position]
            if (!selected.add(uri)) selected.remove(uri)
            count.text = "Selected: ${selected.size}"
            choose.isEnabled = selected.isNotEmpty()
            selectAll.text = if (selected.size == imageUris.size) "Deselect All" else "Select All"
            (grid.adapter as GalleryAdapter).notifyDataSetChanged()
        }
        dialog.show()
        dialog.window?.setLayout((resources.displayMetrics.widthPixels * 0.96).toInt(), (resources.displayMetrics.heightPixels * 0.88).toInt())
    }

    private inner class GalleryAdapter(
        private val items: List<Uri>,
        private val selected: Set<Uri>
    ) : android.widget.BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(position: Int) = items[position]
        override fun getItemId(position: Int) = position.toLong()
        override fun getView(position: Int, convertView: View?, parent: android.view.ViewGroup): View {
            val frame = (convertView as? FrameLayout) ?: FrameLayout(this@MainActivity).apply {
                layoutParams = AbsListView.LayoutParams(120, 120)
            }
            frame.removeAllViews()
            val image = ImageView(this@MainActivity).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                layoutParams = FrameLayout.LayoutParams(-1, 220)
                try {
                    val bitmap: Bitmap = if (Build.VERSION.SDK_INT >= 29) contentResolver.loadThumbnail(items[position], android.util.Size(240, 240), null)
                    else MediaStore.Images.Thumbnails.getThumbnail(contentResolver, ContentUris.parseId(items[position]), MediaStore.Images.Thumbnails.MINI_KIND, null)
                    setImageBitmap(bitmap)
                } catch (_: Exception) {
                    setImageResource(android.R.drawable.ic_menu_gallery)
                }
            }
            val check = CheckBox(this@MainActivity).apply {
                isClickable = false
                isChecked = items[position] in selected
                buttonTintList = android.content.res.ColorStateList.valueOf(0xFF219653.toInt())
                layoutParams = FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END)
                setBackgroundColor(0xCCFFFFFF.toInt())
            }
            frame.addView(image)
            frame.addView(check)
            return frame
        }
    }

    private fun processScreenshots(uris: List<Uri>) {
        val results = arrayOfNulls<String>(uris.size)
        var remaining = uris.size
        uris.forEachIndexed { index, uri ->
            try {
                recognizer.process(InputImage.fromFilePath(this, uri))
                    .addOnSuccessListener { results[index] = it.text }
                    .addOnFailureListener { results[index] = "OCR error: " + (it.localizedMessage ?: "Unknown error") }
                    .addOnCompleteListener {
                        remaining--
                        if (remaining == 0) runOnUiThread {
                            review(results.filterNotNull().joinToString("\n\n--- NEXT SCREENSHOT ---\n\n"))
                        }
                    }
            } catch (e: Exception) {
                results[index] = "Could not read image: " + (e.localizedMessage ?: "")
                remaining--
                if (remaining == 0) review(results.filterNotNull().joinToString("\n\n--- NEXT SCREENSHOT ---\n\n"))
            }
        }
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
            text = "Add Match Screenshots"
            setTextColor(0xFFFFFFFF.toInt())
            backgroundTintList = android.content.res.ColorStateList.valueOf(0xFF123C78.toInt())
            setOnClickListener { openGallery() }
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
        val input = EditText(this).apply {
            setText(ocr); minLines = 10; gravity = Gravity.TOP
            hint = "Review team names and scores. Edit if needed."
        }
        android.app.AlertDialog.Builder(this)
            .setTitle("Review Scorecard Text")
            .setMessage("OCR text from each screenshot is separated below. Please review and correct any mistakes. You can use one score per line, for example: India | 182/5")
            .setView(input)
            .setPositiveButton("Save Records") { _, _ ->
                val parsed = ScoreParser.parse(input.text.toString())
                if (parsed.isEmpty()) {
                    Toast.makeText(this, "Could not identify exactly two teams and their scores. Example: India 182/5, Australia 176/8 or India | 182/5", Toast.LENGTH_LONG).show()
                } else {
                    var added = 0
                    parsed.forEach { p ->
                        if (matches.none { sameMatch(it, p) }) { matches.add(p); added++ }
                    }
                    saveMatches(); refreshTeams()
                    Toast.makeText(this, "Added matches: $added | Duplicates skipped: ${parsed.size - added}", Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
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
            matches.add(MatchRecord(read("first"), read("second")))
        }
    }
}
