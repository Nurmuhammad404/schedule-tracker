package app.ui.screens.categories;

import app.domain.Category;
import app.ui.ScreenView;
import app.ui.Spacing;
import app.ui.Ui;
import app.ui.ViewModel;
import java.util.Locale;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ColorPicker;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

public final class CategoriesView implements ScreenView {

    private final CategoriesViewModel viewModel;
    private final TextField name = new TextField();
    private final Node root;

    public CategoriesView(CategoriesViewModel viewModel) {
        this.viewModel = viewModel;

        name.setPromptText("New category");
        name.textProperty().bindBidirectional(viewModel.newNameProperty());
        name.setOnAction(e -> viewModel.add());
        name.setPrefColumnCount(22);

        ColorPicker color = new ColorPicker(Color.web(viewModel.newColorProperty().get()));
        color.valueProperty().addListener((obs, old, now) -> viewModel.newColorProperty().set(hex(now)));

        Button add = new Button("Add");
        add.getStyleClass().add("accent");
        add.disableProperty().bind(viewModel.canAddProperty().not());
        add.setOnAction(e -> viewModel.add());

        Label validation = Ui.label("", "text-danger", "text-callout");
        validation.textProperty().bind(viewModel.validationProperty());
        validation.visibleProperty().bind(viewModel.validationProperty().isNotEmpty());
        validation.managedProperty().bind(validation.visibleProperty());

        CheckBox archived = new CheckBox("Show archived");
        archived.selectedProperty().bindBidirectional(viewModel.showArchivedProperty());

        ListView<Category> list = new ListView<>(viewModel.items());
        list.getStyleClass().add("content-list");
        list.setPlaceholder(Ui.emptyState("No categories yet", "Categories group related tasks, like Work or Health."));
        list.setCellFactory(v -> new CategoryCell());

        HBox form = Ui.row(Spacing.S, name, color, add, Ui.grow(), archived);
        VBox body = Ui.column(Spacing.M, form, validation, list);
        javafx.scene.layout.VBox.setVgrow(list, javafx.scene.layout.Priority.ALWAYS);
        root = Ui.screen(Ui.header("Categories", Ui.label("Group related tasks.", "text-secondary")), body);
    }

    @Override
    public Node root() {
        return root;
    }

    @Override
    public ViewModel viewModel() {
        return viewModel;
    }

    @Override
    public void focusPrimary() {
        name.requestFocus();
    }

    static String hex(Color color) {
        return String.format(Locale.ROOT, "#%02X%02X%02X",
                Math.round(color.getRed() * 255), Math.round(color.getGreen() * 255), Math.round(color.getBlue() * 255));
    }

    private void promptRename(Category category) {
        TextInputDialog dialog = new TextInputDialog(category.name());
        dialog.setTitle("Rename Category");
        dialog.setHeaderText(null);
        dialog.setContentText("Name");
        dialog.initOwner(root.getScene().getWindow());
        dialog.showAndWait().ifPresent(newName -> viewModel.rename(category, newName));
    }

    private void promptColor(Category category) {
        ColorPicker picker = new ColorPicker(Color.web(category.color()));
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Category Color");
        dialog.getDialogPane().setContent(picker);
        dialog.getDialogPane().getButtonTypes().setAll(ButtonType.CANCEL, ButtonType.OK);
        dialog.initOwner(root.getScene().getWindow());
        dialog.showAndWait().filter(ButtonType.OK::equals)
                .ifPresent(ok -> viewModel.setColor(category, hex(picker.getValue())));
    }

    private void promptGoal(Category category) {
        java.time.Duration current = viewModel.goals().get(category.id());
        TextInputDialog dialog = new TextInputDialog(current == null ? "" : app.ui.Formats.duration(current));
        dialog.setTitle("Weekly Goal");
        dialog.setHeaderText("Tracked time to aim for each week in “" + category.name() + "”");
        dialog.setContentText("Hours per week (empty for none)");
        dialog.initOwner(root.getScene().getWindow());
        dialog.showAndWait().ifPresent(text -> viewModel.setGoal(category, text));
    }

    private void confirmDelete(Category category) {
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "Its tasks are kept and become uncategorized.",
                ButtonType.CANCEL, ButtonType.OK);
        alert.setTitle("Delete Category");
        alert.setHeaderText("Delete “" + category.name() + "”?");
        alert.initOwner(root.getScene().getWindow());
        alert.showAndWait().filter(ButtonType.OK::equals).ifPresent(ok -> viewModel.delete(category));
    }

    private final class CategoryCell extends ListCell<Category> {
        private final Circle swatch = new Circle(6);
        private final Label name = new Label();
        private final Label badge = Ui.label("Archived", "badge");
        private final Label goal = Ui.label("", "text-secondary", "text-callout");
        private final HBox row = Ui.row(Spacing.M, swatch, name, badge, Ui.grow(), goal);
        private final MenuItem archive = new MenuItem();

        CategoryCell() {
            swatch.getStyleClass().add("swatch");
            MenuItem rename = new MenuItem("Rename…");
            rename.setOnAction(e -> promptRename(getItem()));
            MenuItem color = new MenuItem("Change Color…");
            color.setOnAction(e -> promptColor(getItem()));
            MenuItem goalItem = new MenuItem("Set Weekly Goal…");
            goalItem.setOnAction(e -> promptGoal(getItem()));
            archive.setOnAction(e -> viewModel.toggleArchived(getItem()));
            MenuItem delete = new MenuItem("Delete…");
            delete.setOnAction(e -> confirmDelete(getItem()));
            ContextMenu menu = new ContextMenu(rename, color, goalItem, archive, new SeparatorMenuItem(), delete);
            emptyProperty().addListener((obs, was, isEmpty) -> setContextMenu(isEmpty ? null : menu));
            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && getItem() != null) {
                    promptRename(getItem());
                }
            });
        }

        @Override
        protected void updateItem(Category category, boolean empty) {
            super.updateItem(category, empty);
            if (empty || category == null) {
                setGraphic(null);
                return;
            }
            swatch.setFill(Color.web(category.color()));
            name.setText(category.name());
            badge.setVisible(category.archived());
            java.time.Duration target = viewModel.goals().get(category.id());
            goal.setText(target == null ? "" : "Goal " + app.ui.Formats.duration(target) + " / week");
            archive.setText(category.archived() ? "Unarchive" : "Archive");
            setGraphic(row);
        }
    }
}
