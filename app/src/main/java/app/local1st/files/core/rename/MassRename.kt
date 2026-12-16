package app.local1st.files.core.rename

import java.util.Locale
import java.util.regex.Pattern

/** A name split at its last dot. Directories and hidden names like ".nomedia" have no suffix. */
data class NameParts(val stem: String, val suffix: String)

fun splitName(name: String, isDirectory: Boolean): NameParts {
    if (isDirectory) return NameParts(name, "")
    val dot = name.lastIndexOf('.')
    // A leading dot is a hidden name, not an extension. "a." keeps its whole name.
    if (dot <= 0 || dot == name.length - 1) return NameParts(name, "")
    return NameParts(name.substring(0, dot), name.substring(dot))
}

/** One object the batch may rename. [parentId] scopes name collisions. */
data class RenameTarget(
    val id: String,
    val parentId: String?,
    val name: String,
    val isDirectory: Boolean,
)

/**
 * One change derived from the sample edit. [oldText] is what the sample had and [newText] what
 * it has now. [numberPrefix]/[numberSuffix] are set when [oldText] is a parenthesized number:
 * the rule may then match any number in the same surrounding text ([flexible]).
 */
data class RenameRule(
    val index: Int,
    val oldText: String,
    val newText: String,
    /** 1-based occurrence of the edit in the sample's original stem. */
    val sampleOccurrence: Int,
    /** The edit reached the end of the sample stem; targets then default to their last match. */
    val atEnd: Boolean,
    val numberPrefix: String? = null,
    val numberSuffix: String? = null,
    val flexible: Boolean = numberPrefix != null && numberSuffix != null,
) {
    val canGeneralize: Boolean get() = numberPrefix != null && numberSuffix != null
}

data class RenamePlan(
    val sampleId: String,
    val sampleOriginalName: String,
    val sampleFinalName: String,
    val sampleIsDirectory: Boolean,
    val rules: List<RenameRule>,
)

enum class NameProblem {
    EMPTY,
    INVALID,
    TOO_LONG,
    COLLISION,
    /** Renames would form a swap/cycle; skipped rather than overwritten. */
    CYCLE,
    NOT_WRITABLE,
    CANNOT_CHECK,
}

data class RenamePreview(
    val target: RenameTarget,
    val originalName: String,
    val finalName: String,
    val changed: Boolean,
    val problem: NameProblem?,
)

private data class StemEdit(val start: Int, val oldText: String, val newText: String)

private val NUMBER_GROUP = Regex("""^(\s*\(\s*)\d+(\s*\))$""")

/** Minimal character diff, grouped into delete/insert/replace runs. */
private fun diffEdits(old: String, new: String): List<StemEdit> {
    if (old == new) return emptyList()
    val n = old.length
    val m = new.length
    val lcs = Array(n + 1) { IntArray(m + 1) }
    for (i in n - 1 downTo 0) {
        for (j in m - 1 downTo 0) {
            lcs[i][j] = if (old[i] == new[j]) lcs[i + 1][j + 1] + 1
            else maxOf(lcs[i + 1][j], lcs[i][j + 1])
        }
    }
    val edits = mutableListOf<StemEdit>()
    var i = 0
    var j = 0
    while (i < n || j < m) {
        if (i < n && j < m && old[i] == new[j]) {
            i++
            j++
            continue
        }
        val start = i
        val oldFrag = StringBuilder()
        val newFrag = StringBuilder()
        while (i < n || j < m) {
            if (i < n && j < m && old[i] == new[j]) break
            if (i < n && (j >= m || lcs[i + 1][j] > lcs[i][j + 1])) {
                oldFrag.append(old[i])
                i++
            } else if (j < m && (i >= n || lcs[i][j + 1] > lcs[i + 1][j])) {
                newFrag.append(new[j])
                j++
            } else if (i < n) {
                // Equal-length paths: delete first, so the inserts that follow join the same rule.
                oldFrag.append(old[i])
                i++
            } else {
                newFrag.append(new[j])
                j++
            }
        }
        if (oldFrag.isNotEmpty() || newFrag.isNotEmpty()) {
            edits += StemEdit(start, oldFrag.toString(), newFrag.toString())
        }
    }
    return edits
}

/**
 * Two insertions on either side of one unchanged character are one replacement of that character.
 * Otherwise both would anchor to it and fight over the same span in every other name.
 */
