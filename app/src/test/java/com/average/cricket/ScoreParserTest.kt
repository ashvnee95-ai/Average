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
            "MATCH SUMMARY\nIndia 182-5 (20.0 Overs)\nAustralia 176-8 (20.0 Overs)\nResult: India won"
        )
        assertEquals(1, result.size)
        assertEquals("India", result[0].first.team)
        assertEquals(182, result[0].first.runs)
        assertEquals(176, result[0].second.runs)
    }

    @Test
    fun parsesMultipleScreenshotBlocksIndependently() {
        val result = ScoreParser.parse(
            "India 182/5\nAustralia 176/8\n--- NEXT SCREENSHOT ---\nEngland 155/6\nPakistan 150/9"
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

    @Test
    fun parsesCricket24PairedScoresWithTeamLabelsAbove() {
        val result = ScoreParser.parse(
            "12.12.2026 (02:35 pm)\nEngland (cyber)\nPakistan (cyber)\n154/7-175/3\nT20 N°10"
        )
        assertEquals(1, result.size)
        assertEquals("England", result[0].first.team)
        assertEquals(154, result[0].first.runs)
        assertEquals(7, result[0].first.wickets)
        assertEquals("Pakistan", result[0].second.team)
        assertEquals(175, result[0].second.runs)
        assertEquals(3, result[0].second.wickets)
    }

    @Test
    fun parsesMultipleCricket24ScoreBlocks() {
        val result = ScoreParser.parse(
            "England (cyber)\nPakistan (cyber)\n154/7-175/3\n--- NEXT SCREENSHOT ---\n" +
            "Germany (cyber)\nZimbabwe (cyber)\n164/5-131/9\n--- NEXT SCREENSHOT ---\n" +
            "West Indies (cyber)\nIreland (cyber)\n146/8-99/9"
        )
        assertEquals(3, result.size)
        assertEquals("England", result[0].first.team)
        assertEquals(154, result[0].first.runs)
        assertEquals("Pakistan", result[0].second.team)
        assertEquals(175, result[0].second.runs)
        assertEquals("Germany", result[1].first.team)
        assertEquals(164, result[1].first.runs)
        assertEquals("Zimbabwe", result[1].second.team)
        assertEquals(131, result[1].second.runs)
        assertEquals("West Indies", result[2].first.team)
        assertEquals(146, result[2].first.runs)
        assertEquals("Ireland", result[2].second.team)
        assertEquals(99, result[2].second.runs)
    }

    @Test
    fun ignoresCricket24MetadataWhenFindingTeamLabels() {
        val result = ScoreParser.parse(
            "England (cyber)\nPakistan (cyber)\nCyber League\n154/7 - 175/3"
        )
        assertEquals(1, result.size)
        assertEquals("England", result[0].first.team)
        assertEquals("Pakistan", result[0].second.team)
    }

    @Test
    fun parsesSeveralMatchesFromOneCricket24Screenshot() {
        val ocr = """
            11:58
            Cricket 24. Cyber League, T20 N°10
            12.12.2026 (02:35 pm)
            England (cyber)
            Pakistan (cyber)
            154/7-175/3
            T20 N°10
            Cricket 24. Cyber League
            Cricket 24. Cyber League, T20 N9
            12.12.2026 (01:35 pm)
            Germany (cyber)
            Zimbabwe (cyber)
            164/5 -131/9
            T20 N°9
            Cricket 24. Cyber League, T20 N°8
            Results for 24 hours
            12.12.2026 (12:35 pm)
            West Indies (cyber)
            Ireland (cyber)
            146/8 - 99/9
            T20 N°8
            Cricket 24. Cyber League, T20 N°7
            12.12.2026 (11:35 am)
            England (cyber)
            Pakistan (cyber)
            153/6 - 155/4
            T20 N°7
        """.trimIndent()
        val result = ScoreParser.parse(ocr)
        assertEquals(4, result.size)
        assertEquals("England", result[0].first.team)
        assertEquals(154, result[0].first.runs)
        assertEquals("Pakistan", result[0].second.team)
        assertEquals(175, result[0].second.runs)
        assertEquals("Germany", result[1].first.team)
        assertEquals(164, result[1].first.runs)
        assertEquals("Zimbabwe", result[1].second.team)
        assertEquals(131, result[1].second.runs)
        assertEquals("West Indies", result[2].first.team)
        assertEquals(146, result[2].first.runs)
        assertEquals("Ireland", result[2].second.team)
        assertEquals(99, result[2].second.runs)
        assertEquals(153, result[3].first.runs)
        assertEquals(155, result[3].second.runs)
    }
    @Test
    fun parsesBetDetailsScreenshotWithTruncatedCyberTeamLabels() {
        val ocr = """
            03.10.2026 (04:57 pm)
            Single No 88217238091
            Odds 2.23
            Stake 100
            Winnings 223
            Status Paid out
            Cricket. Cricket 24. Cyber League
            03.10.2026 (03:35 pm)
            Zimb abwe (c...
            West Indies (...
            141/7 - 144/8
            Team 2 Total Wickets Lost Over 6.5
            Status Win
            Additional information
            T20 No 11
        """.trimIndent()
        val result = ScoreParser.parse(ocr)
        assertEquals(1, result.size)
        assertEquals("Zimbabwe", result[0].first.team)
        assertEquals(141, result[0].first.runs)
        assertEquals(7, result[0].first.wickets)
        assertEquals("West Indies", result[0].second.team)
        assertEquals(144, result[0].second.runs)
        assertEquals(8, result[0].second.wickets)
    }

    @Test
    fun parsesLiveCricket24ScoreboardScreenshot() {
        val ocr = """
            Cricket. Cricket 24. Cyber League. T20 N°14
            LIVE 2nd innings
            Afghanistan (cyber) 146/5
            West Indies (cyber) 101/9(15.0 ov)
            2nd innings
            All markets Popular Total
        """.trimIndent()
        val result = ScoreParser.parse(ocr)
        assertEquals(1, result.size)
        assertEquals("Afghanistan", result[0].first.team)
        assertEquals(146, result[0].first.runs)
        assertEquals(5, result[0].first.wickets)
        assertEquals("West Indies", result[0].second.team)
        assertEquals(101, result[0].second.runs)
        assertEquals(9, result[0].second.wickets)
    }

    @Test
    fun rejectsOcrFragmentsAndBetSlipLabelsAsTeams() {
        assertEquals("Ireland", ScoreParser.canonical(" ) Ireland"))
        assertEquals("Ireland", ScoreParser.canonical("Ireland (cyber)"))
        assertEquals("Zimbabwe", ScoreParser.canonical("Zimb abwe (c..."))
        assertTrue(ScoreParser.parse("Afgha 146/5\\nBet slip 101/9").isEmpty())
        assertTrue(ScoreParser.parse("O Ireland 146/5\\nKB S 101/9").isEmpty())
    }

    @Test
    fun parsesCricket24ResultsListWithManyInlineTeamScores() {
        val ocr = """
            Cricket 24. Cyber League, T20 N°11
            Germany (cyber) 132/8
            Afghanistan (cyber) 134/7
            18.10.2026 (03:35 pm)
            132/8 - 1134/7
            T20 N°11
            Cricket 24. Cyber League, T20 N°10
            England (cyber) 154/8
            Pakistan (cyber) 175/4
            18.10.2026 (02:35 pm)
            154/8 - 175/4
            T20 N°10
            Cricket 24. Cyber League, T20 N°9
            Thailand (cyber) 133/4
            West Indies (cyber) 137/4
            18.10.2026 (01:35 pm)
            133/4 - 137/4
            T20 N°9
            Cricket 24. Cyber League, T20 N°8
            Zimbabwe (cyber) 123/8
            Afghanistan (cyber) 159/7
            18.10.2026 (12:35 pm)
            123/8 - 159/7
            T20 N°8
        """.trimIndent()
        val result = ScoreParser.parse(ocr)
        assertEquals(4, result.size)
        assertEquals("Germany", result[0].first.team)
        assertEquals(132, result[0].first.runs)
        assertEquals("Afghanistan", result[0].second.team)
        assertEquals(134, result[0].second.runs)
        assertEquals("England", result[1].first.team)
        assertEquals("Pakistan", result[1].second.team)
        assertEquals("Thailand", result[2].first.team)
        assertEquals("West Indies", result[2].second.team)
        assertEquals("Zimbabwe", result[3].first.team)
        assertEquals("Afghanistan", result[3].second.team)
    }

    @Test
    fun parsesBetDetailsScreenshotWithCombinedScoreAndTruncatedNames() {
        val ocr = """
            Bet details
            15.09.2026 (09:08 pm)
            Single N° 87315100845
            Odds Stake Status
            Cricket. Cricket 24. Cyber League
            15.09.2026 (07:35 pm)
            Thailand (cyber) 149/8 - 139/5
            Zimbabwe (c...
            149/8 -
            139/5
            Team 2 Total Wickets Lost Over (5.5)
            Additional information
            T20 N°15
        """.trimIndent()
        val result = ScoreParser.parse(ocr)
        assertEquals(1, result.size)
        assertEquals("Thailand", result[0].first.team)
        assertEquals(149, result[0].first.runs)
        assertEquals("Zimbabwe", result[0].second.team)
        assertEquals(139, result[0].second.runs)
    }

}
