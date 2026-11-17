package app.ui.screens.today;

import app.domain.TaskId;
import app.service.AgendaItem;
import app.ui.Formats;
import app.ui.Icons;
import app.ui.ScreenView;
import app.ui.Spacing;
import app.ui.Ui;
import app.ui.ViewModel;
import app.ui.editor.TaskEditorDialog;
import app.ui.timer.TimeEntriesDialog;
import java.time.Duration;
import javafx.collections.ListChangeListener;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.SnapshotParameters;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.DataFormat;
import javafx.scene.input.Dragboard;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;

/**
 * Today: header with day navigation, planned-vs-tracked summary, quick-add bar with a live preview
 * of what will be created, and the grouped task list.
 *
 * <p>Keyboard: ⌘N focuses quick add; in the list Space toggles, T starts/stops the timer, Return edits,
 * ⌫ deletes, ⌥⌘↑/↓ move;
 * ↓ from quick add enters the list and Esc leaves it.
 */
public final class TodayView implements ScreenView {

    private static final DataFormat TASK_ID = new DataFormat("application/x-schedule-tracker-task-id");
    private static final PseudoClass GROUP = PseudoClass.getPseudoClass("group");
    private static final PseudoClass DONE = PseudoClass.getPseudoClass("done");
    private static final PseudoClass DROP_ABOVE = PseudoClass.getPseudoClass("drop-above");
    private static final PseudoClass DROP_BELOW = PseudoClass.getPseudoClass("drop-below");
    private static final PseudoClass RUNNING = PseudoClass.getPseudoClass("running");
    private static final KeyCombination MOVE_UP = KeyCombination.keyCombination("Alt+Shortcut+Up");
    private static final KeyCombination MOVE_DOWN = KeyCombination.keyCombination("Alt+Shortcut+Down");

    private final TodayViewModel viewModel;
    private final TextField quickAdd = new TextField();
    private final ListView<TodayRow> list = new ListView<>();
    private final Node root;

    public TodayView(TodayViewModel viewModel) {
        this.viewModel = viewModel;
        VBox body = Ui.column(Spacing.M, summary(), quickAddBar(), preview(), list());
        VBox.setVgrow(list, Priority.ALWAYS);
        root = Ui.screen(header(), body);

        viewModel.setOnFocusQuickAdd(() -> {
            quickAdd.requestFocus();
            quickAdd.selectAll();
        });
        viewModel.setOnOpenEditor(editor -> TaskEditorDialog.show(root.getScene().getWindow(), editor));
        viewModel.setOnOpenTimeEntries(entries -> TimeEntriesDialog.show(root.getScene().getWindow(), entries));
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
        quickAdd.requestFocus();
    }

    private Node header() {
        Label title = Ui.label("", "text-large-title");
        title.textProperty().bind(viewModel.titleProperty());
        Label subtitle = Ui.label("", "text-secondary", "text-headline");
        subtitle.textProperty().bind(viewModel.subtitleProperty());

        Button previous = iconButton(Icons.CHEVRON_LEFT, "Previous day (⌘[)", viewModel::previousDay);
        Button next = iconButton(Icons.CHEVRON_RIGHT, "Next day (⌘])", viewModel::nextDay);
        Button today = new Button("Today");
        today.setTooltip(new Tooltip("Go to today (⌘T)"));
        today.setOnAction(e -> viewModel.goToToday());

        return Ui.row(Spacing.S, Ui.column(Spacing.XS, title, subtitle), Ui.grow(), previous, today, next);
    }

    private Node summary() {
        Label text = Ui.label("", "text-secondary", "text-callout");
        text.textProperty().bind(viewModel.summaryProperty());
        ProgressBar bar = new ProgressBar();
        bar.progressProperty().bind(viewModel.progressProperty());
        bar.setPrefWidth(160);
        bar.setTooltip(new Tooltip("Tracked time against planned time"));
        HBox summary = Ui.row(Spacing.M, text, bar);
        summary.getStyleClass().add("summary");
        summary.visibleProperty().bind(viewModel.summaryProperty().isNotEmpty());
        summary.managedProperty().bind(summary.visibleProperty());
        Label overload = Ui.label("", "text-warning", "text-callout");
        overload.textProperty().bind(viewModel.overloadWarningProperty());
        overload.visibleProperty().bind(viewModel.overloadWarningProperty().isNotEmpty());
        overload.managedProperty().bind(overload.visibleProperty());
        VBox box = Ui.column(Spacing.XS, summary, overload);
        box.managedProperty().bind(summary.visibleProperty().or(overload.visibleProperty()));
        return box;
    }

    private Node quickAddBar() {
        quickAdd.getStyleClass().add("quick-add");
        quickAdd.setPromptText("Add a task — try “gym every mon,wed 1.5h #health tomorrow”");
        quickAdd.textProperty().bindBidirectional(viewModel.quickTextProperty());
        quickAdd.setOnAction(e -> viewModel.submitQuickAdd());
        quickAdd.addEventFilter(KeyEvent.KEY_PRESSED, e -> {
            if (e.getCode() == KeyCode.ESCAPE) {
                viewModel.clearQuickAdd();
                list.requestFocus();
                e.consume();
            } else if (e.getCode() == KeyCode.DOWN && !list.getItems().isEmpty()) {
                list.requestFocus();
                if (list.getSelectionModel().isEmpty()) {
                    list.getSelectionModel().select(firstItemIndex());
                }
                e.consume();
            }
        });
        return quickAdd;
    }

