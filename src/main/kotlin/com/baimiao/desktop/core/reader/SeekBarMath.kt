package com.baimiao.desktop.core.reader

import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.roundToInt

/**
 * Stable seek identity. Page indexes are zero-based positions inside the chapter; pairing them
 * with the chapter id avoids the index-drift bugs of a bare list index when chapters are
 * trimmed, swapped or reloaded.
 */
data class SeekTarget(
    val chapterId: String,
    val pageIndex: Int,
)

/**
 * Local seek-bar state for the chapter currently shown in the chrome.
 *
 * - [dragTarget]: page index currently under the finger while dragging.
 * - [pending]: committed target awaiting the real page to catch up, kept only while it matches the
 *   active seek animation in the same chapter.
 */
data class ReaderSeekDraft(
    val dragTarget: Int? = null,
    val pending: SeekTarget? = null,
) {
    val isDragging: Boolean get() = dragTarget != null
}

data class SeekDragUpdate(
    val draft: ReaderSeekDraft,
    val targetPageIndex: Int,
    val startedDragging: Boolean,
    val pageChanged: Boolean,
)

data class SeekFinishResult(
    val draft: ReaderSeekDraft,
    val target: SeekTarget,
    val stoppedDragging: Boolean,
    val committedTargetChanged: Boolean,
)

/** Number of discrete steps between the first and last page for a slider. */
fun readerSeekBarSteps(totalPages: Int): Int = (totalPages - 2).coerceAtLeast(0)

/** Rounds a continuous slider value to a page index and clamps it to `0..lastIndex`. */
fun snapTarget(value: Float, totalPages: Int): Int {
    val lastIndex = (totalPages - 1).coerceAtLeast(0)
    if (value.isNaN()) return 0
    return value.roundToInt().coerceIn(0, lastIndex)
}

/**
 * Page index the reader is actually settled on. At the final chapter's end marker the slider
 * rests on the last page. [totalPages] is treated as at least 1.
 */
fun settledPageIndex(currentPage: Int, totalPages: Int, atEndPage: Boolean): Int {
    val total = totalPages.coerceAtLeast(1)
    return if (atEndPage) total - 1 else currentPage.coerceIn(0, total - 1)
}

private fun isPendingPreviewValid(
    pending: SeekTarget?,
    chapterId: String,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: SeekTarget?,
): Boolean {
    if (pending == null) return false
    if (pending != activeSeekTarget) return false
    if (pending.chapterId != chapterId) return false
    val total = totalPages.coerceAtLeast(1)
    if (pending.pageIndex !in 0 until total) return false
    return pending.pageIndex != settledPageIndex(currentPage, totalPages, atEndPage)
}

/**
 * Page index that should be displayed instead of the settled page, or `null` when the settled
 * state is authoritative.
 *
 * - While dragging, [ReaderSeekDraft.dragTarget] wins (clamped into range).
 * - Otherwise the pending target previews only when it equals [activeSeekTarget], belongs to
 *   [chapterId], is in range, and differs from the settled page.
 */
fun previewPageIndex(
    draft: ReaderSeekDraft,
    chapterId: String,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: SeekTarget?,
): Int? {
    val total = totalPages.coerceAtLeast(1)
    draft.dragTarget?.let { return it.coerceIn(0, total - 1) }
    if (!isPendingPreviewValid(draft.pending, chapterId, currentPage, totalPages, atEndPage, activeSeekTarget)) {
        return null
    }
    return draft.pending?.pageIndex
}

/** Slider position: preview page when present, otherwise the settled page. */
fun value(
    draft: ReaderSeekDraft,
    chapterId: String,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: SeekTarget?,
): Float {
    val preview = previewPageIndex(draft, chapterId, currentPage, totalPages, atEndPage, activeSeekTarget)
    return (preview ?: settledPageIndex(currentPage, totalPages, atEndPage)).toFloat()
}

/**
 * Drops an invalid pending preview. [ReaderSeekDraft.dragTarget] is deliberately never touched:
 * an in-progress drag is always authoritative, even if its pending preview went stale.
 */
fun normalizeDraft(
    draft: ReaderSeekDraft,
    chapterId: String,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: SeekTarget?,
): ReaderSeekDraft {
    if (draft.pending == null) return draft
    return if (isPendingPreviewValid(draft.pending, chapterId, currentPage, totalPages, atEndPage, activeSeekTarget)) {
        draft
    } else {
        draft.copy(pending = null)
    }
}

/**
 * True when [activeSeekTarget] no longer describes an in-flight seek in the current chapter,
 * i.e. the chapter changed, the page index is out of range, or the real page already reached it.
 */
