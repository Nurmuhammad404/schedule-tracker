package app.ui.screens.week;

import static org.assertj.core.api.Assertions.assertThat;

import app.ui.screens.week.BlockLayout.Interval;
import app.ui.screens.week.BlockLayout.Slot;
import java.util.List;
import org.junit.jupiter.api.Test;

class BlockLayoutTest {

    @Test
    void separateBlocksTakeTheFullWidth() {
        assertThat(BlockLayout.assign(List.of(new Interval(60, 120), new Interval(120, 180))))
                .containsExactly(new Slot(0, 1), new Slot(0, 1));
    }

    @Test
    void overlappingBlocksSitSideBySide() {
        assertThat(BlockLayout.assign(List.of(new Interval(60, 180), new Interval(90, 120))))
                .containsExactly(new Slot(0, 2), new Slot(1, 2));
    }

    @Test
    void chainedOverlapsShareOneColumnCountAndReuseFreedColumns() {
        // A 9-11, B 10-12, C 11:30-13: A and C never overlap but are chained through B.
        List<Slot> slots = BlockLayout.assign(List.of(
                new Interval(540, 660), new Interval(600, 720), new Interval(690, 780), new Interval(900, 960)));

        assertThat(slots).containsExactly(new Slot(0, 2), new Slot(1, 2), new Slot(0, 2), new Slot(0, 1));
    }

    @Test
    void inputOrderDoesNotMatterAndLongerBlocksGoLeft() {
        assertThat(BlockLayout.assign(List.of(new Interval(60, 90), new Interval(60, 240), new Interval(70, 80))))
                .containsExactly(new Slot(1, 3), new Slot(0, 3), new Slot(2, 3));
    }

    @Test
    void zeroLengthBlocksStillOccupyAColumn() {
        assertThat(BlockLayout.assign(List.of(new Interval(60, 60), new Interval(60, 90))))
                .containsExactly(new Slot(1, 2), new Slot(0, 2));
    }

    @Test
    void emptyInput() {
        assertThat(BlockLayout.assign(List.of())).isEmpty();
    }
}
