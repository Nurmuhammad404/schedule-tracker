package app;

import app.service.settings.ThemePreference;
import app.ui.ScreenView;
import app.ui.UiSupport;
import app.ui.screens.categories.CategoriesView;
import app.ui.screens.categories.CategoriesViewModel;
import app.ui.screens.settings.SettingsView;
import app.ui.screens.settings.SettingsViewModel;
import app.ui.screens.stats.StatsView;
import app.ui.screens.stats.StatsViewModel;
import app.ui.screens.today.TodayView;
import app.ui.screens.today.TodayViewModel;
import app.ui.screens.week.WeekView;
import app.ui.screens.week.WeekViewModel;
import app.ui.shell.Screen;
import app.ui.theme.ThemeManager;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;

/** Builds each screen's view model and view from the application context. */
final class ScreenFactory {

    private final AppContext context;
    private final UiSupport ui;
    private final ThemeManager theme;
    private final app.infra.mac.LoginItem loginItem;

    ScreenFactory(AppContext context, UiSupport ui, ThemeManager theme, app.infra.mac.LoginItem loginItem) {
        this.context = context;
        this.ui = ui;
        this.theme = theme;
        this.loginItem = loginItem;
    }

    ScreenView create(Screen screen) {
        return switch (screen) {
            case TODAY -> new TodayView(new TodayViewModel(ui, context.tasks(), context.completions(),
                    context.timeTracking(), context.categories(), context.quickAdd(), context.settings(), context.clock()));
            case WEEK -> new WeekView(new WeekViewModel(ui, context.tasks(), context.completions(),
                    context.timeTracking(), context.categories(), context.settings(), context.clock()));
            case CATEGORIES -> new CategoriesView(new CategoriesViewModel(ui, context.categories()));
            case STATS -> new StatsView(new StatsViewModel(ui, context.stats(), context.settings(), context.clock()));
            case SETTINGS -> settings();
        };
    }

    private ScreenView settings() {
        ThemePreference current = theme.preferenceProperty().get();
        SettingsViewModel viewModel = new SettingsViewModel(ui, context.settings(), current,
                context.paths().dataDir(), ScreenFactory::revealInFinder, loginItem,
                new SettingsViewModel.DataTools(context.export(), context.importer(), context.backups()), context.clock());
        theme.preferenceProperty().bindBidirectional(viewModel.themeProperty());
        return new SettingsView(viewModel);
    }

    private static void revealInFinder(Path path) {
        try {
            new ProcessBuilder("open", "-R", path.toString()).inheritIO().start();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
