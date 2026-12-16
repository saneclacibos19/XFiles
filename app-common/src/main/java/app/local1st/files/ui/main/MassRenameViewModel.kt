package app.local1st.files.ui.main

import androidx.annotation.StringRes
import androidx.lifecycle.viewModelScope
import app.local1st.files.R
import app.local1st.files.core.fs.XEntry
import app.local1st.files.core.fs.XId
import app.local1st.files.core.ops.canMoveSource
import app.local1st.files.core.rename.NameProblem
import app.local1st.files.core.rename.RenamePlan
import app.local1st.files.core.rename.RenamePreview
import app.local1st.files.core.rename.RenameRule
import app.local1st.files.core.rename.RenameTarget
import app.local1st.files.core.rename.previewRenames
import app.local1st.files.di.Graph
import app.local1st.files.ui.dialogs.DialogRequest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun text(@StringRes id: Int, vararg args: Any): String =
    Graph.appContext.getString(id, *args)

/**
 * The Rename menu tile's entry point. A lone selected object keeps the old single rename; the
 * sample must be one of the selected objects, otherwise the menu belongs to an unselected row.
 */
fun MainViewModel.requestSmartRename(sample: XEntry) {
    val selection = activeCtrl.selectionEntries()
    if (selection.size <= 1 || selection.none { it.id == sample.id }) {
        requestRename(sample)
        return
    }
    dialog.value = DialogRequest.MassRename(sample, selection)
}

private data class AppliedRename(
    val parentId: String,
    val current: XEntry,
    val originalName: String,
)

private data class ApplyOutcome(
    val applied: List<AppliedRename>,
    val failures: List<String>,
)

/**
 * Runs the batch on Dispatchers.IO. Every changed target is preflighted against names already in
 * its folder; a rename only starts when moving another selected target currently holds its
 * destination name. Chains are ordered; swaps/cycles and anything invalid are reported, not forced.
 */
private fun executeMassRename(
    plan: RenamePlan,
    entries: List<XEntry>,
    rules: List<RenameRule>,
    choices: Map<Int, Map<String, Int?>>,
): ApplyOutcome {
    val targets = entries.map { RenameTarget(it.id, XId.parent(it.id), it.name, it.isDir) }
    val previews = previewRenames(plan, targets, rules, choices)
    val byId = entries.associateBy { it.id }
    val failures = mutableListOf<String>()
    val candidates = mutableListOf<RenamePreview>()
    for (preview in previews) {
        if (!preview.changed) continue
        val entry = byId[preview.target.id] ?: continue
        val problem = preview.problem
        if (problem != null) {
            failures += "${entry.name} — ${problemText(problem)}"
            continue
        }
        if (!canMoveSource(entry)) {
            failures += "${entry.name} — ${text(R.string.mass_rename_problem_not_writable)}"
            continue
        }
        if (preview.target.parentId == null) {
            failures += "${entry.name} — ${text(R.string.rename_failed)}"
            continue
        }
        candidates += preview
    }
    if (candidates.isEmpty()) return ApplyOutcome(emptyList(), failures)

    val existingByParent = mutableMapOf<String, List<XEntry>?>()
    for (parentId in candidates.mapNotNull { it.target.parentId }.distinct()) {
        existingByParent[parentId] = runCatching {
            val fs = Graph.fsRegistry.forId(parentId)
            val parent = fs.stat(parentId) ?: error("Parent is not listed")
            fs.list(parent)
        }.getOrNull()
    }
    var valid = mutableListOf<RenamePreview>()
    for (preview in candidates) {
        val parentId = preview.target.parentId!!
        if (existingByParent[parentId] == null) {
            failures += "${preview.originalName} — ${text(R.string.mass_rename_problem_cannot_check)}"
        } else {
            valid += preview
        }
    }
    // A destination may be held by a selected target that is itself being renamed (chains and
    // swaps are ordered later). Occupied by anything else, including a target that just failed
    // this check, it is a collision. Repeat until the set of moving objects stops shrinking.
    val rejected = mutableSetOf<String>()
    while (valid.isNotEmpty()) {
        val movingIds = valid.mapTo(HashSet()) { it.target.id }
        val next = valid.filter { preview ->
            val entry = byId[preview.target.id]!!
            val finalLower = preview.finalName.lowercase(Locale.ROOT)
            val siblings = existingByParent[preview.target.parentId!!].orEmpty()
            siblings.none { sibling ->
                sibling.id != entry.id &&
                    sibling.name.lowercase(Locale.ROOT) == finalLower &&
                    sibling.id !in movingIds
            }
        }
        val nextIds = next.mapTo(HashSet()) { it.target.id }
        val removed = valid.filter { it.target.id !in nextIds }
        if (removed.isEmpty()) break
        for (preview in removed) {
            if (rejected.add(preview.target.id)) {
                failures += "${preview.originalName} — ${text(R.string.mass_rename_problem_collision)}"
            }
        }
        valid = next.toMutableList()
    }

    val remaining = valid.toMutableList()
    val failedOriginals = mutableMapOf<String, MutableSet<String>>()
    val applied = mutableListOf<AppliedRename>()
    while (remaining.isNotEmpty()) {
        val before = remaining.size
        val iterator = remaining.iterator()
        while (iterator.hasNext()) {
            val preview = iterator.next()
            val parentId = preview.target.parentId!!
            val finalLower = preview.finalName.lowercase(Locale.ROOT)
            if (finalLower in failedOriginals[parentId].orEmpty()) {
                failures += "${preview.originalName} — ${text(R.string.mass_rename_problem_collision)}"
                iterator.remove()
                continue
            }
            val blocked = remaining.any { other ->
                other.target.id != preview.target.id &&
                    other.target.parentId == parentId &&
                    other.originalName.lowercase(Locale.ROOT) == finalLower
            }
            if (blocked) continue
            val entry = byId[preview.target.id]!!
            val fs = Graph.fsRegistry.forId(entry.id)
            runCatching { fs.rename(entry, preview.finalName) }.fold(
                onSuccess = { renamed ->
                    applied += AppliedRename(parentId, renamed, entry.name)
                    iterator.remove()
                },
                onFailure = { error ->
                    failures += "${entry.name} — ${error.message ?: text(R.string.rename_failed)}"
                    failedOriginals.getOrPut(parentId) { mutableSetOf() } +=
                        entry.name.lowercase(Locale.ROOT)
                    iterator.remove()
                },
            )
        }
        if (remaining.size == before) {
            // Every remaining target waits for another remaining target's name: a swap or cycle.
            for (preview in remaining) {
                failures += "${preview.originalName} — ${text(R.string.mass_rename_problem_cycle)}"
            }
            break
        }
    }
    return ApplyOutcome(applied, failures)
}

