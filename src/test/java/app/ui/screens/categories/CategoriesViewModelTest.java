package app.ui.screens.categories;

import static org.assertj.core.api.Assertions.assertThat;

import app.domain.Category;
import app.ui.UiFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CategoriesViewModelTest {

    private final UiFixture f = new UiFixture();
    private final CategoriesViewModel vm = new CategoriesViewModel(f.ui, f.services.categories);

    @BeforeEach
    void setUp() {
        vm.activate();
    }

    @Test
    void addCreatesClearsTheFieldAndRefreshes() {
        vm.newNameProperty().set("  Health ");
        vm.newColorProperty().set("#34C759");

        vm.add();

        assertThat(vm.items()).extracting(Category::name, Category::color).containsExactly(
                org.assertj.core.groups.Tuple.tuple("Health", "#34C759"));
        assertThat(vm.newNameProperty().get()).isEmpty();
    }

    @Test
    void duplicateNamesAreShownInlineNotAsAGlobalError() {
        vm.newNameProperty().set("Health");
        vm.add();

        vm.newNameProperty().set("HEALTH");
        vm.add();

        assertThat(vm.validationProperty().get()).isEqualTo("A category named “HEALTH” already exists.");
        assertThat(f.errors.messageProperty().get()).isEmpty();
        assertThat(vm.newNameProperty().get()).isEqualTo("HEALTH");

        vm.newNameProperty().set("Fitness");
        assertThat(vm.validationProperty().get()).isEmpty();
    }

    @Test
    void blankNamesAreRejectedWithoutTouchingTheDatabase() {
        vm.newNameProperty().set("  ");

        vm.add();

        assertThat(vm.canAddProperty().get()).isFalse();
        assertThat(vm.validationProperty().get()).isEqualTo("Enter a name.");
        assertThat(f.background.writes).isZero();
    }

    @Test
    void archivedCategoriesAreHiddenUnlessRequested() {
        vm.newNameProperty().set("Old");
        vm.add();

        vm.toggleArchived(vm.items().getFirst());
        assertThat(vm.items()).isEmpty();

        vm.showArchivedProperty().set(true);
        assertThat(vm.items()).extracting(Category::archived).containsExactly(true);
    }

    @Test
    void renameAndDelete() {
        vm.newNameProperty().set("Wrok");
        vm.add();

        vm.rename(vm.items().getFirst(), " Work ");
        assertThat(vm.items()).extracting(Category::name).containsExactly("Work");

        vm.delete(vm.items().getFirst());
        assertThat(vm.items()).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"5h, 300", "7.5h, 450", "'7,5 hours', 450", "90m, 90", "2h 30m, 150",
            "12, 720", "40h, 2400", "168h, 10080"})
    void parsesWeeklyGoals(String text, long minutes) {
        assertThat(CategoriesViewModel.parseGoal(text)).contains(java.time.Duration.ofMinutes(minutes));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"0h", "169h", "lots", "h", "5 days"})
    void rejectsImpossibleGoals(String text) {
        assertThat(CategoriesViewModel.parseGoal(text)).isEmpty();
    }

    @Test
    void setAndClearAWeeklyGoal() {
        vm.newNameProperty().set("Work");
        vm.add();
        Category work = vm.items().getFirst();

        vm.setGoal(work, "30h");
        assertThat(vm.goals()).containsEntry(work.id(), java.time.Duration.ofHours(30));

        vm.setGoal(work, "forever");
        assertThat(vm.validationProperty().get()).startsWith("Enter a weekly goal");
        assertThat(vm.goals()).containsEntry(work.id(), java.time.Duration.ofHours(30));

        vm.setGoal(work, " ");
        assertThat(vm.goals()).isEmpty();
    }
}
