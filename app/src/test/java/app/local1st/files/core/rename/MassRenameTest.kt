package app.local1st.files.core.rename

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MassRenameTest {

    @Test
    fun explicitFragmentsAreLiteralAndNumbersOnlyMatchAtTheEnd() {
        val rules = removalRules("-  _ (1) -")
        assertEquals(3, rules.size)
        val plan = RenamePlan("", "", "", false, rules)
        val targets = listOf(
            target("a", "My-Photo_ (12).jpg"),
            target("b", "Photo (2) copy.jpg"),
            target("c", "Report (draft).pdf"),
            target("d", "Photo (2) (3).jpg"),
        )
        assertEquals(mapOf("a" to "MyPhoto.jpg", "b" to "Photo (2) copy.jpg",
            "c" to "Report (draft).pdf", "d" to "Photo (2).jpg"), finalNames(plan, targets))
    }

    private fun target(
        id: String,
        name: String,
        parent: String = "file:///dir",
        isDir: Boolean = false,
    ) = RenameTarget(id, parent, name, isDir)

    private fun finalNames(
        plan: RenamePlan,
        targets: List<RenameTarget>,
        rules: List<RenameRule> = plan.rules,
        choices: Map<Int, Map<String, Int?>> = defaultChoices(plan, rules, targets),
    ): Map<String, String> {
        val previews = previewRenames(plan, targets, rules, choices)
        return previews.associate { it.target.id to it.finalName }
    }

    @Test
    fun dashAndNumericSuffixBecomeSeparateRules() {
        val plan = buildRenamePlan(
            "s", "Instagram-Pro (1).apk", "InstagramPro.apk", sampleIsDirectory = false,
        )
        assertEquals(2, plan.rules.size)
        assertEquals("-", plan.rules[0].oldText)
        assertEquals("", plan.rules[0].newText)
        assertFalse(plan.rules[0].canGeneralize)
        assertEquals(" (1)", plan.rules[1].oldText)
        assertEquals("", plan.rules[1].newText)
        assertTrue(plan.rules[1].canGeneralize)
        assertTrue(plan.rules[1].flexible)
        assertEquals(" (", plan.rules[1].numberPrefix)
        assertEquals(")", plan.rules[1].numberSuffix)

        val targets = listOf(
            target("s", "Instagram-Pro (1).apk"),
            target("t", "Telegram-Premium (2).apk"),
            target("u", "Telegram-Premium (15).apk"),
            target("v", "Telegram-Premium.apk"),
        )
        val finals = finalNames(plan, targets)
        assertEquals("InstagramPro.apk", finals["s"])
        assertEquals("TelegramPremium.apk", finals["t"])
        assertEquals("TelegramPremium.apk", finals["u"])
        assertEquals("TelegramPremium.apk", finals["v"])
    }

    @Test
    fun ordinaryTextIsExactAndParenthesizedTextIsNotGeneralized() {
        val plan = buildRenamePlan("s", "Report (v1).txt", "Report.txt", sampleIsDirectory = false)
        assertEquals(1, plan.rules.size)
        assertFalse(plan.rules[0].canGeneralize)
        assertFalse(plan.rules[0].flexible)
        val targets = listOf(
            target("s", "Report (v1).txt"),
            target("t", "Other (v1).txt"),
            target("u", "Other (v2).txt"),
        )
        val finals = finalNames(plan, targets)
        assertEquals("Report.txt", finals["s"])
        assertEquals("Other.txt", finals["t"])
        assertEquals("Other (v2).txt", finals["u"])
    }

    @Test
    fun numericPatternOnlyMatchesNumbersInParentheses() {
        val plan = buildRenamePlan("s", "file (1).txt", "file.txt", sampleIsDirectory = false)
        val targets = listOf(
            target("s", "file (1).txt"),
            target("a", "file (abc).txt"),
            target("b", "file 1.txt"),
            target("c", "file (123).txt"),
            target("d", "file ( 7 ).txt"),
        )
        val finals = finalNames(plan, targets)
        assertEquals("file (abc).txt", finals["a"])
        assertEquals("file 1.txt", finals["b"])
        assertEquals("file.txt", finals["c"])
        // The sample's own spacing is the pattern, so "( 7 )" is not matched by " (number)".
        assertEquals("file ( 7 ).txt", finals["d"])
    }

    @Test
    fun exactOverrideTurnsGeneralizedRuleBackIntoExactText() {
        val plan = buildRenamePlan("s", "file (1).txt", "file.txt", sampleIsDirectory = false)
        val exactRules = plan.rules.map { it.copy(flexible = false) }
        val targets = listOf(
            target("s", "file (1).txt"),
            target("t", "file (1).txt".replace("file", "copy")),
            target("u", "copy (2).txt"),
        )
        val finals = finalNames(plan, targets, exactRules)
        // "(" and ")" are ordinary exact characters now, so only " (1)" is removed.
        assertEquals("copy.txt", finals["t"])
        assertEquals("copy (2).txt", finals["u"])
    }

    @Test
    fun replacementWithDigitsStaysExact() {
        val plan = buildRenamePlan("s", "file (1).txt", "file (2).txt", sampleIsDirectory = false)
        val rule = plan.rules.single()
        assertFalse(rule.canGeneralize)
        val targets = listOf(
            target("s", "file (1).txt"),
            target("t", "file (1).txt".replace("file", "copy")),
            target("u", "copy (3).txt"),
        )
        val finals = finalNames(plan, targets)
        assertEquals("copy (2).txt", finals["t"])
        assertEquals("copy (3).txt", finals["u"])
    }

    @Test
    fun sampleOrdinalIsTheDefaultAndMissingOccurrenceIsSkipped() {
        val plan = buildRenamePlan("s", "x-y-z.txt", "x-yz.txt", sampleIsDirectory = false)
        val rule = plan.rules.single()
        assertEquals("-", rule.oldText)
        assertEquals(2, rule.sampleOccurrence)
        assertFalse(rule.atEnd)
        val targets = listOf(
            target("s", "x-y-z.txt"),
            target("t", "p-q-r-s.txt"),
            target("u", "p-q.txt"),
            target("v", "plain.txt"),
        )
        val choices = defaultChoices(plan, plan.rules, targets)
        assertEquals(2, choices[rule.index]?.get("t"))
        assertEquals(1, choices[rule.index]?.get("u"))
        assertNull(choices[rule.index]?.get("v"))
        val finals = finalNames(plan, targets, plan.rules, choices)
        assertEquals("p-qr-s.txt", finals["t"])
        assertEquals("pq.txt", finals["u"])
        assertEquals("plain.txt", finals["v"])

        // A global choice of the second occurrence must not fall back to the first on "u".
        val forced = choices + (rule.index to choices.getValue(rule.index) + ("u" to 2))
        assertEquals("p-q.txt", finalNames(plan, targets, plan.rules, forced)["u"])
    }

    @Test
    fun editAtTheEndDefaultsToTheLastOccurrenceInTargets() {
        val suffixPlan = buildRenamePlan("s", "foo-bar.txt", "foo.txt", sampleIsDirectory = false)
        val suffixRule = suffixPlan.rules.single()
        assertTrue(suffixRule.atEnd)
        val suffixTargets = listOf(
            target("s", "foo-bar.txt"),
            target("t", "a-bar-b-bar.txt"),
            target("u", "x-bar.txt"),
        )
        assertEquals("a-bar-b.txt", finalNames(suffixPlan, suffixTargets)["t"])
        assertEquals("x.txt", finalNames(suffixPlan, suffixTargets)["u"])

        val numberPlan = buildRenamePlan("s", "Music (1) (2)", "Music (1)", sampleIsDirectory = true)
        val numberRule = numberPlan.rules.single()
        assertTrue(numberRule.atEnd)
        assertTrue(numberRule.canGeneralize)
        val numberTargets = listOf(
            target("s", "Music (1) (2)", isDir = true),
            target("t", "Clip (1) (2) (3)", isDir = true),
        )
        assertEquals("Clip (1) (2)", finalNames(numberPlan, numberTargets)["t"])
    }

    @Test
    fun overlappingRulesApplyOnceAndNeverDeleteTheSameSpanTwice() {
        // Two distinct deletions separated by "X" in the sample; they overlap in "abc".
        val plan = buildRenamePlan("s", "abXbc", "X", sampleIsDirectory = true)
        assertEquals(listOf("ab", "bc"), plan.rules.map { it.oldText })
        val targets = listOf(
            target("s", "abXbc", isDir = true),
            target("t", "abc", isDir = true),
        )
        val choices = plan.rules.associate { it.index to mapOf("t" to 1) }
        assertEquals("c", finalNames(plan, targets, plan.rules, choices)["t"])

        // Two rules with the same fragment both picking the same occurrence delete it once.
        val twice = buildRenamePlan("s", "a-b-c", "abc", sampleIsDirectory = true)
        assertEquals(listOf("-", "-"), twice.rules.map { it.oldText })
        val twiceTargets = listOf(
            target("s", "a-b-c", isDir = true),
            target("t", "x-y-z", isDir = true),
        )
        val same = twice.rules.associate { it.index to mapOf("t" to 1) }
        assertEquals("xy-z", finalNames(twice, twiceTargets, twice.rules, same)["t"])
    }

    @Test
    fun extensionsArePreservedAndRulesOnlyTouchStems() {
        val plan = buildRenamePlan("s", "file (1).TXT", "file.TXT", sampleIsDirectory = false)
        assertTrue(plan.rules.single().canGeneralize)
        val targets = listOf(
            target("s", "file (1).TXT"),
            target("t", "other (2).md"),
            target("u", "archive.tar (3).gz"),
            target("v", ".hidden (4)"),
            target("d", "folder (5)", isDir = true),
        )
        val finals = finalNames(plan, targets)
        assertEquals("file.TXT", finals["s"])
        assertEquals("other.md", finals["t"])
        assertEquals("archive.tar.gz", finals["u"])
        assertEquals(".hidden", finals["v"])
        assertEquals("folder", finals["d"])
        assertNull(previewRenames(plan, targets).first { it.target.id == "d" }.problem)
    }

    @Test
    fun pureInsertionAnchorsToANeighbour() {
        val start = buildRenamePlan("s", "photo.jpg", "my_photo.jpg", sampleIsDirectory = false)
        val startRule = start.rules.single()
        assertEquals("ph", startRule.oldText)
        assertEquals("my_ph", startRule.newText)
        val startTargets = listOf(
            target("s", "photo.jpg"),
            target("t", "phone.jpg"),
            target("u", "picture.jpg"),
        )
        assertEquals("my_phone.jpg", finalNames(start, startTargets)["t"])
        // The wider context keeps unrelated names alone.
        assertEquals("picture.jpg", finalNames(start, startTargets)["u"])

        val end = buildRenamePlan("s", "file.txt", "file2.txt", sampleIsDirectory = false)
        val endRule = end.rules.single()
        assertTrue(endRule.atEnd)
        assertEquals("le", endRule.oldText)
        val endTargets = listOf(
            target("s", "file.txt"),
            target("t", "note.txt"),
        )
        // "note" does not end in "le", so it is left alone instead of gaining "2".
        assertEquals("note.txt", finalNames(end, endTargets)["t"])
    }

    @Test
    fun invalidNamesAreRejected() {
        assertEquals(NameProblem.EMPTY, validateFinalName(""))
        assertEquals(NameProblem.INVALID, validateFinalName("."))
        assertEquals(NameProblem.INVALID, validateFinalName(".."))
        assertEquals(NameProblem.INVALID, validateFinalName("a/b"))
        assertEquals(NameProblem.INVALID, validateFinalName("a\\b"))
        assertEquals(NameProblem.INVALID, validateFinalName("a\u0000b"))
        assertEquals(NameProblem.TOO_LONG, validateFinalName("a".repeat(256)))
        assertNull(validateFinalName("a".repeat(255)))
    }

    @Test
    fun emptyResultIsReportedNotApplied() {
        val plan = buildRenamePlan("s", "abc", "", sampleIsDirectory = true)
        val targets = listOf(
            target("s", "abc", isDir = true),
            target("t", "abc", isDir = true),
        )
        val preview = previewRenames(
            plan, targets, plan.rules,
            plan.rules.associate { it.index to mapOf("s" to 1, "t" to 1) },
        )
        assertTrue(preview.all { it.problem == NameProblem.EMPTY })
        assertTrue(preview.none { it.changed && it.problem == null })
    }

    @Test
    fun finalNameCollisionsAreCaseInsensitiveAndScopedToTheParent() {
        val plan = buildRenamePlan("s", "a.txt", "b.txt", sampleIsDirectory = false)
        val targets = listOf(
            target("s", "a.txt", parent = "file:///dir"),
            target("t", "a.TXT", parent = "file:///dir"),
            target("u", "a.txt", parent = "file:///elsewhere"),
        )
        val preview = previewRenames(plan, targets).associateBy { it.target.id }
        assertEquals(NameProblem.COLLISION, preview.getValue("s").problem)
        assertEquals(NameProblem.COLLISION, preview.getValue("t").problem)
        assertNull(preview.getValue("u").problem)
        assertEquals("b.txt", preview.getValue("u").finalName)
    }

    @Test
    fun collisionWithAnUnchangedSelectedNameIsReported() {
        val plan = buildRenamePlan("s", "a.txt", "b.txt", sampleIsDirectory = false)
        val targets = listOf(
            target("s", "a.txt"),
            target("t", "b.txt"),
        )
        val preview = previewRenames(plan, targets).associateBy { it.target.id }
        assertEquals(NameProblem.COLLISION, preview.getValue("s").problem)
        assertFalse(preview.getValue("t").changed)
        assertEquals(NameProblem.COLLISION, preview.getValue("t").problem)
    }

    @Test
    fun sampleKeepsItsManualEditIncludingItsExtension() {
        val plan = buildRenamePlan("s", "a.txt", "renamed.md", sampleIsDirectory = false)
        val targets = listOf(
            target("s", "a.txt"),
            target("t", "a.log"),
        )
        val finals = finalNames(plan, targets)
        assertEquals("renamed.md", finals["s"])
        assertEquals("renamed.log", finals["t"])
        assertNotNull(plan.rules.singleOrNull())
    }

    @Test
    fun noRulesWhenOnlyTheExtensionChanges() {
        val plan = buildRenamePlan("s", "a.txt", "a.md", sampleIsDirectory = false)
        assertTrue(plan.rules.isEmpty())
        val targets = listOf(
            target("s", "a.txt"),
            target("t", "b.txt"),
        )
        assertEquals("a.md", finalNames(plan, targets)["s"])
        assertEquals("b.txt", finalNames(plan, targets)["t"])
    }
}
