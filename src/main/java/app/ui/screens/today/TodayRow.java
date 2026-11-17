package app.ui.screens.today;

import app.domain.CategoryId;
import app.service.AgendaItem;
import java.time.Duration;

/** One row of the Today list: a category header or an occurrence. */
public sealed interface TodayRow {

    /** @param categoryId null for the "No Category" group */
    record Group(CategoryId categoryId, String name, String color, int total, int done) implements TodayRow {
    }

    /**
     * @param tracked time tracked on this task during the shown day
     * @param color   the category color, or null
     * @param running whether this task's timer is running
     */
    record Item(AgendaItem item, Duration tracked, String color, boolean running) implements TodayRow {

        public CategoryId categoryId() {
            return item.task().categoryId();
        }
    }
}
