package app.ui.screens.week;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Places overlapping time blocks side by side, like a calendar day view. Blocks that overlap
 * (directly or through a chain) form a cluster; each block takes the leftmost column free at its
 * start, and every block in a cluster shares the cluster's column count so widths line up.
 */
public final class BlockLayout {

    /** Half-open minute range {@code [start, end)}. */
    public record Interval(int start, int end) {
    }

    public record Slot(int column, int columns) {
    }

    private BlockLayout() {
    }

    /** @return one slot per interval, in input order */
    public static List<Slot> assign(List<Interval> intervals) {
        int n = intervals.size();
        Integer[] order = new Integer[n];
        for (int i = 0; i < n; i++) {
            order[i] = i;
        }
        java.util.Arrays.sort(order, Comparator.<Integer>comparingInt(i -> intervals.get(i).start())
                .thenComparing(i -> -end(intervals.get(i))));

        int[] column = new int[n];
        int[] columns = new int[n];
        List<Integer> cluster = new ArrayList<>();
        List<Integer> columnEnds = new ArrayList<>();
        int clusterEnd = Integer.MIN_VALUE;

        for (int index : order) {
            Interval interval = intervals.get(index);
            if (interval.start() >= clusterEnd && !cluster.isEmpty()) {
                close(cluster, columnEnds.size(), columns);
                cluster.clear();
                columnEnds.clear();
            }
            int free = -1;
            for (int c = 0; c < columnEnds.size(); c++) {
                if (columnEnds.get(c) <= interval.start()) {
                    free = c;
                    break;
                }
            }
            if (free < 0) {
                free = columnEnds.size();
                columnEnds.add(end(interval));
            } else {
                columnEnds.set(free, end(interval));
            }
            column[index] = free;
            cluster.add(index);
            clusterEnd = Math.max(cluster.size() == 1 ? Integer.MIN_VALUE : clusterEnd, end(interval));
        }
        close(cluster, columnEnds.size(), columns);

        List<Slot> slots = new ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            slots.add(new Slot(column[i], columns[i]));
        }
        return slots;
    }

    private static void close(List<Integer> cluster, int width, int[] columns) {
        for (int index : cluster) {
            columns[index] = width;
        }
    }

    /** Zero-length blocks still occupy a minute so they are visible and laid out. */
    private static int end(Interval interval) {
        return Math.max(interval.end(), interval.start() + 1);
    }
}
