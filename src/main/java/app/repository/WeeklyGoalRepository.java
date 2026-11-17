package app.repository;

import app.domain.CategoryId;
import app.domain.WeeklyGoal;
import java.util.List;
import java.util.Optional;

public interface WeeklyGoalRepository {

    Optional<WeeklyGoal> find(CategoryId categoryId);

    List<WeeklyGoal> findAll();

    /** Inserts or replaces the category's goal. */
    void put(WeeklyGoal goal);

    boolean delete(CategoryId categoryId);
}
