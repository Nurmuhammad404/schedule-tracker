package app.ui.editor;

import app.domain.Category;
import app.ui.Spacing;
import app.ui.Ui;
import app.ui.editor.TaskEditorViewModel.Ends;
import app.ui.editor.TaskEditorViewModel.Repeat;
import java.time.DayOfWeek;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javafx.beans.binding.Bindings;
import javafx.beans.property.ObjectProperty;
import javafx.collections.SetChangeListener;
import javafx.geometry.HPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.Spinner;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/** Modal editor for every task field. Save is enabled only while the form is valid. */
public final class TaskEditorDialog {

    private final TaskEditorViewModel viewModel;
    // Bidirectional bindings hold their partners weakly; these adapters must live as long as the dialog.
    private final List<ObjectProperty<Integer>> adapters = new ArrayList<>();

    private TaskEditorDialog(TaskEditorViewModel viewModel) {
        this.viewModel = viewModel;
    }

    public static void show(Window owner, TaskEditorViewModel viewModel) {
        new TaskEditorDialog(viewModel).showAndWait(owner);
    }

    private void showAndWait(Window owner) {
        ButtonType save = new ButtonType(viewModel.isNew() ? "Add Task" : "Save", ButtonBar.ButtonData.OK_DONE);
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.initOwner(owner);
        dialog.setTitle(viewModel.windowTitle());
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, save);
        dialog.getDialogPane().setContent(form());
        dialog.getDialogPane().setPrefWidth(500);
        Button saveButton = (Button) dialog.getDialogPane().lookupButton(save);
        saveButton.disableProperty().bind(viewModel.validProperty().not());

