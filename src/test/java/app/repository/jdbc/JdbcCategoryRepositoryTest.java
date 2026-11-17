package app.repository.jdbc;

import static app.repository.jdbc.TestDatabase.T0;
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
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcCategoryRepositoryTest {

    @TempDir
    Path dir;

    private TestDatabase db;

    @BeforeEach
    void setUp() {
        db = TestDatabase.in(dir);
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void createAssignsIdAndClockTimestamps() {
        Category created = db.categories.create(new CategoryDraft("Health", "#34c759", 2));

        assertThat(created.id().value()).isPositive();
        assertThat(created.color()).isEqualTo("#34C759");
        assertThat(created.createdAt()).isEqualTo(T0);
        assertThat(created.updatedAt()).isEqualTo(T0);
        assertThat(db.categories.findById(created.id())).contains(created);
    }

    @Test
    void updatePersistsFieldsAndRefreshesUpdatedAt() {
        Category created = db.categories.create(new CategoryDraft("Health", "#34C759", 0));
        db.clock.advance(Duration.ofMinutes(5));

        Category updated = db.categories.update(
                new Category(created.id(), "Fitness", "#FF9500", 3, true, created.createdAt(), created.updatedAt()));

        assertThat(updated.updatedAt()).isEqualTo(T0.plus(Duration.ofMinutes(5)));
        assertThat(updated.createdAt()).isEqualTo(T0);
        assertThat(db.categories.findById(created.id())).contains(updated);
    }

    @Test
    void updateOfMissingCategoryThrows() {
        Category ghost = new CategoryDraft("Ghost", "#000000", 0).toCategory(CategoryId.of(99), T0);

        assertThatThrownBy(() -> db.categories.update(ghost)).isInstanceOf(EntityNotFoundException.class);
    }

    @Test
    void namesAreUniqueIgnoringCase() {
        db.categories.create(new CategoryDraft("Health", "#34C759", 0));

        assertThatThrownBy(() -> db.categories.create(new CategoryDraft("HEALTH", "#000000", 0)))
                .isInstanceOfSatisfying(ConstraintViolationException.class,
                        e -> assertThat(e.kind()).isEqualTo(ConstraintViolationException.Kind.UNIQUE));
        assertThat(db.count("categories")).isEqualTo(1);
    }

    @Test
    void insertPreservesIdAndTimestampsAndRejectsDuplicateIds() {
        Category original = new CategoryDraft("Work", "#007AFF", 1).toCategory(CategoryId.of(42), T0.minusSeconds(3600));

        db.categories.insert(original);

        assertThat(db.categories.findById(CategoryId.of(42))).contains(original);
        assertThatThrownBy(() -> db.categories.insert(
                new CategoryDraft("Other", "#007AFF", 1).toCategory(CategoryId.of(42), T0)))
                .isInstanceOfSatisfying(ConstraintViolationException.class,
                        e -> assertThat(e.kind()).isEqualTo(ConstraintViolationException.Kind.UNIQUE));
    }

    @Test
    void findAllOrdersBySortOrderThenNameAndCanHideArchived() {
        Category b = db.categories.create(new CategoryDraft("b", "#000000", 1));
        Category a = db.categories.create(new CategoryDraft("A", "#000000", 1));
        Category first = db.categories.create(new CategoryDraft("z", "#000000", 0));
        Category archived = db.categories.update(new Category(
                db.categories.create(new CategoryDraft("Old", "#000000", 0)).id(), "Old", "#000000", 0, true, T0, T0));

        assertThat(db.categories.findAll(false)).containsExactly(first, a, b);
        assertThat(db.categories.findAll(true)).containsExactly(archived, first, a, b);
    }

    @Test
    void deletingCategoryUncategorizesItsTasks() {
        Category category = db.categories.create(new CategoryDraft("Health", "#34C759", 0));
        Task task = db.tasks.create(new TaskDraft(category.id(), "Gym", "", Schedule.once(LocalDate.of(2026, 3, 2)), null, 0));

        assertThat(db.categories.delete(category.id())).isTrue();

        assertThat(db.tasks.findById(task.id())).get().extracting(Task::categoryId).isNull();
        assertThat(db.categories.delete(category.id())).isFalse();
    }
}