private fun mergeInsertionsAroundOneChar(oldStem: String, edits: List<StemEdit>): List<StemEdit> {
    val merged = mutableListOf<StemEdit>()
    var index = 0
    while (index < edits.size) {
        val edit = edits[index]
        val next = edits.getOrNull(index + 1)
        if (edit.oldText.isEmpty() && next != null && next.oldText.isEmpty() &&
            next.start == edit.start + 1 && oldStem.getOrNull(edit.start) != null
        ) {
            val ch = oldStem[edit.start]
            merged += StemEdit(edit.start, ch.toString(), edit.newText + ch + next.newText)
            index += 2
            continue
        }
        merged += edit
        index++
    }
    return merged
}

/**
 * Builds the rules from one sample edit. Extensions stay out of the rules; the sample still
 * gets exactly [sampleFinalName].
 */
fun buildRenamePlan(
    sampleId: String,
    sampleOriginalName: String,
    sampleFinalName: String,
    sampleIsDirectory: Boolean,
): RenamePlan {
    val oldStem = splitName(sampleOriginalName, sampleIsDirectory).stem
    val newStem = splitName(sampleFinalName, sampleIsDirectory).stem
    val rules = mutableListOf<RenameRule>()
    for (edit in mergeInsertionsAroundOneChar(oldStem, diffEdits(oldStem, newStem))) {
        if (edit.oldText == edit.newText) continue
        var oldText = edit.oldText
        var newText = edit.newText
        var anchor = edit.start
        var atEnd = edit.start + edit.oldText.length == oldStem.length
        if (oldText.isEmpty()) {
            // A pure insertion has nothing to search for. Anchor it to a short piece of the
            // surrounding name so it does not match every occurrence of a single character.
            when {
                edit.start in 1 until oldStem.length -> {
                    anchor = edit.start - 1
                    oldText = oldStem.substring(anchor, edit.start + 1)
                    newText = oldStem[anchor] + newText + oldStem[edit.start]
                    atEnd = false
                }
                edit.start == 0 && oldStem.isNotEmpty() -> {
                    anchor = 0
                    oldText = oldStem.substring(0, minOf(2, oldStem.length))
                    newText = newText + oldText
                    atEnd = false
                }
                edit.start == oldStem.length && oldStem.isNotEmpty() -> {
                    anchor = maxOf(0, oldStem.length - 2)
                    oldText = oldStem.substring(anchor)
                    newText = oldText + newText
                    atEnd = true
                }
                else -> continue
            }
        }
        val numberPattern = NUMBER_GROUP.matchEntire(oldText)
        // A replacement that itself carries digits is left exact: applying it to every number
        // would collapse them all to the sample's new number.
        val generalizable = numberPattern != null && (newText.isEmpty() || newText.none { it.isDigit() })
        val prefix = numberPattern?.groupValues?.get(1)?.takeIf { generalizable }
        val suffix = numberPattern?.groupValues?.get(2)?.takeIf { generalizable }
        val probe = RenameRule(
            index = 0,
            oldText = oldText,
            newText = newText,
            sampleOccurrence = 1,
            atEnd = atEnd,
            numberPrefix = prefix,
            numberSuffix = suffix,
            flexible = generalizable,
        )
        val sampleOccurrence = matches(probe, oldStem).indexOfFirst { it.first == anchor } + 1
        rules += RenameRule(
            index = rules.size,
            oldText = oldText,
            newText = newText,
            sampleOccurrence = if (sampleOccurrence > 0) sampleOccurrence else 1,
            atEnd = atEnd,
            numberPrefix = prefix,
            numberSuffix = suffix,
            flexible = generalizable,
        )
    }
    return RenamePlan(sampleId, sampleOriginalName, sampleFinalName, sampleIsDirectory, rules)
}

/** Whitespace separates literal fragments; a parenthesized number means a numeric suffix. */
internal fun removalRules(input: String): List<RenameRule> =
    input.split(Regex("\\s+")).filter { it.isNotBlank() }.distinct().mapIndexed { index, token ->
        val number = NUMBER_GROUP.matches(token)
        RenameRule(index, token, "", 1, number,
            numberPrefix = "(".takeIf { number }, numberSuffix = ")".takeIf { number })
    }

/** Non-overlapping matches of [rule] in a stem, left to right. */
fun matches(rule: RenameRule, stem: String): List<IntRange> {
    val found = mutableListOf<IntRange>()
    if (rule.flexible && rule.canGeneralize) {
        val regex = Pattern.compile(
            (if (rule.atEnd) "[ \\t]*" else "") +
                 Pattern.quote(rule.numberPrefix.orEmpty().let { if (rule.atEnd) it.trimStart() else it }) + "\\d+" +
                Pattern.quote(rule.numberSuffix.orEmpty()) + if (rule.atEnd) "\\z" else "",
        )
        val matcher = regex.matcher(stem)
        while (matcher.find()) {
            if (matcher.end() > matcher.start()) found += matcher.start() until matcher.end()
        }
        return found
    }
    val needle = rule.oldText
    if (needle.isEmpty()) return found
    if (rule.atEnd && rule.canGeneralize) {
        if (stem.endsWith(needle)) {
            var start = stem.length - needle.length
            while (start > 0 && stem[start - 1] in " \t") start--
            found += start until stem.length
        }
        return found
    }
    var from = 0
    while (true) {
        val at = stem.indexOf(needle, from)
        if (at < 0) break
        found += at until at + needle.length
        from = at + needle.length
    }
    return found
}

