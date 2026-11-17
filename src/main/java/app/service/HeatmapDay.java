package app.service;

import java.time.LocalDate;

/** @param level -1 when nothing was scheduled, otherwise 0 (none done) to 4 (all done) */
public record HeatmapDay(LocalDate date, int scheduled, int completed, int level) {

    public static int level(int scheduled, int completed) {
        if (scheduled == 0) {
            return -1;
        }
        if (completed >= scheduled) {
            return 4;
        }
        double rate = (double) completed / scheduled;
        return rate == 0 ? 0 : rate <= 0.25 ? 1 : rate <= 0.5 ? 2 : 3;
    }
}
