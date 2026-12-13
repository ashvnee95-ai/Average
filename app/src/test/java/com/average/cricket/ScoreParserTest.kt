package com.average.cricket

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ScoreParserTest {
    @Test
    fun parsesInlineTeamScores() {
        val result = ScoreParser.parse(
            "India 182/5 (20 Overs)\nAustralia 176/8 (20 Overs)"
        )
        assertEquals(1, result.size)
        assertEquals("India", result[0].first.team)
        assertEquals(182, result[0].first.runs)
        assertEquals(5, result[0].first.wickets)
        assertEquals("Australia", result[0].second.team)
        assertEquals(176, result[0].second.runs)
        assertEquals(8, result[0].second.wickets)
    }

    @Test
    fun parsesTeamAndScoreOnSeparateLines() {
        val result = ScoreParser.parse(
            "India\n1st Innings\n182/5 (20 Overs)\nAustralia\n2nd Innings\n176/8 (20 Overs)"
        )
        assertEquals(1, result.size)
        assertEquals("India", result[0].first.team)
        assertEquals("Australia", result[0].second.team)
    }

    @Test
    fun acceptsEditablePipeFormat() {
        val result = ScoreParser.parse("India | 182/5\nAustralia | 176/8")
        assertEquals(1, result.size)
        assertEquals(182, result[0].first.runs)
        assertEquals(176, result[0].second.runs)
    }

    @Test
    fun canonicalizesParentheticalTeamVariants() {
        assertEquals("West Indies", ScoreParser.canonical("West Indies (cyber)"))
        assertEquals(ScoreParser.key("West Indies"), ScoreParser.key("West Indies (cyber)"))
    }

    @Test
    fun parsesHyphenSeparatedScoresAndNoisyHeadings() {
        val result = ScoreParser.parse(
            "MATCH SUMMARY\\nIndia 182-5 (20.0 Overs)\\nAustralia 176-8 (20.0 Overs)\\nResult: India won"
        )
        assertEquals(1, result.size)
        assertEquals("India", result[0].first.team)
        assertEquals(182, result[0].first.runs)
        assertEquals(176, result[0].second.runs)
    }

    @Test
    fun parsesMultipleScreenshotBlocksIndependently() {
        val result = ScoreParser.parse(
            "India 182/5\\nAustralia 176/8\\n--- NEXT SCREENSHOT ---\\nEngland 155/6\\nPakistan 150/9"
        )
        assertEquals(2, result.size)
        assertEquals("India", result[0].first.team)
        assertEquals("England", result[1].first.team)
    }

    @Test
    fun rejectsIncompleteOrAmbiguousScorecards() {
        assertTrue(ScoreParser.parse("India 182/5").isEmpty())
        assertTrue(ScoreParser.parse("India 182/5\nAustralia 176/8\nEngland 150/4").isEmpty())
    }
}
