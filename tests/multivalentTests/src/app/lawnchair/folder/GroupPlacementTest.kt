package app.lawnchair.folder

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GroupPlacementTest {

    @Test
    fun fit_growsAcrossFreeCells() {
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 3).span).isEqualTo(GroupPlacement.Span(2, 2))
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 4).span).isEqualTo(GroupPlacement.Span(2, 2))
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 6).span).isEqualTo(GroupPlacement.Span(3, 2))
    }

    @Test
    fun fit_roundsUpWhenItemCountHasNoExactRectangleFactor() {
        // A 1x5 column would hold five exactly; 3x2 is the better area.
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 5).span).isEqualTo(GroupPlacement.Span(3, 2))
    }

    @Test
    fun fit_opensLikeAFolder() {
        val spans = (1..9).map { GroupPlacement.fit(emptySet(), 0, 0, 4, 5, it).span }
        assertThat(spans.map { it.x to it.y })
            .containsExactly(2 to 1, 2 to 1, 2 to 2, 2 to 2, 3 to 2, 3 to 2, 3 to 3, 3 to 3, 3 to 3)
            .inOrder()
    }

    @Test
    fun fit_usesASingleRowOnlyWhenNothingElseFits() {
        // 3x2 is blocked: a taller 2x3 beats the 5x1 row, which would hold five exactly.
        assertThat(GroupPlacement.fit(setOf(2 to 1), 0, 0, 5, 5, 5).span).isEqualTo(GroupPlacement.Span(2, 3))
        // Only one row on the page.
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 5, 1, 5).span).isEqualTo(GroupPlacement.Span(5, 1))
    }

    @Test
    fun fit_stopsAtOccupiedCellsAndTheGridEdge() {
        assertThat(GroupPlacement.fit(setOf(1 to 0), 0, 0, 4, 5, 4).span).isEqualTo(GroupPlacement.Span(1, 4))
        // From the corner it moves up and left.
        assertThat(GroupPlacement.fit(emptySet(), 3, 4, 4, 5, 9))
            .isEqualTo(GroupPlacement.Placement(1, 2, GroupPlacement.Span(3, 3)))
    }

    @Test
    fun fit_takesAColumnUpFromAFullBottomRow() {
        val row = (0..5).map { it to 4 }.toSet()
        assertThat(GroupPlacement.fit(row, 5, 4, 6, 5, 4))
            .isEqualTo(GroupPlacement.Placement(5, 1, GroupPlacement.Span(1, 4)))
    }

    @Test
    fun fit_takesTheMostItCanWhenNothingHoldsEverything() {
        assertThat(GroupPlacement.fit(setOf(0 to 0, 0 to 1), 1, 1, 2, 2, 4))
            .isEqualTo(GroupPlacement.Placement(1, 0, GroupPlacement.Span(1, 2)))
    }

    @Test
    fun fit_theOriginItselfIsFreeAndTheResultIsNeverEmpty() {
        assertThat(GroupPlacement.fit((0..1).flatMap { x -> (0..1).map { x to it } }.toSet(), 0, 0, 2, 2, 4).span).isEqualTo(GroupPlacement.Span(1, 1))
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 0).span).isEqualTo(GroupPlacement.Span(1, 1))
    }

    @Test
    fun firstFree_scansRowsAndReportsAFullPage() {
        assertThat(GroupPlacement.firstFree(setOf(0 to 0, 1 to 0), 3, 2)).isEqualTo(2 to 0)
        assertThat(GroupPlacement.firstFree(setOf(0 to 0, 1 to 0, 2 to 0), 3, 2)).isEqualTo(0 to 1)
        assertThat(GroupPlacement.firstFree(setOf(0 to 0), 1, 1)).isNull()
    }

    @Test
    fun firstFree_reservesSmartspaceColumnsOnTheTopRow() {
        assertThat(GroupPlacement.firstFree(emptySet(), 4, 3, reservedTopRowCells = 2))
            .isEqualTo(2 to 0)
        assertThat(GroupPlacement.firstFree(setOf(2 to 0, 3 to 0), 4, 2, reservedTopRowCells = 2))
            .isEqualTo(0 to 1)
        assertThat(GroupPlacement.firstFree(emptySet(), 2, 2, reservedTopRowCells = 2))
            .isEqualTo(0 to 1)
    }

    @Test
    fun firstFreeOnFirstScreen_usesPersistedOrderInsteadOfScreenId() {
        val placement = GroupPlacement.firstFreeOnFirstScreen(
            screenOrder = listOf(8, 0, 4),
            occupiedByScreen = mapOf(
                8 to setOf(0 to 0),
                0 to emptySet(),
            ),
            gridX = 2,
            gridY = 2,
        )
        assertThat(placement).isEqualTo(8 to (1 to 0))
    }

    @Test
    fun firstFreeOnFirstScreen_doesNotFallBackToLaterPagesWhenFirstIsFull() {
        val placement = GroupPlacement.firstFreeOnFirstScreen(
            screenOrder = listOf(8, 0),
            occupiedByScreen = mapOf(
                8 to setOf(0 to 0, 1 to 0, 0 to 1, 1 to 1),
                0 to emptySet(),
            ),
            gridX = 2,
            gridY = 2,
        )
        assertThat(placement).isNull()
    }
}
