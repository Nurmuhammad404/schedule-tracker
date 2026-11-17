package app.ui.screens.settings;

import app.service.settings.ThemePreference;
import app.ui.ScreenView;
import app.ui.Segmented;
import app.ui.Spacing;
import app.ui.Ui;
import app.ui.ViewModel;
import java.util.List;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;

public final class SettingsView implements ScreenView {

    private final SettingsViewModel viewModel;
    private final Node root;

    public SettingsView(SettingsViewModel viewModel) {
        this.viewModel = viewModel;

        Segmented<ThemePreference> theme = new Segmented<>(viewModel.themeProperty(), List.of(ThemePreference.values()),
                p -> switch (p) {
                    case SYSTEM -> "System";
                    case LIGHT -> "Light";
                    case DARK -> "Dark";
                });
        VBox appearance = section("Appearance", theme,
                Ui.label("System follows your Mac’s appearance setting.", "text-secondary", "text-callout"));

        javafx.scene.control.Spinner<Double> limit = new javafx.scene.control.Spinner<>(1.0, 24.0,
                viewModel.dailyLimitMinutesProperty().get() / 60.0, 0.5);
        limit.setEditable(true);
        limit.setPrefWidth(90);
        limit.valueProperty().addListener((obs, old, hours) -> {
            if (hours != null) {
                viewModel.dailyLimitMinutesProperty().set((int) Math.round(hours * 60));
            }
        });
        viewModel.dailyLimitMinutesProperty().addListener((obs, old, minutes) ->
                limit.getValueFactory().setValue(minutes.intValue() / 60.0));
        VBox planning = section("Planning", Ui.row(Spacing.S, Ui.label("Daily limit"), limit, Ui.label("hours planned")),
                Ui.label("Days planned beyond this are flagged on Today, Week and Stats.", "text-secondary", "text-callout"));

        javafx.scene.control.CheckBox reminders = new javafx.scene.control.CheckBox("Remind me before timed tasks");
        reminders.selectedProperty().bindBidirectional(viewModel.remindersProperty());
        javafx.scene.control.Spinner<Integer> lead = new javafx.scene.control.Spinner<>(0, 120,
                viewModel.reminderLeadMinutesProperty().get(), 5);
        lead.setEditable(true);
        lead.setPrefWidth(80);
        lead.disableProperty().bind(viewModel.remindersProperty().not());
        lead.valueProperty().addListener((obs, old, minutes) -> {
            if (minutes != null) {
                viewModel.reminderLeadMinutesProperty().set(minutes);
            }
        });
        viewModel.reminderLeadMinutesProperty().addListener((obs, old, minutes) ->
                lead.getValueFactory().setValue(minutes.intValue()));
        javafx.scene.control.CheckBox overload = new javafx.scene.control.CheckBox(
                "Warn me when today is planned beyond the daily limit");
        overload.selectedProperty().bindBidirectional(viewModel.overloadWarningsProperty());
        VBox notifications = section("Notifications",
                Ui.row(Spacing.S, reminders, lead, Ui.label("minutes before", "text-secondary")), overload,
                Ui.label("Delivered through Notification Center, where macOS lists them under Script Editor.",
                        "text-secondary", "text-callout"));

        javafx.scene.control.CheckBox login = new javafx.scene.control.CheckBox("Open at login");
        login.selectedProperty().bindBidirectional(viewModel.launchAtLoginProperty());
        login.setDisable(!viewModel.isLaunchAtLoginAvailable());
        VBox system = section("System", login, Ui.label(viewModel.isLaunchAtLoginAvailable()
                        ? "Starts Schedule Tracker in the background when you log in; it stays in the menu bar."
                        : "Available in the installed app.", "text-secondary", "text-callout"));

        VBox body = Ui.column(Spacing.L, appearance, planning, notifications, system);
        body.setMaxWidth(680);
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("plain-scroll");
        root = Ui.screen(Ui.header("Settings", null), scroll);
        body.getChildren().add(new DataSection(viewModel, root).build(DataSection.folderRow(viewModel)));
    }

    @Override
    public Node root() {
        return root;
    }

    @Override
    public ViewModel viewModel() {
        return viewModel;
    }

    private static VBox section(String title, Node... content) {
        VBox section = Ui.column(Spacing.S, Ui.label(title, "section-title"));
        section.getChildren().addAll(content);
        section.getStyleClass().add("card");
        return section;
    }
}
