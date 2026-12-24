package app.lawnchair.folder

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class GroupPlacementTest {

    @Test
    fun fit_growsAcrossFreeCells() {
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 4)).isEqualTo(GroupPlacement.Span(4, 1))
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 6)).isEqualTo(GroupPlacement.Span(3, 2))
    }

    @Test
    fun fit_roundsUpWhenItemCountHasNoExactRectangleFactor() {
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 5))
            .isEqualTo(GroupPlacement.Span(3, 2))
    }

    @Test
    fun fit_stopsAtOccupiedCellsAndTheGridEdge() {
        assertThat(GroupPlacement.fit(setOf(1 to 0), 0, 0, 4, 5, 4)).isEqualTo(GroupPlacement.Span(1, 4))
        assertThat(GroupPlacement.fit(emptySet(), 3, 4, 4, 5, 9)).isEqualTo(GroupPlacement.Span(1, 1))
    }

    @Test
    fun fit_theOriginItselfIsFreeAndTheResultIsNeverEmpty() {
        assertThat(GroupPlacement.fit(setOf(0 to 0, 1 to 0, 0 to 1), 0, 0, 4, 5, 4)).isEqualTo(GroupPlacement.Span(1, 1))
        assertThat(GroupPlacement.fit(emptySet(), 0, 0, 4, 5, 0)).isEqualTo(GroupPlacement.Span(1, 1))
    }

    @Test
    fun firstFree_scansRowsAndReportsAFullPage() {
        assertThat(GroupPlacement.firstFree(setOf(0 to 0, 1 to 0), 3, 2)).isEqualTo(2 to 0)
        assertThat(GroupPlacement.firstFree(setOf(0 to 0, 1 to 0, 2 to 0), 3, 2)).isEqualTo(0 to 1)
        assertThat(GroupPlacement.firstFree(setOf(0 to 0), 1, 1)).isNull()
    }
}