private fun problemText(problem: NameProblem): String = when (problem) {
    NameProblem.EMPTY -> text(R.string.mass_rename_problem_empty)
    NameProblem.INVALID -> text(R.string.mass_rename_problem_invalid)
    NameProblem.TOO_LONG -> text(R.string.mass_rename_problem_too_long)
    NameProblem.COLLISION -> text(R.string.mass_rename_problem_collision)
    NameProblem.CYCLE -> text(R.string.mass_rename_problem_cycle)
    NameProblem.NOT_WRITABLE -> text(R.string.mass_rename_problem_not_writable)
    NameProblem.CANNOT_CHECK -> text(R.string.mass_rename_problem_cannot_check)
}

/** Applies the previewed batch, refreshes the affected folders, and offers Undo in the snackbar. */
fun MainViewModel.applyMassRenames(
    plan: RenamePlan,
    entries: List<XEntry>,
    rules: List<RenameRule>,
    choices: Map<Int, Map<String, Int?>>,
) {
    viewModelScope.launch {
        val outcome = withContext(Dispatchers.IO) {
            runCatching { executeMassRename(plan, entries, rules, choices) }
                .getOrElse { error ->
                    ApplyOutcome(emptyList(), listOf(error.message ?: text(R.string.rename_failed)))
                }
        }
        outcome.applied.map { it.parentId }.distinct()
            .forEach { parent -> panes.forEach { it.refresh(parent) } }
        if (outcome.failures.isNotEmpty()) {
            dialog.value = DialogRequest.MassRenameResult(outcome.applied.size, outcome.failures)
        }
        when {
            outcome.applied.isEmpty() && outcome.failures.isEmpty() -> snackbar.tryEmit(text(R.string.mass_rename_nothing))
            outcome.applied.isEmpty() -> Unit // the result dialog lists every failure
            else -> snackbarActions.tryEmit(
                MainViewModel.SnackbarAction(
                    message = text(R.string.mass_rename_done, outcome.applied.size),
                    label = text(R.string.undo),
                ) { undoMassRenames(outcome.applied) },
            )
        }
    }
}

/** Renames successful items back, newest first; a clash or a failed folder read is skipped. */
private fun MainViewModel.undoMassRenames(applied: List<AppliedRename>) {
    viewModelScope.launch {
        val (undone, failed) = withContext(Dispatchers.IO) {
            var undone = 0
            var failed = 0
            for (item in applied.asReversed()) {
                val current = item.current
                val parentId = XId.parent(current.id) ?: item.parentId
                val fs = Graph.fsRegistry.forId(current.id)
                val siblings = runCatching {
                    val parent = fs.stat(parentId) ?: error("Parent is not listed")
                    fs.list(parent)
                }.getOrNull()
                if (siblings == null) {
                    failed++
                    continue
                }
                val clash = siblings.any {
                    it.id != current.id && it.name.equals(item.originalName, ignoreCase = true)
                }
                if (clash) {
                    failed++
                    continue
                }
                runCatching { fs.rename(current, item.originalName) }.fold(
                    onSuccess = { undone++ },
                    onFailure = { failed++ },
                )
            }
            undone to failed
        }
        applied.map { it.parentId }.distinct()
            .forEach { parent -> panes.forEach { it.refresh(parent) } }
        if (undone > 0) snackbar.tryEmit(text(R.string.mass_rename_undo_done, undone))
        if (failed > 0) snackbar.tryEmit(text(R.string.mass_rename_undo_failed, failed))
    }
}
