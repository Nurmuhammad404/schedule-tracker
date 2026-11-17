package app.ui.screens.settings;

import static org.assertj.core.api.Assertions.assertThat;

import app.service.settings.AppSettings;
import app.service.settings.SettingsService;
import app.service.settings.ThemePreference;
import app.ui.UiFixture;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class SettingsViewModelTest {

    private final UiFixture f = new UiFixture();
    private final Map<String, String> stored = new HashMap<>();
    private final SettingsService settings = new SettingsService(f.services.db.tx, new app.repository.SettingsRepository() {
        @Override
        public Optional<String> find(String key) {
            return Optional.ofNullable(stored.get(key));
        }

        @Override
        public void put(String key, String value) {
            stored.put(key, value);
        }

        @Override
        public Map<String, String> findAll() {
            return Map.copyOf(stored);
        }
    }, f.services.bus);
    private final List<Path> revealed = new ArrayList<>();
    @org.junit.jupiter.api.io.TempDir
    Path home;
    private final java.util.concurrent.atomic.AtomicReference<app.infra.mac.LoginItem> loginItem =
            new java.util.concurrent.atomic.AtomicReference<>();
    private SettingsViewModel vm;
    private SettingsViewModel.DataTools dataTools;
    private app.AppContext context;

    @org.junit.jupiter.api.AfterEach
    void tearDown() {
        context.close();
    }

    @org.junit.jupiter.api.BeforeEach
    void setUp() throws Exception {
        // The data actions run against a real database; the rest of the screen uses the in-memory fakes.
        context = app.AppContext.start(app.infra.AppPaths.underHome(home.resolve("app")), f.services.clock);
        dataTools = new SettingsViewModel.DataTools(context.export(), context.importer(), context.backups());
        loginItem.set(new app.infra.mac.LoginItem(home.resolve("LaunchAgents"), "test.label",
                java.util.Optional.of(Path.of("/Applications/Test.app"))));
        vm = new SettingsViewModel(f.ui, settings, ThemePreference.SYSTEM, Path.of("/data"), revealed::add, loginItem.get(),
                dataTools, f.services.clock);
    }

    @Test
    void themeChangesArePersisted() {
        vm.themeProperty().set(ThemePreference.DARK);

        assertThat(settings.get(AppSettings.THEME)).isEqualTo(ThemePreference.DARK);
        assertThat(stored).containsEntry("appearance.theme", "DARK");
    }

    @Test
    void revealRunsInTheBackground() {
        vm.revealDataFolder();

        assertThat(revealed).containsExactly(Path.of("/data"));
        assertThat(f.background.reads).isEqualTo(1);
    }

    @Test
    void dailyLimitLoadsWithoutRewritingThenPersistsChanges() {
        stored.put("planning.dailyLimitMinutes", "540");

        vm.activate();
        assertThat(vm.dailyLimitMinutesProperty().get()).isEqualTo(540);
        assertThat(f.background.writes).isZero();

        vm.dailyLimitMinutesProperty().set(450);
        assertThat(stored).containsEntry("planning.dailyLimitMinutes", "450");
    }

    @Test
    void notificationPreferencesLoadAndPersist() {
        stored.put("notifications.reminders", "false");
        stored.put("notifications.reminderLeadMinutes", "15");
        vm.activate();

        assertThat(vm.remindersProperty().get()).isFalse();
        assertThat(vm.reminderLeadMinutesProperty().get()).isEqualTo(15);
        assertThat(vm.overloadWarningsProperty().get()).isTrue();

        vm.remindersProperty().set(true);
        vm.reminderLeadMinutesProperty().set(10);
        vm.overloadWarningsProperty().set(false);

        assertThat(stored).containsEntry("notifications.reminders", "true")
                .containsEntry("notifications.reminderLeadMinutes", "10")
                .containsEntry("notifications.overload", "false");
    }

    @Test
    void launchAtLoginWritesAndRemovesTheLaunchAgent() {
        vm.activate();
        assertThat(vm.isLaunchAtLoginAvailable()).isTrue();
        assertThat(vm.launchAtLoginProperty().get()).isFalse();

        vm.launchAtLoginProperty().set(true);
        assertThat(loginItem.get().isEnabled()).isTrue();

        vm.launchAtLoginProperty().set(false);
        assertThat(loginItem.get().isEnabled()).isFalse();
    }

    @Test
    void exportBackupAndImportReportOutcomes() throws Exception {
        context.tasks().create(new app.domain.TaskDraft(null, "Gym", "",
                app.domain.Schedule.once(java.time.LocalDate.of(2026, 3, 2)), null, 0));
        vm.activate();
        assertThat(vm.backupStatusProperty().get()).startsWith("No backups yet");
        assertThat(vm.suggestedFileName()).isEqualTo("schedule-tracker-2026-03-02");

        Path json = home.resolve("export.json");
        vm.exportJson(json);
        assertThat(vm.dataMessageProperty().get()).isEqualTo("Exported 1 task, 0 categories, 0 completions, 0 time entries to export.json.");

        vm.backUpNow();
        assertThat(vm.backups()).hasSize(1);
        assertThat(vm.backupStatusProperty().get()).startsWith("Last backup: ").endsWith("1 kept");
        assertThat(vm.describe(vm.backups().getFirst())).contains("Manual").endsWith("KB");

        var check = vm.checkImport(json).join();
        assertThat(check).isInstanceOf(SettingsViewModel.ImportCheck.Valid.class);
        vm.applyImport(((SettingsViewModel.ImportCheck.Valid) check).data());
        assertThat(vm.dataMessageProperty().get()).startsWith("Imported 1 task");
    }

    @Test
    void invalidImportsComeBackAsProblemsNotErrors() throws Exception {
        Path bad = home.resolve("bad.json");
        java.nio.file.Files.writeString(bad, "{\"format\":\"schedule-tracker-export\",\"version\":1,\"tasks\":[{\"id\":1}]}");

        var check = vm.checkImport(bad).join();

        assertThat(check).isInstanceOfSatisfying(SettingsViewModel.ImportCheck.Rejected.class,
                r -> assertThat(r.problems()).contains("tasks[0].startDate: is missing"));
        assertThat(f.errors.messageProperty().get()).isEmpty();
    }
}
