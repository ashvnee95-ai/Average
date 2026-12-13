package com.average.cricket

import java.util.Locale

data class Innings(val team: String, val runs: Int, val wickets: Int)
data class MatchRecord(val first: Innings, val second: Innings)

/**
 * Parses one scorecard per image. Supports inline scores (India 185/6),
 * split team/score lines, and a simple editable format (India | 185/6).
 */
object ScoreParser {
    private val scoreToken = Regex("""(\d{1,3})\s*[/\-–]\s*(\d{1,2})""")
    private val inlineScore = Regex("""^(.+?)\s*[:|]\s*(\d{1,3})\s*[/\-–]\s*(\d{1,2})(?:\b.*)?$""")
    private val noise = Regex(
        """(?i)\b(1st|2nd|first|second|innings?|scorecard|batting|bowling|fall of wickets|extras|total|result|overs?|run rate|target)\b.*$"""
    )

    private val officialTeams = listOf(
        "Afghanistan", "Australia", "Bangladesh", "England", "Germany", "India", "Ireland", "Thailand",
        "New Zealand", "Pakistan", "South Africa", "Sri Lanka", "West Indies",
        "Zimbabwe", "Nepal", "Netherlands", "Scotland", "United Arab Emirates",
        "United States", "USA", "Oman", "Namibia", "Canada", "Kenya", "Uganda",
        "Hong Kong", "Papua New Guinea"
    )

    fun canonical(name: String): String {
        val cleaned = name
            .replace(Regex("""^\s*[^A-Za-z]+"""), "")
            .replace(Regex("""\s*\([^)]*\)?$"""), "")
            .replace(Regex("""\.{2,}$"""), "")
            .trim().replace(Regex("""\s+"""), " ")
        val compact = cleaned.lowercase(Locale.ROOT).replace(Regex("""[^a-z]"""), "")
        return when (compact) {
            "zimbabwe", "zimbabwecyber", "zimbabwe" -> "Zimbabwe"
            "thailand", "talendgad" -> "Thailand"
            "westindies" -> "West Indies"
            "newzealand" -> "New Zealand"
            "southafrica" -> "South Africa"
            "unitedarabemirates", "uae" -> "United Arab Emirates"
            "unitedstates", "usa" -> "USA"
            else -> officialTeams.firstOrNull {
                it.lowercase(Locale.ROOT).replace(Regex("""[^a-z]"""), "") == compact
            } ?: cleaned
        }
    }

    fun key(name: String): String = canonical(name).lowercase(Locale.ROOT)

    fun parse(text: String): List<MatchRecord> {
        val blocks = text.split(Regex("""(?i)---\s*NEXT SCREENSHOT\s*---"""))
        return blocks.flatMap(::parseBlock)
    }

    private fun parseBlock(block: String): List<MatchRecord> {
        val lines = block.lines().map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotBlank() }
        // Parse team+score rows first. This covers live-score screens and result lists with many cards.
        val scoreRows = mutableListOf<Innings>()
        val rowPattern = Regex("""^(.+?)\s+(\d{1,3})\s*[/\-–]\s*(\d{1,2})(?:\s*\(.*)?$""")
        for (line in lines) {
            val row = rowPattern.matchEntire(line) ?: continue
            val rawTeam = cleanTeam(row.groupValues[1])
            if (!isPlausibleTeam(rawTeam)) continue
            val runs = row.groupValues[2].toIntOrNull() ?: continue
            val wickets = row.groupValues[3].toIntOrNull() ?: continue
            if (runs in 0..999 && wickets in 0..10) scoreRows.add(Innings(canonical(rawTeam), runs, wickets))
        }
        if (scoreRows.size >= 2 && scoreRows.size % 2 == 0) {
            val rowMatches = scoreRows.chunked(2).map { MatchRecord(it[0], it[1]) }
            if (rowMatches.isNotEmpty()) return rowMatches.distinctBy { matchKey(it) }
        }