/** The occurrence a target starts with, or null when the rule is absent there. */
fun defaultOccurrence(rule: RenameRule, stem: String): Int? {
    val count = matches(rule, stem).size
    return when {
        count == 0 -> null
        rule.atEnd -> count
        else -> minOf(rule.sampleOccurrence, count)
    }
}

/** Initial per-rule, per-target choices. The sample is never changed by a rule. */
fun defaultChoices(
    plan: RenamePlan,
    rules: List<RenameRule> = plan.rules,
    targets: List<RenameTarget>,
): Map<Int, Map<String, Int?>> = rules.associate { rule ->
    rule.index to targets.associate { target ->
        target.id to if (target.id == plan.sampleId) null
        else defaultOccurrence(rule, splitName(target.name, target.isDirectory).stem)
    }
}

/** Applies the chosen occurrences to one stem; overlapping edits keep the earliest, first rule. */
fun applyRulesToStem(
    stem: String,
    entryId: String,
    rules: List<RenameRule>,
    choices: Map<Int, Map<String, Int?>>,
): String {
    data class Edit(val start: Int, val endExclusive: Int, val replacement: String, val order: Int)

    val edits = mutableListOf<Edit>()
    for (rule in rules) {
        val occurrence = choices[rule.index]?.get(entryId) ?: continue
        val range = matches(rule, stem).getOrNull(occurrence - 1) ?: continue
        if (stem.substring(range.first, range.last + 1) == rule.newText) continue
        edits += Edit(range.first, range.last + 1, rule.newText, rule.index)
    }
    edits.sortWith(compareBy<Edit> { it.start }.thenBy { it.endExclusive }.thenBy { it.order })
    var lastEnd = 0
    val accepted = mutableListOf<Edit>()
    for (edit in edits) {
        // Touching edits are fine; only real overlap is dropped.
        if (edit.start < lastEnd) continue
        accepted += edit
        lastEnd = edit.endExclusive
    }
    var result = stem
    for (edit in accepted.asReversed()) {
        result = result.substring(0, edit.start) + edit.replacement + result.substring(edit.endExclusive)
    }
    return result
}

fun RenamePlan.finalNameFor(
    target: RenameTarget,
    rules: List<RenameRule> = this.rules,
    choices: Map<Int, Map<String, Int?>>,
): String {
    if (target.id == sampleId) return sampleFinalName
    val parts = splitName(target.name, target.isDirectory)
    return applyRulesToStem(parts.stem, target.id, rules, choices) + parts.suffix
}

fun validateFinalName(name: String): NameProblem? {
    if (name.isEmpty()) return NameProblem.EMPTY
    if (name == "." || name == "..") return NameProblem.INVALID
    if (name.any { it == '/' || it == '\\' || it == '\u0000' }) return NameProblem.INVALID
    if (name.toByteArray(Charsets.UTF_8).size > 255) return NameProblem.TOO_LONG
    return null
}

/**
 * Final names plus the problems checkable without the filesystem: invalid names and two targets
 * of one parent ending with the same name. Existing sibling files are checked when applying.
 */
fun previewRenames(
    plan: RenamePlan,
    targets: List<RenameTarget>,
    rules: List<RenameRule> = plan.rules,
    choices: Map<Int, Map<String, Int?>> = defaultChoices(plan, rules, targets),
): List<RenamePreview> {
    val previews = targets.map { target ->
        val finalName = plan.finalNameFor(target, rules, choices)
        RenamePreview(
            target = target,
            originalName = target.name,
            finalName = finalName,
            changed = finalName != target.name,
            problem = validateFinalName(finalName),
        )
    }.toMutableList()
    val byParent = previews.indices.groupBy { previews[it].target.parentId ?: "" }
    for (indices in byParent.values) {
        for (same in indices.groupBy { previews[it].finalName.lowercase(Locale.ROOT) }.values) {
            if (same.size < 2) continue
            for (index in same) {
                val current = previews[index]
                if (current.problem == null) previews[index] = current.copy(problem = NameProblem.COLLISION)
            }
        }
    }
    return previews
}
