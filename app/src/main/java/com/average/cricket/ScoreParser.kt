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

    fun canonical(name: String): String =
        name.replace(Regex("""\s*\([^)]*\)"""), "")
            .trim().replace(Regex("""\s+"""), " ")

    fun key(name: String): String = canonical(name).lowercase(Locale.ROOT)

    fun parse(text: String): List<MatchRecord> {
        val blocks = text.split(Regex("""(?i)---\s*NEXT SCREENSHOT\s*---"""))
        return blocks.mapNotNull(::parseBlock)
    }

    private fun parseBlock(block: String): MatchRecord? {
        val lines = block.lines().map { it.trim().replace(Regex("""\s+"""), " ") }
            .filter { it.isNotBlank() }
        val found = linkedMapOf<String, Innings>()

        // Explicit editable form: Team | 185/6 (or Team: 185/6).
        for (line in lines) {
            val match = inlineScore.matchEntire(line) ?: continue
            add(found, match.groupValues[1], match.groupValues[2], match.groupValues[3])
        }

        // Common OCR form: team name and score on the same line, possibly with
        // an innings/overs suffix after the score.
        for (line in lines) {
            val score = scoreToken.find(line) ?: continue
            val prefix = line.substring(0, score.range.first).trim()
            if (prefix.isNotEmpty()) add(found, prefix, score.groupValues[1], score.groupValues[2])
        }

        // Score and team name may be on adjacent lines. Search nearby in both
        // directions, ignoring generic scorecard headings.
        for (i in lines.indices) {
            val score = scoreToken.find(lines[i]) ?: continue
            if (score.range.first != 0) {
                // Inline scores were handled above.
                continue
            }
            var attached = false
            // Prefer the closest preceding team label, skipping headings such as
            // "1st Innings"; then fall forward if the score appears first.
            for (distance in 1..3) {
                val j = i - distance
                if (j >= 0) {
                    val candidate = cleanTeam(lines[j])
                    if (isPlausibleTeam(candidate)) {
                        add(found, candidate, score.groupValues[1], score.groupValues[2])
                        attached = true
                        break
                    }
                }
            }
            if (!attached) {
                for (distance in 1..3) {
                    val j = i + distance
                    if (j < lines.size) {
                        val candidate = cleanTeam(lines[j])
                        if (isPlausibleTeam(candidate)) {
                            add(found, candidate, score.groupValues[1], score.groupValues[2])
                            break
                        }
                    }
                }
            }
        }

        // Do not silently pick arbitrary entries if OCR found more than two
        // distinct teams. The user can edit the OCR text to the clear format.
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
            .replace(Regex("""[^A-Za-zÀ-ÿ .’'()_-]"""), " ")
            .trim().replace(Regex("""\s+"""), " ")
            .trim('.', ':', '|', '-', '_')
    }

    private fun isPlausibleTeam(team: String): Boolean {
        if (team.length !in 2..35) return false
        val letters = team.count { it.isLetter() }
        if (letters < 2) return false
        val blocked = setOf("total", "extras", "innings", "score", "overs", "result", "target")
        return key(team) !in blocked
    }
}