        dialog.showAndWait().filter(save::equals).ifPresent(ok -> viewModel.save());
        viewModel.close();
    }

    private Node form() {
        GridPane grid = new GridPane();
        grid.setHgap(Spacing.M);
        grid.setVgap(Spacing.S);
        ColumnConstraints labels = new ColumnConstraints();
        labels.setHalignment(HPos.RIGHT);
        labels.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        ColumnConstraints fields = new ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().setAll(labels, fields);

        TextField title = new TextField();
        title.textProperty().bindBidirectional(viewModel.titleProperty());
        title.setPromptText("What needs doing?");

        DatePicker date = new DatePicker();
        date.valueProperty().bindBidirectional(viewModel.dateProperty());

        CheckBox timed = new CheckBox("at");
        timed.selectedProperty().bindBidirectional(viewModel.timedProperty());
        TextField time = new TextField();
        time.setPromptText("9:30 or 2pm");
        time.setPrefColumnCount(7);
        time.textProperty().bindBidirectional(viewModel.timeTextProperty());
        time.disableProperty().bind(viewModel.timedProperty().not());
        timed.selectedProperty().addListener((obs, was, now) -> {
            if (now) {
                time.requestFocus();
            }
        });

        TextField duration = new TextField();
        duration.setPromptText("e.g. 45m or 1h 30m");
        duration.setPrefColumnCount(10);
        duration.textProperty().bindBidirectional(viewModel.durationTextProperty());

        TextArea notes = new TextArea();
        notes.setPrefRowCount(3);
        notes.setWrapText(true);
        notes.textProperty().bindBidirectional(viewModel.notesProperty());

        Label problem = Ui.label("", "text-danger", "text-callout");
        problem.textProperty().bind(viewModel.problemProperty());
        problem.setWrapText(true);

        int row = 0;
        grid.addRow(row++, label("Title"), title);
        grid.addRow(row++, label("Category"), categoryPicker());
        grid.addRow(row++, label("Date"), Ui.row(Spacing.S, date, timed, time));
        grid.addRow(row++, label("Planned"), duration);
        row = repeatRows(grid, row);
        grid.addRow(row++, label("Notes"), notes);
        grid.add(problem, 1, row);

        VBox box = new VBox(grid);
        box.setPadding(new javafx.geometry.Insets(Spacing.S, 0, 0, 0));
        javafx.application.Platform.runLater(title::requestFocus);
        return box;
    }

    private int repeatRows(GridPane grid, int row) {
        ComboBox<Repeat> repeat = new ComboBox<>();
        repeat.getItems().setAll(Repeat.values());
        repeat.valueProperty().bindBidirectional(viewModel.repeatProperty());

        Spinner<Integer> interval = spinner(1, 999, viewModel.intervalProperty());
        Label unit = new Label();
        unit.textProperty().bind(Bindings.createStringBinding(viewModel::intervalUnit,
                viewModel.repeatProperty(), viewModel.intervalProperty()));
        HBox every = Ui.row(Spacing.S, new Label("every"), interval, unit);
        every.visibleProperty().bind(viewModel.repeatProperty().isNotEqualTo(Repeat.NEVER));
        every.managedProperty().bind(every.visibleProperty());

        HBox weekdays = Ui.row(Spacing.XS);
        for (DayOfWeek day : DayOfWeek.values()) {
            ToggleButton toggle = new ToggleButton(day.getDisplayName(TextStyle.NARROW, Locale.getDefault()));
            toggle.getStyleClass().add("weekday-toggle");
            toggle.setSelected(viewModel.weekdays().contains(day));
            toggle.selectedProperty().addListener((obs, was, now) -> {
                if (now) {
                    viewModel.weekdays().add(day);
                } else {
                    viewModel.weekdays().remove(day);
                }
            });
            viewModel.weekdays().addListener((SetChangeListener<DayOfWeek>) c -> toggle.setSelected(viewModel.weekdays().contains(day)));
            weekdays.getChildren().add(toggle);
        }
        HBox monthly = Ui.row(Spacing.S, new Label("on day"), spinner(1, 31, viewModel.monthDayProperty()));

        ComboBox<Ends> ends = new ComboBox<>();
        ends.getItems().setAll(Ends.values());
        ends.valueProperty().bindBidirectional(viewModel.endsProperty());
        DatePicker endDate = new DatePicker();
        endDate.valueProperty().bindBidirectional(viewModel.endDateProperty());
        endDate.visibleProperty().bind(viewModel.endsProperty().isEqualTo(Ends.ON_DATE));
        endDate.managedProperty().bind(endDate.visibleProperty());
        HBox count = Ui.row(Spacing.S, spinner(1, 999, viewModel.endCountProperty()), new Label("times"));
        count.visibleProperty().bind(viewModel.endsProperty().isEqualTo(Ends.AFTER));
        count.managedProperty().bind(count.visibleProperty());

        Label weekdaysLabel = label("On");
        Label monthlyLabel = label("");
        Label endsLabel = label("Ends");
        HBox endsRow = Ui.row(Spacing.S, ends, endDate, count);

        grid.addRow(row++, label("Repeat"), Ui.row(Spacing.M, repeat, every));
        grid.addRow(row++, weekdaysLabel, weekdays);
        grid.addRow(row++, monthlyLabel, monthly);
        grid.addRow(row++, endsLabel, endsRow);

        showWhen(viewModel.repeatProperty().isEqualTo(Repeat.WEEKLY), weekdaysLabel, weekdays);
        showWhen(viewModel.repeatProperty().isEqualTo(Repeat.MONTHLY), monthlyLabel, monthly);
        showWhen(viewModel.repeatProperty().isNotEqualTo(Repeat.NEVER), endsLabel, endsRow);
        return row;
    }

    private ComboBox<Category> categoryPicker() {
        ComboBox<Category> picker = new ComboBox<>();
        picker.getItems().add(null);
        picker.getItems().addAll(viewModel.categories());
        picker.setCellFactory(v -> new CategoryCell());
        picker.setButtonCell(new CategoryCell());
        picker.setValue(viewModel.categoryProperty().get());
        picker.valueProperty().addListener((obs, old, now) -> viewModel.categoryProperty().set(now));
        return picker;
    }

    private Spinner<Integer> spinner(int min, int max, javafx.beans.property.IntegerProperty value) {
        Spinner<Integer> spinner = new Spinner<>(min, max, value.get());
        spinner.setEditable(true);
        spinner.setPrefWidth(80);
        ObjectProperty<Integer> adapter = value.asObject();
        adapters.add(adapter);
        spinner.getValueFactory().valueProperty().bindBidirectional(adapter);
        return spinner;
    }

    private static void showWhen(javafx.beans.value.ObservableBooleanValue condition, Node... nodes) {
        for (Node node : nodes) {
            node.visibleProperty().bind(condition);
            node.managedProperty().bind(condition);
        }
    }

    private static Label label(String text) {
        return Ui.label(text, "text-secondary");
    }

    private static final class CategoryCell extends ListCell<Category> {
        @Override
        protected void updateItem(Category category, boolean empty) {
            super.updateItem(category, empty);
            setText(empty ? null : category == null ? "None" : category.name());
        }
    }
}
