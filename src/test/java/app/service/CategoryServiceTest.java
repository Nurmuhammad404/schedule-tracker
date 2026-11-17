package app.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.repository.ConstraintViolationException;
import app.repository.EntityNotFoundException;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class CategoryServiceTest {

    private final ServiceFixture f = new ServiceFixture();

    @Test
    void createRejectsDuplicateNamesIgnoringCase() {
        f.categories.create(new CategoryDraft("Health", "#34C759", 0));

        assertThatThrownBy(() -> f.categories.create(new CategoryDraft("health", "#000000", 0)))
                .isInstanceOf(ConstraintViolationException.class);
        assertThat(f.dataEvents()).containsExactly(DataChanged.CATEGORIES);
    }

    @Test
    void archivingHidesFromDefaultList() {
        Category work = f.categories.create(new CategoryDraft("Work", "#007AFF", 0));

        f.categories.setArchived(work.id(), true);

        assertThat(f.categories.findAll(false)).isEmpty();
        assertThat(f.categories.findAll(true)).singleElement().extracting(Category::archived).isEqualTo(true);
    }

    @Test
    void deleteUncategorizesTasksAndNotifiesTaskViews() {
        Category health = f.categories.create(new CategoryDraft("Health", "#34C759", 0));
        Task gym = f.tasks.create(new TaskDraft(health.id(), "Gym", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));
        f.clearEvents();

        f.categories.delete(health.id());

        assertThat(f.tasks.find(gym.id())).get().extracting(Task::categoryId).isNull();
        assertThat(f.dataEvents()).containsExactly(DataChanged.CATEGORIES, DataChanged.TASKS);
        assertThat(f.deliveredInsideTransaction).containsOnly(false);
    }

    @Test
    void deletingMissingCategoryPublishesNothing() {
        assertThatThrownBy(() -> f.categories.delete(CategoryId.of(9))).isInstanceOf(EntityNotFoundException.class);
        assertThat(f.events).isEmpty();
    }
}
