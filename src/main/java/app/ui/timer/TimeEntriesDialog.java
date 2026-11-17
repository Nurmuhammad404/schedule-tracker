package app.ui.timer;

import app.domain.TimeEntry;
import app.ui.Spacing;
import app.ui.Ui;
import javafx.event.ActionEvent;
import javafx.geometry.HPos;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** Lists a task's time entries and edits them through a small form. */
public final class TimeEntriesDialog {

    private TimeEntriesDialog() {
    }

    public static void show(Window owner, TimeEntriesViewModel viewModel) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle("Time Entries — " + viewModel.task().title());

        ListView<TimeEntry> list = new ListView<>(viewModel.entries());
        list.getStyleClass().add("content-list");
        list.setPrefSize(520, 300);
        list.setPlaceholder(Ui.emptyState("No time tracked", "Start a timer or add an entry by hand."));
        list.setCellFactory(v -> new ListCell<>() {
            @Override
            protected void updateItem(TimeEntry entry, boolean empty) {
                super.updateItem(entry, empty);
                if (empty || entry == null) {
                    setGraphic(null);
                    return;
                }
                Label line = new Label(viewModel.describe(entry));
                Label note = Ui.label(entry.note(), "text-secondary", "text-callout");
                note.setVisible(!entry.note().isEmpty());
                note.setManaged(note.isVisible());
                setGraphic(Ui.column(2, line, note));
            }
        });

        Button add = new Button("Add Entry…");
        add.setOnAction(e -> openForm(owner, viewModel.newEntry()));
        Button edit = new Button("Edit…");
        edit.disableProperty().bind(list.getSelectionModel().selectedItemProperty().isNull());
        edit.setOnAction(e -> openForm(owner, viewModel.edit(list.getSelectionModel().getSelectedItem())));
        Button delete = new Button("Delete");
        delete.disableProperty().bind(edit.disableProperty());
        delete.setOnAction(e -> viewModel.delete(list.getSelectionModel().getSelectedItem()));
        list.setOnMouseClicked(e -> {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && list.getSelectionModel().getSelectedItem() != null) {
                edit.fire();
            }
        });
        list.setOnKeyPressed(e -> {
            if ((e.getCode() == KeyCode.BACK_SPACE || e.getCode() == KeyCode.DELETE) && !delete.isDisabled()) {
                delete.fire();
            } else if (e.getCode() == KeyCode.ENTER && !edit.isDisabled()) {
                edit.fire();
            }
        });

        Label total = Ui.label("", "text-secondary");
        total.textProperty().bind(viewModel.totalProperty());

        VBox content = Ui.column(Spacing.M, total, list, Ui.row(Spacing.S, add, edit, delete));
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().setAll(new ButtonType("Done", ButtonBar.ButtonData.OK_DONE));
        viewModel.activate();
        dialog.showAndWait();
        viewModel.close();
    }

    static void openForm(Window owner, TimeEntryFormViewModel form) {
        ButtonType save = new ButtonType(form.isNew() ? "Add" : "Save", ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(form.isNew() ? "Add Time Entry" : "Edit Time Entry");
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, save);

        GridPane grid = new GridPane();
        grid.setHgap(Spacing.M);
        grid.setVgap(Spacing.S);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setHalignment(HPos.RIGHT);
        labels.setMinWidth(Region.USE_PREF_SIZE);
        grid.getColumnConstraints().setAll(labels, new ColumnConstraints());

        DatePicker date = new DatePicker();
        date.valueProperty().bindBidirectional(form.dateProperty());
        TextField start = field(form.startTextProperty(), "9:00");
        TextField end = field(form.endTextProperty(), form.isRunning() ? "running" : "10:30");
        end.setDisable(form.isRunning());
        TextField note = new TextField();
        note.textProperty().bindBidirectional(form.noteProperty());
        note.setPromptText("Optional");
        Label hint = Ui.label("", "text-secondary", "text-callout");
        hint.textProperty().bind(form.hintProperty());
        Label problem = Ui.label("", "text-danger", "text-callout");
        problem.textProperty().bind(form.problemProperty());

        grid.addRow(0, Ui.label("Date", "text-secondary"), date);
        grid.addRow(1, Ui.label("From", "text-secondary"), Ui.row(Spacing.S, start, Ui.label("to", "text-secondary"), end, hint));
        grid.addRow(2, Ui.label("Note", "text-secondary"), note);
        grid.add(problem, 1, 3);
        dialog.getDialogPane().setContent(grid);

        Button saveButton = (Button) dialog.getDialogPane().lookupButton(save);
        saveButton.disableProperty().bind(form.validProperty().not());
        // Keep the form open until the save succeeds, so an overlap can be corrected in place.
        saveButton.addEventFilter(ActionEvent.ACTION, e -> {
            e.consume();
            form.save().thenRun(() -> {
                dialog.setResult(save);
                dialog.close();
            });
        });
        javafx.application.Platform.runLater(start::requestFocus);
        dialog.showAndWait();
        form.close();
    }

    private static TextField field(javafx.beans.property.StringProperty value, String prompt) {
        TextField field = new TextField();
        field.setPrefColumnCount(7);
        field.setPromptText(prompt);
        field.textProperty().bindBidirectional(value);
        return field;
    }
}
