package app.repository.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import app.domain.Category;
import app.domain.CategoryDraft;
import app.domain.CategoryId;
import app.domain.WeeklyGoal;
import app.repository.ConstraintViolationException;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class JdbcWeeklyGoalRepositoryTest {

    @TempDir
    Path dir;

    private TestDatabase db;
    private Category health;

    @BeforeEach
    void setUp() {
        db = TestDatabase.in(dir);
        health = db.categories.create(new CategoryDraft("Health", "#34C759", 0));
    }

    @AfterEach
    void tearDown() {
        db.close();
    }

    @Test
    void putUpsertsAndDeleteRemoves() {
        db.goals.put(new WeeklyGoal(health.id(), Duration.ofHours(5)));
        db.goals.put(new WeeklyGoal(health.id(), Duration.ofHours(6)));

        assertThat(db.goals.find(health.id())).contains(new WeeklyGoal(health.id(), Duration.ofHours(6)));
        assertThat(db.goals.findAll()).hasSize(1);
        assertThat(db.goals.delete(health.id())).isTrue();
        assertThat(db.goals.delete(health.id())).isFalse();
        assertThat(db.goals.findAll()).isEmpty();
    }

    @Test
    void goalsFollowTheirCategory() {
        db.goals.put(new WeeklyGoal(health.id(), Duration.ofHours(5)));

        db.categories.delete(health.id());

        assertThat(db.count("weekly_goals")).isZero();
        assertThatThrownBy(() -> db.goals.put(new WeeklyGoal(CategoryId.of(999), Duration.ofHours(1))))
                .isInstanceOfSatisfying(ConstraintViolationException.class,
                        e -> assertThat(e.kind()).isEqualTo(ConstraintViolationException.Kind.FOREIGN_KEY));
    }

    @Test
    void domainRejectsImpossibleTargets() {
        assertThatThrownBy(() -> new WeeklyGoal(health.id(), Duration.ZERO)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WeeklyGoal(health.id(), Duration.ofDays(8))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new WeeklyGoal(health.id(), Duration.ofSeconds(90))).isInstanceOf(IllegalArgumentException.class);
    }
}