    private Node preview() {
        FlowPane chips = new FlowPane(Spacing.XS, Spacing.XS);
        viewModel.previewChips().addListener((ListChangeListener<String>) c ->
                chips.getChildren().setAll(viewModel.previewChips().stream().map(t -> Ui.label(t, "chip")).toList()));
        Label error = Ui.label("", "text-danger", "text-callout");
        error.textProperty().bind(viewModel.quickErrorProperty());
        VBox preview = Ui.column(Spacing.XS, chips, error);
        preview.visibleProperty().bind(viewModel.quickTextProperty().isNotEmpty());
        preview.managedProperty().bind(preview.visibleProperty());
        error.visibleProperty().bind(viewModel.quickErrorProperty().isNotEmpty());
        error.managedProperty().bind(error.visibleProperty());
        return preview;
    }

    private Node list() {
        list.setItems(viewModel.rows());
        list.getStyleClass().add("content-list");
        list.setPlaceholder(Ui.emptyState("Nothing planned", "Type above to add a task, or press ⇧⌘N for details."));
        list.setCellFactory(v -> new TodayCell());
        list.addEventFilter(KeyEvent.KEY_PRESSED, this::onListKey);
        return list;
    }

    private void onListKey(KeyEvent e) {
        AgendaItem item = selectedItem();
        if (item == null) {
            return;
        }
        TaskId id = item.task().id();
        if (MOVE_UP.match(e)) {
            viewModel.moveUp(id);
        } else if (MOVE_DOWN.match(e)) {
            viewModel.moveDown(id);
        } else if (e.getCode() == KeyCode.SPACE) {
            viewModel.toggle(item);
        } else if (e.getCode() == KeyCode.T && !e.isShortcutDown()) {
            viewModel.toggleTimer(item);
        } else if (e.getCode() == KeyCode.ENTER) {
            viewModel.edit(item);
        } else if (e.getCode() == KeyCode.BACK_SPACE || e.getCode() == KeyCode.DELETE) {
            viewModel.delete(item);
        } else {
            return;
        }
        e.consume();
    }

    private AgendaItem selectedItem() {
        return list.getSelectionModel().getSelectedItem() instanceof TodayRow.Item item ? item.item() : null;
    }

    private int firstItemIndex() {
        for (int i = 0; i < list.getItems().size(); i++) {
            if (list.getItems().get(i) instanceof TodayRow.Item) {
                return i;
            }
        }
        return 0;
    }

    private static Button iconButton(String icon, String tooltip, Runnable action) {
        Button button = new Button();
        button.setGraphic(Icons.icon(icon));
        button.getStyleClass().add("flat");
        button.setTooltip(new Tooltip(tooltip));
        button.setOnAction(e -> action.run());
        return button;
    }

    private final class TodayCell extends ListCell<TodayRow> {
        private final Circle groupSwatch = new Circle(5);
        private final Label groupName = Ui.label("", "group-title");
        private final Label groupCount = Ui.label("", "text-tertiary", "text-caption");
        private final HBox groupRow = Ui.row(Spacing.S, groupSwatch, groupName, Ui.grow(), groupCount);

        private final CheckBox check = new CheckBox();
        private final Circle itemSwatch = new Circle(3.5);
        private final Label title = Ui.label("", "task-title");
        private final Label repeat = Ui.label("↻", "repeat-glyph");
        private final Label time = Ui.label("", "text-secondary", "text-callout");
        private final Label hours = Ui.label("", "text-secondary", "text-callout");
        private final Circle runningDot = new Circle(3.5);
        private final Button timer = new Button();
        private final HBox itemRow = Ui.row(Spacing.M, check, title, repeat, Ui.grow(), runningDot, time, hours, timer);
        private final ContextMenu menu = new ContextMenu();
        private final MenuItem complete = new MenuItem();
        private final MenuItem timerItem = new MenuItem();
        private final MenuItem skip = new MenuItem("Skip This Occurrence");