        val pairedMatches = mutableListOf<MatchRecord>()
        for (i in lines.indices) {
            val scores = scoreToken.findAll(lines[i]).toList()
            if (scores.size < 2) continue
            val prefix = cleanTeam(lines[i].substring(0, scores[0].range.first))
            val suffix = cleanTeam(lines[i].substring(scores[1].range.last + 1))
            val firstTeam = prefix.takeIf { isPlausibleTeam(it) }
            val secondTeam = suffix.takeIf { isPlausibleTeam(it) }
            val nearbyBefore = (i - 1 downTo 0).mapNotNull { j ->
                if (lines[j].any { it.isDigit() }) null else cleanTeam(lines[j]).takeIf { isPlausibleTeam(it) }
            }.distinctBy { key(it) }
            val nearbyAfter = (i + 1 until lines.size).mapNotNull { j ->
                if (lines[j].any { it.isDigit() }) null else cleanTeam(lines[j]).takeIf { isPlausibleTeam(it) }
            }.distinctBy { key(it) }
            val orderedCandidates = mutableListOf<String>()
            if (firstTeam != null) {
                orderedCandidates.add(firstTeam)
                val other = secondTeam ?: nearbyAfter.firstOrNull { key(it) != key(firstTeam) }
                if (other != null) orderedCandidates.add(other)
            } else if (secondTeam != null) {
                val other = nearbyBefore.firstOrNull { key(it) != key(secondTeam) }
                if (other != null) orderedCandidates.add(other)
                orderedCandidates.add(secondTeam)
            } else {
                val closestBefore = nearbyBefore.take(2).asReversed()
                val source = if (closestBefore.size == 2) closestBefore else nearbyAfter.take(2)
                orderedCandidates.addAll(source)
            }
            if (orderedCandidates.size >= 2) {
                pairedMatches.add(MatchRecord(
                    Innings(canonical(orderedCandidates[0]), scores[0].groupValues[1].toInt(), scores[0].groupValues[2].toInt()),
                    Innings(canonical(orderedCandidates[1]), scores[1].groupValues[1].toInt(), scores[1].groupValues[2].toInt())
                ))
            }
        }
        if (pairedMatches.isNotEmpty()) return pairedMatches.distinctBy { matchKey(it) }
        return listOfNotNull(parseSingleBlock(block))
    }

    private fun matchKey(m: MatchRecord): String {
        val entries = listOf(m.first, m.second).sortedBy { key(it.team) }
        return entries.joinToString("|") { key(it.team) + ":" + it.runs + "/" + it.wickets }
    }

    private fun parseSingleBlock(block: String): MatchRecord? {
        val lines = block.lines().map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotBlank() }
        val found = linkedMapOf<String, Innings>()
        for (line in lines) {
            val match = inlineScore.matchEntire(line) ?: continue
            add(found, match.groupValues[1], match.groupValues[2], match.groupValues[3])
        }
        for (line in lines) {
            val score = scoreToken.find(line) ?: continue
            val prefix = line.substring(0, score.range.first).trim()
            if (prefix.isNotEmpty()) add(found, prefix, score.groupValues[1], score.groupValues[2])
        }
        for (i in lines.indices) {
            val score = scoreToken.find(lines[i]) ?: continue
            if (score.range.first != 0) continue
            for (distance in 1..3) {
                val j = i - distance
                if (j >= 0) {
                    val raw = lines[j]
                    if (raw.any { it.isDigit() }) continue
                    val candidate = cleanTeam(raw)
                    if (isPlausibleTeam(candidate)) {
                        add(found, candidate, score.groupValues[1], score.groupValues[2])
                        break
                    }
                }
            }
        }
        if (found.size != 2) return null
        val values = found.values.toList()
        return MatchRecord(values[0], values[1])
    }

    private fun add(
        found: MutableMap<String, Innings>,
        rawTeam: String,
        runsText: String,
        wicketsText: String
    ) {
        val team = cleanTeam(rawTeam)
        if (!isPlausibleTeam(team)) return
        val runs = runsText.toIntOrNull() ?: return
        val wickets = wicketsText.toIntOrNull() ?: return
        if (runs !in 0..999 || wickets !in 0..10) return
        found.putIfAbsent(key(team), Innings(canonical(team), runs, wickets))
    }

    private fun cleanTeam(raw: String): String {
        return raw.replace(noise, "")
            .replace(Regex("""(?i)\b(\d+\.?\d*\s*ov(?:ers?)?)\b.*$"""), "")
            .replace(Regex("""\s*\([^)]*$"""), "")
            .replace(Regex("""[^A-Za-zÀ-ÿ .’'()_-]"""), " ")
            .trim().replace(Regex("""\s+"""), " ")
            .trim('.', ':', '|', '-', '_')
    }

    private fun isPlausibleTeam(team: String): Boolean {
        val normalized = canonical(team)
        // The game uses international teams; reject OCR fragments and betting/app UI labels.
        return officialTeams.any { key(it) == key(normalized) } ||
            key(normalized) == "usa"
    }}
