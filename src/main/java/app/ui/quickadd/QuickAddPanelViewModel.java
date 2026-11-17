package app.ui.quickadd;

import app.service.CategoryService;
import app.service.DataChanged;
import app.service.QuickAddService;
import app.ui.UiSupport;
import app.ui.ViewModel;
import java.time.Clock;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;

/** The floating Quick Add panel opened from the menu bar or Dock; tasks without a date go on today. */
public final class QuickAddPanelViewModel extends ViewModel {

    private final QuickAddService quickAdd;
    private final CategoryService categories;
    private final QuickAddModel model;

    public QuickAddPanelViewModel(UiSupport ui, QuickAddService quickAdd, CategoryService categories, Clock clock) {
        super(ui);
        this.quickAdd = quickAdd;
        this.categories = categories;
        this.model = new QuickAddModel(quickAdd, clock, () -> LocalDate.now(clock));
        refreshOn(DataChanged.Categories.class);
    }

    public QuickAddModel model() {
        return model;
    }

    /** Completes with true once the task is stored; false when the line cannot be submitted. */
    public CompletableFuture<Boolean> submit() {
        return model.submittable()
                .map(parsed -> perform(() -> quickAdd.create(parsed)).thenApply(created -> {
                    model.clear();
                    return true;
                }))
                .orElseGet(() -> CompletableFuture.completedFuture(false));
    }

    @Override
    protected void refresh() {
        load(() -> categories.findAll(true), model::setCategories);
    }
}
