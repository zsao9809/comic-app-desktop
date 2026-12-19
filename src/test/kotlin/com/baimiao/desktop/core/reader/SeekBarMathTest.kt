package com.baimiao.desktop.core.reader

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeekBarMathTest {
    private val ch1 = "chapter-1"
    private val ch2 = "chapter-2"

    @Test
    fun `slider steps are discrete per page and zero for small chapters`() {
        assertEquals(0, readerSeekBarSteps(1))
        assertEquals(0, readerSeekBarSteps(2))
        assertEquals(1, readerSeekBarSteps(3))
        assertEquals(8, readerSeekBarSteps(10))
        assertEquals(0, readerSeekBarSteps(0))
        assertEquals(0, readerSeekBarSteps(-5))
    }

    @Test
    fun `snap target rounds and clamps to the chapter range`() {
        assertEquals(0, snapTarget(0.2f, 5))
        assertEquals(1, snapTarget(0.8f, 5))
        assertEquals(3, snapTarget(3.2f, 5))
        assertEquals(4, snapTarget(99f, 5))
        assertEquals(0, snapTarget(-1f, 5))
        assertEquals(0, snapTarget(0.7f, 1))
        assertEquals(0, snapTarget(5f, 0))
        assertEquals(1, snapTarget(0.51f, 2))
        assertEquals(0, snapTarget(0.49f, 2))
        assertEquals(0, snapTarget(Float.NaN, 5))
        assertEquals(4, snapTarget(Float.POSITIVE_INFINITY, 5))
        assertEquals(0, snapTarget(Float.NEGATIVE_INFINITY, 5))
    }

    @Test
    fun `settled page index respects the end marker and clamps to range`() {
        assertEquals(2, settledPageIndex(currentPage = 2, totalPages = 5, atEndPage = false))
        assertEquals(4, settledPageIndex(currentPage = 2, totalPages = 5, atEndPage = true))
        assertEquals(4, settledPageIndex(currentPage = 9, totalPages = 5, atEndPage = false))
        assertEquals(0, settledPageIndex(currentPage = -1, totalPages = 5, atEndPage = false))
        assertEquals(0, settledPageIndex(currentPage = 0, totalPages = 0, atEndPage = false))
        assertEquals(0, settledPageIndex(currentPage = 5, totalPages = 0, atEndPage = true))
        assertEquals(0, settledPageIndex(currentPage = 3, totalPages = -2, atEndPage = false))
    }

    @Test
    fun `dragging previews pages without committing or moving the settled page`() {
        val update = readerSeekBarDrag(
            draft = ReaderSeekDraft(),
            value = 2.2f,
            chapterId = ch1,
            currentPage = 1,
            totalPages = 6,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(update.startedDragging)
        assertTrue(update.pageChanged)
        assertEquals(2, update.targetPageIndex)
        assertEquals(ReaderSeekDraft(dragTarget = 2, pending = null), update.draft)
        assertTrue(update.draft.isDragging)
        assertNull(update.draft.pending)
        assertEquals(1, settledPageIndex(currentPage = 1, totalPages = 6, atEndPage = false))

        val preview = previewPageIndex(update.draft, ch1, currentPage = 1, totalPages = 6, atEndPage = false, activeSeekTarget = null)
        assertEquals(2, preview)
        assertEquals(2f, value(update.draft, ch1, currentPage = 1, totalPages = 6, atEndPage = false, activeSeekTarget = null), 0f)
        assertEquals("第 3 页 / 共 6 页", pageLabel(true, preview, currentPage = 1, totalPages = 6, atEndPage = false))
        assertEquals("第 3 页，共 6 页", stateDescription(preview, currentPage = 1, totalPages = 6, atEndPage = false))
    }

    @Test
    fun `drag callbacks tick once per snapped page change and ignore repeats`() {
        val start = readerSeekBarDrag(
            draft = ReaderSeekDraft(),
            value = 1f,
            chapterId = ch1,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(start.startedDragging)
        assertFalse(start.pageChanged)
        assertEquals(1, start.targetPageIndex)

        val jump = readerSeekBarDrag(
            draft = start.draft,
            value = 4f,
            chapterId = ch1,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(jump.startedDragging)
        assertTrue(jump.pageChanged)
        assertEquals(4, jump.targetPageIndex)

        val hold = readerSeekBarDrag(
            draft = jump.draft,
            value = 3.7f,
            chapterId = ch1,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(hold.startedDragging)
        assertFalse(hold.pageChanged)
        assertEquals(4, hold.targetPageIndex)

        val back = readerSeekBarDrag(
            draft = hold.draft,
            value = 2.4f,
            chapterId = ch1,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(back.startedDragging)
        assertTrue(back.pageChanged)
        assertEquals(2, back.targetPageIndex)
    }

    @Test
    fun `rapid drag emits one start and one change per snapped page transition`() {
        var draft = ReaderSeekDraft()
        var starts = 0
        var ticks = 0
        val values = listOf(0.1f, 0.2f, 1.1f, 1.2f, 3.2f, 3.4f, 2.2f, 2.1f)

        for (dragValue in values) {
            val update = readerSeekBarDrag(
                draft = draft,
                value = dragValue,
                chapterId = ch1,
                currentPage = 0,
                totalPages = 5,
                atEndPage = false,
                activeSeekTarget = null,
            )
            draft = update.draft
            if (update.startedDragging) starts++
            if (update.pageChanged) ticks++
        }

        assertEquals(1, starts)
        assertEquals(3, ticks)

        val finish = readerSeekBarFinish(
            draft = draft,
            chapterId = ch1,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(finish.stoppedDragging)
        assertEquals(2, finish.target.pageIndex)
    }

    @Test
    fun `drag clamps out of range slider values`() {
        val high = readerSeekBarDrag(ReaderSeekDraft(), 99f, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null)
        assertEquals(4, high.targetPageIndex)
        assertTrue(high.pageChanged)
        assertEquals(ReaderSeekDraft(dragTarget = 4), high.draft)

        val low = readerSeekBarDrag(ReaderSeekDraft(), -5f, ch1, currentPage = 4, totalPages = 5, atEndPage = false, activeSeekTarget = null)
        assertEquals(0, low.targetPageIndex)
        assertTrue(low.pageChanged)
        assertEquals(ReaderSeekDraft(dragTarget = 0), low.draft)

        val singlePage = readerSeekBarDrag(ReaderSeekDraft(), 99f, ch1, currentPage = 0, totalPages = 1, atEndPage = false, activeSeekTarget = null)
        assertEquals(0, singlePage.targetPageIndex)
        assertFalse(singlePage.pageChanged)
        assertTrue(singlePage.startedDragging)
    }

    @Test
    fun `finish after dragging commits a stable chapter target and keeps pending preview`() {
        val result = readerSeekBarFinish(
            draft = ReaderSeekDraft(dragTarget = 4),
            chapterId = ch1,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(result.stoppedDragging)
        assertTrue(result.committedTargetChanged)
        assertEquals(SeekTarget(chapterId = ch1, pageIndex = 4), result.target)
        assertEquals(ch1, result.target.chapterId)
        assertEquals(4, result.target.pageIndex)
        assertEquals(ReaderSeekDraft(dragTarget = null, pending = SeekTarget(ch1, 4)), result.draft)
        assertFalse(result.draft.isDragging)

        // Still moving through intermediate pages: keep showing the pending target while active.
        val pendingDraft = result.draft
        val active = result.target
        assertEquals(ch1, active.chapterId)
        assertEquals(4, previewPageIndex(pendingDraft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = active))
        assertEquals(4f, value(pendingDraft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = active), 0f)
        assertEquals(
            "第 5 页 / 共 5 页",
            pageLabel(
                showPageNumber = true,
                previewPageIndex = previewPageIndex(pendingDraft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = active),
                currentPage = 1,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertEquals(
            "第 5 页，共 5 页",
            stateDescription(
                previewPageIndex = previewPageIndex(pendingDraft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = active),
                currentPage = 1,
                totalPages = 5,
                atEndPage = false,
            ),
        )
        assertEquals(4, previewPageIndex(pendingDraft, ch1, currentPage = 2, totalPages = 5, atEndPage = false, activeSeekTarget = active))
        assertEquals(pendingDraft, normalizeDraft(pendingDraft, ch1, currentPage = 2, totalPages = 5, atEndPage = false, activeSeekTarget = active))
        assertFalse(shouldClearActiveSeekTarget(active, ch1, currentPage = 2, totalPages = 5, atEndPage = false))

        // Reaching the target clears the preview even before the active target is reset.
        assertNull(previewPageIndex(pendingDraft, ch1, currentPage = 4, totalPages = 5, atEndPage = false, activeSeekTarget = active))
        assertEquals(ReaderSeekDraft(), normalizeDraft(pendingDraft, ch1, currentPage = 4, totalPages = 5, atEndPage = false, activeSeekTarget = active))
        assertTrue(shouldClearActiveSeekTarget(active, ch1, currentPage = 4, totalPages = 5, atEndPage = false))
        assertEquals(4f, value(pendingDraft, ch1, currentPage = 4, totalPages = 5, atEndPage = false, activeSeekTarget = active), 0f)

        // Once the active target is cleared while the page is still old, pending preview is stale.
        assertNull(previewPageIndex(pendingDraft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = null))
        assertEquals(ReaderSeekDraft(), normalizeDraft(pendingDraft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = null))
    }

    @Test
    fun `finish without dragging commits the settled page and signals no change`() {
        val result = readerSeekBarFinish(
            draft = ReaderSeekDraft(),
            chapterId = ch1,
            currentPage = 2,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(result.stoppedDragging)
        assertFalse(result.committedTargetChanged)
        assertEquals(SeekTarget(ch1, 2), result.target)
        assertEquals(ReaderSeekDraft(), result.draft)

        val atEnd = readerSeekBarFinish(
            draft = ReaderSeekDraft(),
            chapterId = ch1,
            currentPage = 0,
            totalPages = 5,
            atEndPage = true,
            activeSeekTarget = null,
        )
        assertFalse(atEnd.stoppedDragging)
        assertFalse(atEnd.committedTargetChanged)
        assertEquals(SeekTarget(ch1, 4), atEnd.target)
        assertEquals(ReaderSeekDraft(), atEnd.draft)

        assertEquals(
            "本话完",
            pageLabel(true, null, currentPage = 4, totalPages = 5, atEndPage = true),
        )
    }

    @Test
    fun `finish after dragging back to the settled page clears pending but reports stopped dragging`() {
        val result = readerSeekBarFinish(
            draft = ReaderSeekDraft(dragTarget = 2),
            chapterId = ch1,
            currentPage = 2,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(result.stoppedDragging)
        assertFalse(result.committedTargetChanged)
        assertEquals(SeekTarget(ch1, 2), result.target)
        assertEquals(ReaderSeekDraft(), result.draft)
    }

    @Test
    fun `finish at final chapter end handles the end marker and dragging backwards`() {
        // Dragging to the last page at the end marker equals settled: no pending preview.
        val toEnd = readerSeekBarFinish(
            draft = ReaderSeekDraft(dragTarget = 4),
            chapterId = ch1,
            currentPage = 4,
            totalPages = 5,
            atEndPage = true,
            activeSeekTarget = null,
        )
        assertEquals(SeekTarget(ch1, 4), toEnd.target)
        assertTrue(toEnd.stoppedDragging)
        assertFalse(toEnd.committedTargetChanged)
        assertNull(toEnd.draft.pending)
        assertNull(previewPageIndex(toEnd.draft, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = null))
        assertEquals("本话完", pageLabel(true, null, currentPage = 4, totalPages = 5, atEndPage = true))
        assertEquals("第 5 页，共 5 页", stateDescription(null, currentPage = 4, totalPages = 5, atEndPage = true))

        // Dragging from the end marker to an earlier page previews that page while settled is the end.
        val backwards = readerSeekBarFinish(
            draft = ReaderSeekDraft(dragTarget = 1),
            chapterId = ch1,
            currentPage = 4,
            totalPages = 5,
            atEndPage = true,
            activeSeekTarget = null,
        )
        assertEquals(SeekTarget(ch1, 1), backwards.target)
        assertTrue(backwards.stoppedDragging)
        assertTrue(backwards.committedTargetChanged)
        assertEquals(ReaderSeekDraft(pending = SeekTarget(ch1, 1)), backwards.draft)

        val active = backwards.target
        assertEquals(1, previewPageIndex(backwards.draft, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = active))
        assertEquals(1f, value(backwards.draft, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = active), 0f)
        assertEquals(
            "第 2 页 / 共 5 页",
            pageLabel(
                true,
                previewPageIndex(backwards.draft, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = active),
                currentPage = 4,
                totalPages = 5,
                atEndPage = true,
            ),
        )
        assertEquals("第 2 页，共 5 页", stateDescription(1, currentPage = 4, totalPages = 5, atEndPage = true))
        assertEquals(backwards.draft, normalizeDraft(backwards.draft, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = active))
        assertFalse(shouldClearActiveSeekTarget(active, ch1, currentPage = 4, totalPages = 5, atEndPage = true))

        // Arriving at page 1 (end marker no longer visible) makes it the settled page: preview
        // and pending clear and the target is done.
        assertTrue(shouldClearActiveSeekTarget(active, ch1, currentPage = 1, totalPages = 5, atEndPage = false))
        assertNull(previewPageIndex(backwards.draft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = active))
        assertEquals(ReaderSeekDraft(), normalizeDraft(backwards.draft, ch1, currentPage = 1, totalPages = 5, atEndPage = false, activeSeekTarget = active))
        assertEquals("第 2 页 / 共 5 页", pageLabel(true, null, currentPage = 1, totalPages = 5, atEndPage = false))

        // Back at the end marker with no preview, the label is the end marker again.
        assertNull(previewPageIndex(ReaderSeekDraft(), ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = null))
        assertEquals("本话完", pageLabel(true, null, currentPage = 4, totalPages = 5, atEndPage = true))
    }

    @Test
    fun `pending preview overrides the end marker and clears when it equals the settled end page`() {
        val pendingEarlier = ReaderSeekDraft(pending = SeekTarget(ch1, 1))
        assertEquals(1, previewPageIndex(pendingEarlier, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = SeekTarget(ch1, 1)))
        assertEquals(pendingEarlier, normalizeDraft(pendingEarlier, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = SeekTarget(ch1, 1)))

        val pendingLast = ReaderSeekDraft(pending = SeekTarget(ch1, 4))
        assertNull(previewPageIndex(pendingLast, ch1, currentPage = 0, totalPages = 5, atEndPage = true, activeSeekTarget = SeekTarget(ch1, 4)))
        assertEquals(ReaderSeekDraft(), normalizeDraft(pendingLast, ch1, currentPage = 0, totalPages = 5, atEndPage = true, activeSeekTarget = SeekTarget(ch1, 4)))
    }

    @Test
    fun `pending preview normalizes away for inactive mismatched out of range or settled targets`() {
        val pending = SeekTarget(ch1, 3)
        val draft = ReaderSeekDraft(pending = pending)

        // Valid while active, same chapter, in range, and different from settled.
        assertEquals(3, previewPageIndex(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = pending))
        assertEquals(3f, value(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = pending), 0f)
        assertEquals(draft, normalizeDraft(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = pending))

        // No active seek animation owns it.
        assertNull(previewPageIndex(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null))
        assertEquals(ReaderSeekDraft(), normalizeDraft(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null))
        assertEquals(0f, value(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null), 0f)

        // Active target differs.
        val otherPage = SeekTarget(ch1, 4)
        assertNull(previewPageIndex(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = otherPage))
        assertEquals(ReaderSeekDraft(), normalizeDraft(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = otherPage))

        // Active target belongs to another chapter.
        val otherChapter = SeekTarget(ch2, 3)
        assertNull(previewPageIndex(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = otherChapter))
        assertEquals(ReaderSeekDraft(), normalizeDraft(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = otherChapter))

        // The reader switched chapters while both pending and active still carry the old id.
        assertNull(previewPageIndex(draft, ch2, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = pending))
        assertEquals(ReaderSeekDraft(), normalizeDraft(draft, ch2, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = pending))

        // Page count shrank so the pending index is out of range.
        assertNull(previewPageIndex(draft, ch1, currentPage = 0, totalPages = 3, atEndPage = false, activeSeekTarget = pending))
        assertEquals(ReaderSeekDraft(), normalizeDraft(draft, ch1, currentPage = 0, totalPages = 3, atEndPage = false, activeSeekTarget = pending))

        // Negative pending index.
        val negative = ReaderSeekDraft(pending = SeekTarget(ch1, -1))
        assertNull(previewPageIndex(negative, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = SeekTarget(ch1, -1)))
        assertEquals(ReaderSeekDraft(), normalizeDraft(negative, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = SeekTarget(ch1, -1)))

        // Real page already reached the pending index.
        assertNull(previewPageIndex(draft, ch1, currentPage = 3, totalPages = 5, atEndPage = false, activeSeekTarget = pending))
        assertEquals(ReaderSeekDraft(), normalizeDraft(draft, ch1, currentPage = 3, totalPages = 5, atEndPage = false, activeSeekTarget = pending))
        assertEquals(draft, normalizeDraft(draft, ch1, currentPage = 2, totalPages = 5, atEndPage = false, activeSeekTarget = pending))
    }

    @Test
    fun `normalizeDraft never clears an active drag target`() {
        val draggingWithStalePending = ReaderSeekDraft(dragTarget = 2, pending = SeekTarget(ch2, 3))
        assertEquals(
            ReaderSeekDraft(dragTarget = 2, pending = null),
            normalizeDraft(draggingWithStalePending, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null),
        )
        assertEquals(
            ReaderSeekDraft(dragTarget = 2, pending = null),
            normalizeDraft(draggingWithStalePending, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = SeekTarget(ch1, 3)),
        )
        // While dragging, the drag target still wins for preview and value.
        assertEquals(2, previewPageIndex(draggingWithStalePending, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null))
        assertEquals(2f, value(draggingWithStalePending, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null), 0f)
        assertEquals(2, previewPageIndex(draggingWithStalePending, ch1, currentPage = 4, totalPages = 5, atEndPage = true, activeSeekTarget = null))

        val validPending = SeekTarget(ch1, 3)
        val draggingWithValidPending = ReaderSeekDraft(dragTarget = 2, pending = validPending)
        assertEquals(
            draggingWithValidPending,
            normalizeDraft(draggingWithValidPending, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = validPending),
        )
        assertEquals(2, previewPageIndex(draggingWithValidPending, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = validPending))
    }

    @Test
    fun `preview clamps drag targets and plain value uses the settled page`() {
        assertEquals(4, previewPageIndex(ReaderSeekDraft(dragTarget = 99), ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null))
        assertEquals(0, previewPageIndex(ReaderSeekDraft(dragTarget = -3), ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = null))
        // While dragging, the drag target overrides the end-of-chapter settled page.
        assertEquals(2, previewPageIndex(ReaderSeekDraft(dragTarget = 2), ch1, currentPage = 0, totalPages = 5, atEndPage = true, activeSeekTarget = null))

        assertEquals(2f, value(ReaderSeekDraft(), ch1, currentPage = 2, totalPages = 5, atEndPage = false, activeSeekTarget = null), 0f)
        assertEquals(4f, value(ReaderSeekDraft(), ch1, currentPage = 1, totalPages = 5, atEndPage = true, activeSeekTarget = null), 0f)
        assertEquals(2f, value(ReaderSeekDraft(dragTarget = 2), ch1, currentPage = 0, totalPages = 5, atEndPage = true, activeSeekTarget = null), 0f)
        assertEquals(0f, value(ReaderSeekDraft(), ch1, currentPage = 0, totalPages = 0, atEndPage = false, activeSeekTarget = null), 0f)
    }

    @Test
    fun `new drag discards the old pending preview and measures change against it`() {
        val pending = SeekTarget(ch1, 3)
        val draft = ReaderSeekDraft(pending = pending)

        val samePage = readerSeekBarDrag(
            draft = draft,
            value = 3f,
            chapterId = ch1,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = pending,
        )
        assertTrue(samePage.startedDragging)
        assertFalse(samePage.pageChanged)
        assertEquals(3, samePage.targetPageIndex)
        assertEquals(ReaderSeekDraft(dragTarget = 3, pending = null), samePage.draft)
        assertNull(samePage.draft.pending)

        val moveAway = readerSeekBarDrag(
            draft = draft,
            value = 4f,
            chapterId = ch1,
            currentPage = 1,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = pending,
        )
        assertTrue(moveAway.startedDragging)
        assertTrue(moveAway.pageChanged)
        assertEquals(4, moveAway.targetPageIndex)
        assertEquals(ReaderSeekDraft(dragTarget = 4, pending = null), moveAway.draft)

        // Already dragging: baseline is the previous drag target.
        val hold = readerSeekBarDrag(
            draft = ReaderSeekDraft(dragTarget = 4),
            value = 3.8f,
            chapterId = ch1,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(hold.startedDragging)
        assertFalse(hold.pageChanged)
        assertEquals(4, hold.targetPageIndex)

        val moved = readerSeekBarDrag(
            draft = hold.draft,
            value = 1.2f,
            chapterId = ch1,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertFalse(moved.startedDragging)
        assertTrue(moved.pageChanged)
        assertEquals(1, moved.targetPageIndex)
    }

    @Test
    fun `stale pending is not used as the drag baseline`() {
        val stale = ReaderSeekDraft(pending = SeekTarget(ch1, 3))
        val drag = readerSeekBarDrag(
            draft = stale,
            value = 0.4f,
            chapterId = ch1,
            currentPage = 0,
            totalPages = 5,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertTrue(drag.startedDragging)
        assertFalse(drag.pageChanged)
        assertEquals(0, drag.targetPageIndex)
        assertEquals(ReaderSeekDraft(dragTarget = 0, pending = null), drag.draft)
    }

    @Test
    fun `changing chapter invalidates pending preview and active target`() {
        val target = SeekTarget(ch1, 3)
        val draft = ReaderSeekDraft(pending = target)

        assertEquals(3, previewPageIndex(draft, ch1, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = target))
        assertFalse(shouldClearActiveSeekTarget(target, ch1, currentPage = 0, totalPages = 5, atEndPage = false))

        // Chapter switched: the old chapter target must not preview or stay active in ch2.
        assertTrue(shouldClearActiveSeekTarget(target, ch2, currentPage = 0, totalPages = 5, atEndPage = false))
        assertNull(previewPageIndex(draft, ch2, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = target))
        assertEquals(ReaderSeekDraft(), normalizeDraft(draft, ch2, currentPage = 0, totalPages = 5, atEndPage = false, activeSeekTarget = target))

        // A fresh pending target in the new chapter is independent thanks to the chapter id.
        val newTarget = SeekTarget(ch2, 2)
        val newDraft = readerSeekBarFinish(
            draft = ReaderSeekDraft(dragTarget = 2),
            chapterId = ch2,
            currentPage = 0,
            totalPages = 4,
            atEndPage = false,
            activeSeekTarget = null,
        )
        assertEquals(SeekTarget(ch2, 2), newDraft.target)
        assertEquals(ReaderSeekDraft(pending = newTarget), newDraft.draft)
        assertEquals(2, previewPageIndex(newDraft.draft, ch2, currentPage = 0, totalPages = 4, atEndPage = false, activeSeekTarget = newTarget))
        assertNull(previewPageIndex(newDraft.draft, ch1, currentPage = 0, totalPages = 4, atEndPage = false, activeSeekTarget = newTarget))
    }

    @Test
    fun `shouldClearActiveSeekTarget reports reached out of range or foreign chapter targets`() {
        assertFalse(shouldClearActiveSeekTarget(null, ch1, currentPage = 0, totalPages = 5, atEndPage = false))
        assertFalse(shouldClearActiveSeekTarget(SeekTarget(ch1, 2), ch1, currentPage = 0, totalPages = 5, atEndPage = false))
        assertTrue(shouldClearActiveSeekTarget(SeekTarget(ch1, 2), ch1, currentPage = 2, totalPages = 5, atEndPage = false))
        assertTrue(shouldClearActiveSeekTarget(SeekTarget(ch1, 5), ch1, currentPage = 0, totalPages = 5, atEndPage = false))
        assertTrue(shouldClearActiveSeekTarget(SeekTarget(ch1, -1), ch1, currentPage = 0, totalPages = 5, atEndPage = false))
        assertTrue(shouldClearActiveSeekTarget(SeekTarget(ch2, 2), ch1, currentPage = 0, totalPages = 5, atEndPage = false))

        // At the final chapter end marker, the settled page is the last page.
        assertFalse(shouldClearActiveSeekTarget(SeekTarget(ch1, 1), ch1, currentPage = 4, totalPages = 5, atEndPage = true))
        assertTrue(shouldClearActiveSeekTarget(SeekTarget(ch1, 4), ch1, currentPage = 1, totalPages = 5, atEndPage = true))

        // Zero total pages behaves like a single-page chapter.
        assertTrue(shouldClearActiveSeekTarget(SeekTarget(ch1, 0), ch1, currentPage = 0, totalPages = 0, atEndPage = false))
        assertTrue(shouldClearActiveSeekTarget(SeekTarget(ch1, 1), ch1, currentPage = 0, totalPages = 0, atEndPage = false))
    }

    @Test
    fun `page label formats pages hides when disabled and shows the end marker only when settled`() {
        assertNull(pageLabel(showPageNumber = false, previewPageIndex = 1, currentPage = 2, totalPages = 3, atEndPage = true))
        assertNull(pageLabel(showPageNumber = false, previewPageIndex = null, currentPage = 0, totalPages = 3, atEndPage = false))

        assertEquals("第 1 页 / 共 3 页", pageLabel(showPageNumber = true, previewPageIndex = null, currentPage = 0, totalPages = 3, atEndPage = false))
        assertEquals("本话完", pageLabel(showPageNumber = true, previewPageIndex = null, currentPage = 2, totalPages = 3, atEndPage = true))
        assertEquals("第 2 页 / 共 3 页", pageLabel(showPageNumber = true, previewPageIndex = 1, currentPage = 2, totalPages = 3, atEndPage = true))
        assertEquals("第 3 页 / 共 3 页", pageLabel(showPageNumber = true, previewPageIndex = null, currentPage = 2, totalPages = 3, atEndPage = false))

        // Out-of-range previews and current pages are clamped; totals are at least 1.
        assertEquals("第 5 页 / 共 5 页", pageLabel(showPageNumber = true, previewPageIndex = 99, currentPage = 0, totalPages = 5, atEndPage = false))
        assertEquals("第 1 页 / 共 5 页", pageLabel(showPageNumber = true, previewPageIndex = -2, currentPage = 0, totalPages = 5, atEndPage = false))
        assertEquals("第 5 页 / 共 5 页", pageLabel(showPageNumber = true, previewPageIndex = null, currentPage = 9, totalPages = 5, atEndPage = false))
        assertEquals("第 1 页 / 共 1 页", pageLabel(showPageNumber = true, previewPageIndex = null, currentPage = 0, totalPages = 0, atEndPage = false))
        assertEquals("本话完", pageLabel(showPageNumber = true, previewPageIndex = null, currentPage = 0, totalPages = 0, atEndPage = true))
    }

    @Test
    fun `state description always reports a page count even at the end marker`() {
        assertEquals("第 2 页，共 3 页", stateDescription(previewPageIndex = 1, currentPage = 2, totalPages = 3, atEndPage = true))
        assertEquals("第 3 页，共 3 页", stateDescription(previewPageIndex = null, currentPage = 2, totalPages = 3, atEndPage = true))
        assertEquals("第 1 页，共 3 页", stateDescription(previewPageIndex = null, currentPage = 0, totalPages = 3, atEndPage = false))
        assertEquals("第 3 页，共 3 页", stateDescription(previewPageIndex = 99, currentPage = 0, totalPages = 3, atEndPage = false))
        assertEquals("第 1 页，共 3 页", stateDescription(previewPageIndex = -4, currentPage = 0, totalPages = 3, atEndPage = false))
        assertEquals("第 1 页，共 1 页", stateDescription(previewPageIndex = null, currentPage = 0, totalPages = 0, atEndPage = false))
        assertEquals("第 1 页，共 1 页", stateDescription(previewPageIndex = null, currentPage = 0, totalPages = -1, atEndPage = true))
        assertEquals("第 2 页，共 4 页", stateDescription(previewPageIndex = 1, currentPage = 0, totalPages = 4, atEndPage = false))
    }

    @Test
    fun `seek generation issues monotonic tokens and only the latest is current`() {
        val generation = SeekGeneration()
        assertFalse(generation.isCurrent(0))
        assertFalse(generation.isCurrent(1))

        val first = generation.begin()
        assertEquals(1, first)
        assertTrue(generation.isCurrent(first))

        val second = generation.begin()
        assertEquals(second, first + 1)
        assertFalse(generation.isCurrent(first))
        assertTrue(generation.isCurrent(second))

        val third = generation.begin()
        assertEquals(third, second + 1)
        assertTrue(generation.isCurrent(third))
        assertFalse(generation.isCurrent(second))
        assertFalse(generation.isCurrent(first))
        assertFalse(generation.isCurrent(0))
        assertFalse(generation.isCurrent(-1))
        assertFalse(generation.isCurrent(999))
    }
}