fun shouldClearActiveSeekTarget(
    activeSeekTarget: SeekTarget?,
    chapterId: String,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
): Boolean {
    val active = activeSeekTarget ?: return false
    val total = totalPages.coerceAtLeast(1)
    if (active.chapterId != chapterId) return true
    if (active.pageIndex !in 0 until total) return true
    return active.pageIndex == settledPageIndex(currentPage, totalPages, atEndPage)
}

/**
 * Handles one slider drag callback without committing anything: the new draft only carries the
 * dragged page and discards any older pending preview.
 *
 * [SeekDragUpdate.pageChanged] is measured against the previous drag target when already
 * dragging, otherwise against a still-valid pending preview or the settled page.
 */
fun readerSeekBarDrag(
    draft: ReaderSeekDraft,
    value: Float,
    chapterId: String,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: SeekTarget?,
): SeekDragUpdate {
    val total = totalPages.coerceAtLeast(1)
    val target = snapTarget(value, totalPages)
    val wasDragging = draft.isDragging
    val previousPage = if (wasDragging) {
        draft.dragTarget?.coerceIn(0, total - 1)
            ?: settledPageIndex(currentPage, totalPages, atEndPage)
    } else {
        previewPageIndex(draft, chapterId, currentPage, totalPages, atEndPage, activeSeekTarget)
            ?: settledPageIndex(currentPage, totalPages, atEndPage)
    }
    return SeekDragUpdate(
        draft = ReaderSeekDraft(dragTarget = target, pending = null),
        targetPageIndex = target,
        startedDragging = !wasDragging,
        pageChanged = target != previousPage,
    )
}

/**
 * Handles slider release. Normalizes the draft, resolves the committed page (valid pending preview
 * or drag target, else settled), and returns a stable [SeekTarget] tagged with [chapterId].
 *
 * The new draft clears the drag target and stores [pending] only when the committed page differs
 * from the settled page, so the preview stays visible until the reader catches up. Finishing
 * without ever dragging returns the settled target with `committedTargetChanged == false`.
 */
fun readerSeekBarFinish(
    draft: ReaderSeekDraft,
    chapterId: String,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
    activeSeekTarget: SeekTarget?,
): SeekFinishResult {
    val normalized = normalizeDraft(draft, chapterId, currentPage, totalPages, atEndPage, activeSeekTarget)
    val settled = settledPageIndex(currentPage, totalPages, atEndPage)
    val targetPage = previewPageIndex(
        draft = normalized,
        chapterId = chapterId,
        currentPage = currentPage,
        totalPages = totalPages,
        atEndPage = atEndPage,
        activeSeekTarget = activeSeekTarget,
    ) ?: settled
    val target = SeekTarget(chapterId = chapterId, pageIndex = targetPage)
    val changed = targetPage != settled
    return SeekFinishResult(
        draft = ReaderSeekDraft(
            dragTarget = null,
            pending = target.takeIf { changed },
        ),
        target = target,
        stoppedDragging = normalized.isDragging,
        committedTargetChanged = changed,
    )
}

/**
 * Visible page label. Hidden when [showPageNumber] is false; shows `本话完` only at the final
 * chapter's end marker when no preview is active.
 */
fun pageLabel(
    showPageNumber: Boolean,
    previewPageIndex: Int?,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
): String? {
    if (!showPageNumber) return null
    val total = totalPages.coerceAtLeast(1)
    if (previewPageIndex == null && atEndPage) return "本话完"
    val pageIndex = (previewPageIndex ?: settledPageIndex(currentPage, totalPages, atEndPage))
        .coerceIn(0, total - 1)
    return "第 ${pageIndex + 1} 页 / 共 $total 页"
}

/** Accessibility description; always a page count, never the `本话完` marker. */
fun stateDescription(
    previewPageIndex: Int?,
    currentPage: Int,
    totalPages: Int,
    atEndPage: Boolean,
): String {
    val total = totalPages.coerceAtLeast(1)
    val pageIndex = (previewPageIndex ?: settledPageIndex(currentPage, totalPages, atEndPage))
        .coerceIn(0, total - 1)
    return "第 ${pageIndex + 1} 页，共 $total 页"
}

/**
 * Issues monotonically increasing tokens so a cancelled older seek animation can never clear the
 * active target owned by a newer seek. Valid tokens start at 1; `0` and stale tokens are never
 * current.
 */
class SeekGeneration {
    private val latest = AtomicInteger(0)

    fun begin(): Int = latest.incrementAndGet()

    fun isCurrent(token: Int): Boolean = token > 0 && token == latest.get()
}
