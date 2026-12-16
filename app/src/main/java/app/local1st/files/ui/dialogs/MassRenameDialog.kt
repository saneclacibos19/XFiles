package app.local1st.files.ui.dialogs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.unit.dp
import app.local1st.files.R
import app.local1st.files.core.fs.XId
import app.local1st.files.core.rename.NameProblem
import app.local1st.files.core.rename.RenamePlan
import app.local1st.files.core.rename.RenamePreview
import app.local1st.files.core.rename.RenameRule
import app.local1st.files.core.rename.RenameTarget
import app.local1st.files.core.rename.buildRenamePlan
import app.local1st.files.core.rename.defaultChoices
import app.local1st.files.core.rename.removalRules
import app.local1st.files.core.rename.matches
import app.local1st.files.core.rename.previewRenames
import app.local1st.files.core.rename.splitName
import app.local1st.files.ui.main.MainViewModel
import app.local1st.files.ui.main.applyMassRenames

/**
 * Batch rename driven by one sample edit: name the sample, derive rules from that edit, preview
 * and confirm. Per-file occurrence controls appear only when a rule matches more than once.
 */
@Composable
fun MassRenameDialog(vm: MainViewModel, req: DialogRequest.MassRename, onDismiss: () -> Unit) {
    val sample = req.sample
    val entries = req.entries
    val targets = remember(req) {
        entries.map { RenameTarget(it.id, XId.parent(it.id), it.name, it.isDir) }
    }
    var plan by remember(req) { mutableStateOf<RenamePlan?>(null) }
    var rules by remember(req) { mutableStateOf<List<RenameRule>>(emptyList()) }
    var choices by remember(req) { mutableStateOf<Map<Int, Map<String, Int?>>>(emptyMap()) }
    var globalChoices by remember(req) { mutableStateOf<Map<Int, Int?>>(emptyMap()) }
    var removals by remember(req) { mutableStateOf("") }
    val currentPlan = plan
    if (currentPlan == null) {
        NameDialog(
            title = stringResource(R.string.rename),
            initial = sample.name,
            confirmLabel = stringResource(R.string.rename),
            onDismiss = onDismiss,
            extraField = {
                OutlinedTextField(
                    value = removals, onValueChange = { removals = it }, singleLine = true,
                    label = { Text(stringResource(R.string.mass_rename_remove_fragments)) },
                    placeholder = { Text("- _ (1)") },
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            onConfirm = { newName ->
                val explicit = removalRules(removals)
                if (newName == sample.name && explicit.isEmpty()) {
                    onDismiss()
                } else {
                    val created = if (explicit.isEmpty()) {
                         buildRenamePlan(sample.id, sample.name, newName, sample.isDir)
                     } else {
                         RenamePlan("", sample.name, newName, sample.isDir, explicit)
                     }
                    plan = created
                    rules = created.rules
                    choices = defaultChoices(created, created.rules, targets)
                    globalChoices = initialGlobalChoices(created.rules, targets, created.sampleId)
                }
            },
        )
        return
    }

    val previews = previewRenames(currentPlan, targets, rules, choices)
    val ambiguous = rules.any { rule ->
        targets.any { target ->
            target.id != currentPlan.sampleId && occurrenceCount(rule, target) > 1
        }
    }
    val onToggleExact: (Int) -> Unit = { index ->
        val updated = rules.map { if (it.index == index) it.copy(flexible = !it.flexible) else it }
        rules = updated
        choices = defaultChoices(currentPlan, updated, targets)
        globalChoices = initialGlobalChoices(updated, targets, currentPlan.sampleId)
    }
    val onCycleGlobal: (RenameRule) -> Unit = { rule ->
        val max = maxOccurrence(rule, targets, currentPlan.sampleId)
        val current = globalChoices[rule.index]
        val next: Int? = when {
            max < 1 -> null
            current == null -> 1
            current >= max -> null
            else -> current + 1
        }
        globalChoices = globalChoices + (rule.index to next)
        // A chosen occurrence the name lacks removes the rule for that name; no fallback.
        choices = choices + (rule.index to targets.associate { target ->
            target.id to if (target.id == currentPlan.sampleId) null
            else next?.takeIf { it <= occurrenceCount(rule, target) }
        })
    }
    val onCycleIndividual: (RenameRule, RenameTarget) -> Unit = { rule, target ->
        val count = occurrenceCount(rule, target)
        val current = choices[rule.index]?.get(target.id)
        val next: Int? = when {
            count < 1 -> null
            current == null -> 1
            current >= count -> null
            else -> current + 1
        }
        choices = choices + (rule.index to (choices[rule.index].orEmpty() + (target.id to next)))
    }
    val onApply = {
        vm.applyMassRenames(currentPlan, entries, rules, choices)
        onDismiss()
    }

    if (ambiguous || removals.isNotBlank()) {
        MassRenameOccurrencesDialog(
            previews = previews,
            rules = rules,
            targets = targets,
            sampleId = currentPlan.sampleId,
            choices = choices,
            globalChoices = globalChoices,
            onToggleExact = onToggleExact,
            onCycleGlobal = onCycleGlobal,
            onCycleIndividual = onCycleIndividual,
            onApply = onApply,
            onDismiss = onDismiss,
        )
    } else {
        MassRenameConfirmDialog(
            previews = previews,
            rules = rules,
            targets = targets,
            sampleId = currentPlan.sampleId,
            globalChoices = globalChoices,
            onToggleExact = onToggleExact,
            onCycleGlobal = onCycleGlobal,
            onApply = onApply,
            onDismiss = onDismiss,
        )
    }
}

private fun occurrenceCount(rule: RenameRule, target: RenameTarget): Int =
    matches(rule, splitName(target.name, target.isDirectory).stem).size

private fun maxOccurrence(rule: RenameRule, targets: List<RenameTarget>, sampleId: String): Int =
    targets.filter { it.id != sampleId }.maxOfOrNull { occurrenceCount(rule, it) } ?: 0

/** A global button starts where most names land by default: the last match for an end edit. */
private fun initialGlobalChoices(
    rules: List<RenameRule>,
    targets: List<RenameTarget>,
    sampleId: String,
): Map<Int, Int?> = rules.associate { rule ->
    val max = maxOccurrence(rule, targets, sampleId)
    rule.index to when {
        max < 1 -> null
        rule.atEnd -> max
        else -> rule.sampleOccurrence.coerceIn(1, max)
    }
}

@Composable
private fun MassRenameConfirmDialog(
    previews: List<RenamePreview>,
    rules: List<RenameRule>,
    targets: List<RenameTarget>,
    sampleId: String,
    globalChoices: Map<Int, Int?>,
    onToggleExact: (Int) -> Unit,
    onCycleGlobal: (RenameRule) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val changed = previews.count { it.changed }
    val canApply = previews.any { it.changed && it.problem == null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mass_rename_confirm_title, changed)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item {
                    Text(stringResource(R.string.mass_rename_confirm_message, changed, targets.size))
                    if (rules.isNotEmpty()) {
                        Text(
                            stringResource(R.string.mass_rename_rules),
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.padding(top = 12.dp, bottom = 4.dp),
                        )
                        RuleControls(rules, targets, sampleId, globalChoices, onToggleExact, onCycleGlobal)
                    }
                    Spacer(Modifier.height(8.dp))
                }
                items(previews, key = { it.target.id }) { preview -> PreviewNames(preview) }
            }
        },
        confirmButton = {
            Button(onClick = onApply, enabled = canApply) { Text(stringResource(R.string.rename)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun MassRenameOccurrencesDialog(
    previews: List<RenamePreview>,
    rules: List<RenameRule>,
    targets: List<RenameTarget>,
    sampleId: String,
    choices: Map<Int, Map<String, Int?>>,
    globalChoices: Map<Int, Int?>,
    onToggleExact: (Int) -> Unit,
    onCycleGlobal: (RenameRule) -> Unit,
    onCycleIndividual: (RenameRule, RenameTarget) -> Unit,
    onApply: () -> Unit,
    onDismiss: () -> Unit,
) {
    val canApply = previews.any { it.changed && it.problem == null }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.mass_rename_occurrences_title)) },
        text = {
            LazyColumn(Modifier.heightIn(max = 420.dp)) {
                item {
                    Text(
                        stringResource(R.string.mass_rename_occurrences_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RuleControls(rules, targets, sampleId, globalChoices, onToggleExact, onCycleGlobal)
                }
                items(previews, key = { it.target.id }) { preview ->
                    val target = preview.target
                    val ranges = if (target.id == sampleId) {
                        emptyList()
                    } else {
                        val stem = splitName(target.name, target.isDirectory).stem
                        rules.mapNotNull { rule ->
                            val occurrence = choices[rule.index]?.get(target.id) ?: return@mapNotNull null
                            matches(rule, stem).getOrNull(occurrence - 1)?.let { it.first to it.last + 1 }
                        }
                    }
                    Column(Modifier.padding(vertical = 6.dp)) {
                        if (target.id == sampleId) {
                            Text(
                                stringResource(R.string.mass_rename_sample_note),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        HighlightedName(preview.originalName, ranges)
                        PreviewFinal(preview)
                        if (target.id != sampleId) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                rules.forEach { rule ->
                                    val count = occurrenceCount(rule, target)
                                    if (count > 0) {
                                        val selected = choices[rule.index]?.get(target.id)
                                        val skip = stringResource(R.string.mass_rename_skip)
                                        val state = selected?.let { "$it/$count" } ?: skip
                                        FilterChip(
                                            selected = selected != null,
                                            onClick = { onCycleIndividual(rule, target) },
                                            label = { Text("${ruleLabel(rule)} · $state") },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = onApply, enabled = canApply) { Text(stringResource(R.string.rename)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

/** One compact row per rule: its label, the exact/pattern switch, and the global cycle button. */
@Composable
private fun RuleControls(
    rules: List<RenameRule>,
    targets: List<RenameTarget>,
    sampleId: String,
    globalChoices: Map<Int, Int?>,
    onToggleExact: (Int) -> Unit,
    onCycleGlobal: (RenameRule) -> Unit,
) {
    Column {
        rules.forEach { rule ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    ruleLabel(rule),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                if (rule.canGeneralize) {
                    TextButton(
                        onClick = { onToggleExact(rule.index) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            stringResource(
                                if (rule.flexible) R.string.mass_rename_exact_toggle
                                else R.string.mass_rename_pattern_toggle,
                            ),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
                val max = maxOccurrence(rule, targets, sampleId)
                if (max > 0) {
                    val state = globalChoices[rule.index]?.let { "$it/$max" }
                        ?: stringResource(R.string.mass_rename_skip)
                    TextButton(
                        onClick = { onCycleGlobal(rule) },
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
                    ) {
                        Text(
                            stringResource(R.string.mass_rename_global_prefix, state),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewNames(preview: RenamePreview) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(preview.originalName, style = MaterialTheme.typography.bodyMedium)
        PreviewFinal(preview)
    }
}

@Composable
private fun PreviewFinal(preview: RenamePreview) {
    Text(
        if (preview.changed) "→ ${preview.finalName}" else preview.finalName,
        style = MaterialTheme.typography.bodyMedium,
        color = if (preview.changed) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    preview.problem?.let { problem ->
        Text(
            problemLabel(problem),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
        )
    }
}

/** [name] with the selected rule matches (stem offsets) marked in the container colour. */
@Composable
private fun HighlightedName(name: String, ranges: List<Pair<Int, Int>>) {
    val highlight = SpanStyle(
        background = MaterialTheme.colorScheme.primaryContainer,
        color = MaterialTheme.colorScheme.onPrimaryContainer,
    )
    val text = buildAnnotatedString {
        append(name)
        for ((start, endExclusive) in ranges) {
            val from = start.coerceIn(0, name.length)
            val to = endExclusive.coerceIn(from, name.length)
            if (from < to) addStyle(highlight, from, to)
        }
    }
    Text(text, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun ruleLabel(rule: RenameRule): String =
    if (rule.flexible && rule.canGeneralize) {
        stringResource(
            R.string.mass_rename_number_pattern,
            rule.numberPrefix.orEmpty(),
            stringResource(R.string.mass_rename_number_word),
            rule.numberSuffix.orEmpty(),
        )
    } else {
        stringResource(R.string.mass_rename_quoted, rule.oldText)
    }

@Composable
private fun problemLabel(problem: NameProblem): String = stringResource(
    when (problem) {
        NameProblem.EMPTY -> R.string.mass_rename_problem_empty
        NameProblem.INVALID -> R.string.mass_rename_problem_invalid
        NameProblem.TOO_LONG -> R.string.mass_rename_problem_too_long
        NameProblem.COLLISION -> R.string.mass_rename_problem_collision
        NameProblem.CYCLE -> R.string.mass_rename_problem_cycle
        NameProblem.NOT_WRITABLE -> R.string.mass_rename_problem_not_writable
        NameProblem.CANNOT_CHECK -> R.string.mass_rename_problem_cannot_check
    },
)
