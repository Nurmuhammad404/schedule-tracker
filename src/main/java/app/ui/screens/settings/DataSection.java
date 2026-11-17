package app.ui.screens.settings;

import app.service.data.BackupService;
import app.ui.Spacing;
import app.ui.Ui;
import java.io.File;
import java.nio.file.Path;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Window;

/** Export, import, backups and restore. Every destructive action is confirmed and preceded by a backup. */
final class DataSection {

    private final SettingsViewModel viewModel;
    private final Node owner;

    DataSection(SettingsViewModel viewModel, Node owner) {
        this.viewModel = viewModel;
        this.owner = owner;
    }

    VBox build(Node folderRow) {
        Button exportJson = new Button("Export JSON…");
        exportJson.setOnAction(e -> save("Export All Data", viewModel.suggestedFileName() + ".json", "JSON", "*.json")
                .ifPresent(viewModel::exportJson));
        MenuItem timeCsv = new MenuItem("Time Entries…");
        timeCsv.setOnAction(e -> save("Export Time Entries", viewModel.suggestedFileName() + "-time.csv", "CSV", "*.csv")
                .ifPresent(viewModel::exportTimeEntriesCsv));
        MenuItem tasksCsv = new MenuItem("Tasks…");
        tasksCsv.setOnAction(e -> save("Export Tasks", viewModel.suggestedFileName() + "-tasks.csv", "CSV", "*.csv")
                .ifPresent(viewModel::exportTasksCsv));
        MenuButton exportCsv = new MenuButton("Export CSV", null, timeCsv, tasksCsv);
        Button importJson = new Button("Import JSON…");
        importJson.setOnAction(e -> open("Import Data", "JSON", "*.json").ifPresent(this::importFrom));

        Label backupStatus = Ui.label("", "text-secondary", "text-callout");
        backupStatus.textProperty().bind(viewModel.backupStatusProperty());
        Button backUp = new Button("Back Up Now");
        backUp.setOnAction(e -> viewModel.backUpNow());
        Button restore = new Button("Restore…");
        restore.setOnAction(e -> chooseBackup());

        Label message = Ui.label("", "text-secondary", "text-callout");
        message.setWrapText(true);
        message.textProperty().bind(viewModel.dataMessageProperty());
        message.visibleProperty().bind(viewModel.dataMessageProperty().isNotEmpty());
        message.managedProperty().bind(message.visibleProperty());

        VBox section = Ui.column(Spacing.S, Ui.label("Data", "section-title"), folderRow,
                Ui.row(Spacing.S, exportJson, exportCsv, importJson),
                Ui.row(Spacing.S, backUp, restore, backupStatus),
                message,
                Ui.label("Imports and restores replace all current data; a backup is made first, so they can be undone "
                        + "by restoring it.", "text-secondary", "text-callout"));
        section.getStyleClass().add("card");
        return section;
    }

    private void importFrom(Path file) {
        viewModel.checkImport(file).thenAccept(check -> {
            switch (check) {
                case SettingsViewModel.ImportCheck.Rejected rejected -> showProblems(file, rejected.problems());
                case SettingsViewModel.ImportCheck.Valid valid -> {
                    if (confirm("Replace all data?", "Import " + valid.data().summary() + " from “"
                            + file.getFileName() + "”. Everything currently in Schedule Tracker is replaced; "
                            + "a backup of it is made first.", "Replace")) {
                        viewModel.applyImport(valid.data());
                    }
                }
            }
        });
    }

    private void showProblems(Path file, java.util.List<String> problems) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.initOwner(window());
        alert.setTitle("Cannot Import");
        alert.setHeaderText("“" + file.getFileName() + "” cannot be imported. Nothing was changed.");
        TextArea list = new TextArea(String.join("\n", problems));
        list.setEditable(false);
        list.setWrapText(true);
        list.setPrefRowCount(Math.min(12, problems.size() + 1));
        alert.getDialogPane().setContent(list);
        alert.showAndWait();
    }

    private void chooseBackup() {
        ListView<BackupService.Backup> list = new ListView<>(viewModel.backups());
        list.setPrefSize(460, 260);
        list.setPlaceholder(Ui.label("No backups yet.", "text-secondary"));
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(BackupService.Backup backup, boolean empty) {
                super.updateItem(backup, empty);
                setText(empty || backup == null ? null : viewModel.describe(backup));
            }
        });
        if (!viewModel.backups().isEmpty()) {
            list.getSelectionModel().selectFirst();
        }
        ButtonType restoreType = new ButtonType("Restore", ButtonBar.ButtonData.OK_DONE);
        ButtonType otherFile = new ButtonType("Choose File…", ButtonBar.ButtonData.LEFT);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(window());
        dialog.setTitle("Restore From Backup");
        dialog.setHeaderText("Choose a backup to restore. Everything currently in Schedule Tracker is replaced; "
                + "a backup of it is made first.");
        dialog.getDialogPane().setContent(list);
        dialog.getDialogPane().getButtonTypes().setAll(otherFile, ButtonType.CANCEL, restoreType);
        ((Button) dialog.getDialogPane().lookupButton(restoreType)).disableProperty()
                .bind(list.getSelectionModel().selectedItemProperty().isNull());
        dialog.showAndWait().ifPresent(choice -> {
            if (choice == restoreType) {
                viewModel.restore(list.getSelectionModel().getSelectedItem().file());
            } else if (choice == otherFile) {
                open("Restore From File", "Schedule Tracker database", "*.db").ifPresent(file -> {
                    if (confirm("Restore from this file?", "Everything currently in Schedule Tracker is replaced with “"
                            + file.getFileName() + "”. A backup of it is made first.", "Restore")) {
                        viewModel.restore(file);
                    }
                });
            }
        });
    }

    private boolean confirm(String header, String text, String action) {
        ButtonType go = new ButtonType(action, ButtonBar.ButtonData.OK_DONE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.CANCEL, go);
        alert.initOwner(window());
        alert.setHeaderText(header);
        return alert.showAndWait().filter(go::equals).isPresent();
    }

    private java.util.Optional<Path> save(String title, String name, String kind, String pattern) {
        FileChooser chooser = chooser(title, kind, pattern);
        chooser.setInitialFileName(name);
        File file = chooser.showSaveDialog(window());
        return java.util.Optional.ofNullable(file).map(File::toPath);
    }

    private java.util.Optional<Path> open(String title, String kind, String pattern) {
        File file = chooser(title, kind, pattern).showOpenDialog(window());
        return java.util.Optional.ofNullable(file).map(File::toPath);
    }

    private static FileChooser chooser(String title, String kind, String pattern) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter(kind, pattern));
        return chooser;
    }

    private Window window() {
        return owner.getScene().getWindow();
    }

    /** The data-folder row: path and Show in Finder. */
    static HBox folderRow(SettingsViewModel viewModel) {
        TextField path = new TextField(viewModel.dataFolder());
        path.setEditable(false);
        HBox.setHgrow(path, Priority.ALWAYS);
        Button reveal = new Button("Show in Finder");
        reveal.setOnAction(e -> viewModel.revealDataFolder());
        return Ui.row(Spacing.S, path, reveal);
    }
}