        TodayCell() {
            check.setOnAction(e -> withItem(viewModel::toggle));
            repeat.setTooltip(new Tooltip());
            groupSwatch.getStyleClass().add("swatch");
            runningDot.getStyleClass().add("timer-dot");
            timer.getStyleClass().addAll("flat", "timer-button");
            timer.setTooltip(new Tooltip("Start or stop the timer (T)"));
            timer.setOnAction(e -> withItem(viewModel::toggleTimer));
            timerItem.setOnAction(e -> withItem(viewModel::toggleTimer));
            MenuItem entries = new MenuItem("Time Entries\u2026");
            entries.setOnAction(e -> withItem(viewModel::openTimeEntries));

            MenuItem edit = new MenuItem("Edit…");
            edit.setOnAction(e -> withItem(viewModel::edit));
            complete.setOnAction(e -> withItem(viewModel::toggle));
            skip.setOnAction(e -> withItem(viewModel::skip));
            MenuItem postpone = new MenuItem("Move to Next Day");
            postpone.setOnAction(e -> withItem(viewModel::postpone));
            MenuItem up = new MenuItem("Move Up");
            up.setOnAction(e -> withItem(i -> viewModel.moveUp(i.task().id())));
            MenuItem down = new MenuItem("Move Down");
            down.setOnAction(e -> withItem(i -> viewModel.moveDown(i.task().id())));
            MenuItem delete = new MenuItem("Delete");
            delete.setOnAction(e -> withItem(viewModel::delete));
            menu.getItems().setAll(edit, complete, skip, postpone, new SeparatorMenuItem(), timerItem, entries,
                    new SeparatorMenuItem(), up, down, new SeparatorMenuItem(), delete);

            setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                    withItem(viewModel::edit);
                }
            });
            installDragAndDrop();
        }

        @Override
        protected void updateItem(TodayRow row, boolean empty) {
            super.updateItem(row, empty);
            setText(null);
            pseudoClassStateChanged(GROUP, false);
            pseudoClassStateChanged(DONE, false);
            pseudoClassStateChanged(RUNNING, false);
            setContextMenu(null);
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            switch (row) {
                case TodayRow.Group group -> {
                    pseudoClassStateChanged(GROUP, true);
                    groupSwatch.setVisible(group.color() != null);
                    groupSwatch.setManaged(group.color() != null);
                    if (group.color() != null) {
                        groupSwatch.setFill(Color.web(group.color()));
                    }
                    groupName.setText(group.name());
                    groupCount.setText(group.done() + " / " + group.total());
                    setGraphic(groupRow);
                }
                case TodayRow.Item item -> {
                    AgendaItem agenda = item.item();
                    pseudoClassStateChanged(DONE, agenda.completed());
                    check.setSelected(agenda.completed());
                    title.setText(agenda.task().title());
                    boolean recurring = agenda.task().isRecurring();
                    repeat.setVisible(recurring);
                    repeat.setManaged(recurring);
                    repeat.getTooltip().setText(recurring ? Formats.recurrence(agenda.task().schedule().recurrence()) : "");
                    time.setText(agenda.occurrence().isAllDay() ? "" : Formats.time(agenda.occurrence().startTime()));
                    hours.setText(hoursText(item.tracked(), agenda.occurrence().plannedDuration()));
                    complete.setText(agenda.completed() ? "Mark Incomplete" : "Complete");
                    pseudoClassStateChanged(RUNNING, item.running());
                    runningDot.setVisible(item.running());
                    runningDot.setManaged(item.running());
                    timer.setGraphic(Icons.icon(item.running() ? Icons.STOP : Icons.PLAY));
                    timerItem.setText(item.running() ? "Stop Timer" : "Start Timer");
                    skip.setVisible(recurring);
                    setContextMenu(menu);
                    setGraphic(itemRow);
                }
            }
        }

        private void withItem(java.util.function.Consumer<AgendaItem> action) {
            if (getItem() instanceof TodayRow.Item item) {
                action.accept(item.item());
            }
        }

        private void installDragAndDrop() {
            setOnDragDetected(e -> {
                if (getItem() instanceof TodayRow.Item item) {
                    Dragboard board = startDragAndDrop(TransferMode.MOVE);
                    ClipboardContent content = new ClipboardContent();
                    content.put(TASK_ID, item.item().task().id().value());
                    board.setContent(content);
                    board.setDragView(itemRow.snapshot(new SnapshotParameters(), null));
                    e.consume();
                }
            });
            setOnDragOver(e -> {
                if (e.getGestureSource() instanceof TodayCell && e.getDragboard().hasContent(TASK_ID)) {
                    e.acceptTransferModes(TransferMode.MOVE);
                    boolean below = isEmpty() || e.getY() > getHeight() / 2;
                    pseudoClassStateChanged(DROP_ABOVE, !below);
                    pseudoClassStateChanged(DROP_BELOW, below);
                }
                e.consume();
            });
            setOnDragExited(e -> {
                pseudoClassStateChanged(DROP_ABOVE, false);
                pseudoClassStateChanged(DROP_BELOW, false);
            });
            setOnDragDropped(e -> {
                boolean done = false;
                if (e.getDragboard().getContent(TASK_ID) instanceof Long id) {
                    boolean below = isEmpty() || e.getY() > getHeight() / 2;
                    int index = isEmpty() ? list.getItems().size() - 1 : getIndex();
                    viewModel.drop(TaskId.of(id), index, below);
                    done = true;
                }
                e.setDropCompleted(done);
                e.consume();
            });
        }
    }

    /** "45m / 1h 30m" when both exist, otherwise whichever is known. */
    static String hoursText(Duration tracked, Duration planned) {
        boolean hasTracked = tracked != null && !tracked.isZero();
        if (hasTracked && planned != null) {
            return Formats.duration(tracked) + " / " + Formats.duration(planned);
        }
        if (hasTracked) {
            return Formats.duration(tracked) + " tracked";
        }
        return planned == null ? "" : Formats.duration(planned);
    }
}
