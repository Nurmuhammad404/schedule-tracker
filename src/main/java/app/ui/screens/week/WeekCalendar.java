package app.ui.screens.week;

import app.service.AgendaItem;
import app.ui.Formats;
import app.ui.Spacing;
import app.ui.Ui;
import app.ui.screens.week.WeekViewModel.Day;
import app.ui.screens.week.WeekViewModel.PlannedBlock;
import app.ui.screens.week.WeekViewModel.TrackedBlock;
import java.time.Duration;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.geometry.Insets;
import javafx.geometry.Point2D;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Seven-day time grid. Planned blocks can be dragged to another time or day and resized from their
 * bottom edge; untimed items can be dragged from the all-day strip into the grid. Everything snaps to
 * {@value #SNAP_MINUTES} minutes. Tracked time is drawn as a narrow bar along each day's right edge.
 */
final class WeekCalendar extends VBox {

    static final double HOUR_HEIGHT = 44;
    static final double GUTTER = 52;
    static final int SNAP_MINUTES = 15;
    private static final double TRACK_WIDTH = 7;
    private static final double RESIZE_ZONE = 6;
    private static final double DRAG_THRESHOLD = 3;
    private static final int FIRST_VISIBLE_HOUR = 7;

    private enum Mode { MOVE, RESIZE, SCHEDULE }

    /** Where a node sits in the grid; preview fields hold live drag state. */
    private static final class Placement {
        final int day;
        final int start;
        final int end;
        int column;
        int columns = 1;
        boolean tracked;
        int previewDay;
        int previewStart;
        int previewEnd;

        Placement(int day, int start, int end) {
            this.day = day;
            this.start = start;
            this.end = end;
            reset();
        }

        void reset() {
            previewDay = day;
            previewStart = start;
            previewEnd = end;
        }
    }

    private final class Drag {
        final Mode mode;
        final AgendaItem item;
        final Region node;
        final Placement placement;
        final double x0;
        final double y0;
        boolean moved;

        Drag(Mode mode, AgendaItem item, Region node, Placement placement, double x0, double y0) {
            this.mode = mode;
            this.item = item;
            this.node = node;
            this.placement = placement;
            this.x0 = x0;
            this.y0 = y0;
        }
    }

    private final WeekViewModel viewModel;
    private final HBox header = new HBox();
    private final HBox allDay = new HBox();
    private final Grid grid = new Grid();
    private final ScrollPane scroll = new ScrollPane(grid);
    private Drag drag;
    private boolean scrolledToMorning;

    WeekCalendar(WeekViewModel viewModel) {
        this.viewModel = viewModel;
        getStyleClass().add("calendar");
        header.getStyleClass().add("calendar-header");
        allDay.getStyleClass().add("calendar-all-day");

        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
        scroll.getStyleClass().add("calendar-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        // Keep header columns aligned with the grid despite the vertical scroll bar.
        scroll.viewportBoundsProperty().addListener((obs, old, bounds) -> {
            double bar = Math.max(0, scroll.getWidth() - bounds.getWidth() - scroll.snappedLeftInset() - scroll.snappedRightInset());
            header.setPadding(new Insets(0, bar, 0, 0));
            allDay.setPadding(new Insets(0, bar, 0, 0));
        });

        getChildren().addAll(header, allDay, scroll);
        viewModel.days().addListener((ListChangeListener<Day>) c -> rebuild());
        rebuild();
    }

    /** Called periodically so the "now" line moves and running timers grow. */
    void refreshNow() {
        grid.requestLayout();
    }

    private void rebuild() {
        List<Day> days = viewModel.days();
        rebuildHeader(days);
        rebuildAllDay(days);
        grid.rebuild(days);
        if (!scrolledToMorning && !days.isEmpty()) {
            scrolledToMorning = true;
            Platform.runLater(() -> {
                double max = grid.getHeight() - scroll.getViewportBounds().getHeight();
                scroll.setVvalue(max <= 0 ? 0 : Math.min(1, FIRST_VISIBLE_HOUR * HOUR_HEIGHT / max));
            });
        }
    }

    private void rebuildHeader(List<Day> days) {
        header.getChildren().setAll(spacer());
        for (Day day : days) {
            Label name = Ui.label(Formats.shortDay(day.date()), "day-name");
            Label totals = Ui.label(Formats.duration(day.plannedTotal()) + " · " + Formats.duration(day.trackedTotal()),
                    "text-tertiary", "text-caption");
            if (day.today()) {
                name.getStyleClass().add("today");
            }
            String tip = "Planned " + Formats.duration(day.plannedTotal()) + ", tracked " + Formats.duration(day.trackedTotal());
            if (day.overloaded()) {
                totals.getStyleClass().add("overloaded");
                tip += "\nOver the " + Formats.duration(viewModel.dailyLimit()) + " daily limit";
            }
            Tooltip.install(totals, new Tooltip(tip));
            header.getChildren().add(column(Ui.column(0, name, totals)));
        }
    }

    private void rebuildAllDay(List<Day> days) {
        Label label = Ui.label("all-day", "hour-label");
        label.setMinWidth(GUTTER);
        label.setPrefWidth(GUTTER);
        allDay.getChildren().setAll(label);
        for (int d = 0; d < days.size(); d++) {
            VBox items = new VBox(2);
            for (WeekViewModel.UntimedItem untimed : days.get(d).untimed()) {
                items.getChildren().add(untimedChip(untimed.item(), untimed.color()));
            }
            allDay.getChildren().add(column(items));
        }
    }

    private Label untimedChip(AgendaItem item, String color) {
        Label chip = Ui.label(item.task().title(), "untimed-chip");
        chip.setStyle(blockColor(color));
        chip.setMaxWidth(Double.MAX_VALUE);
        if (item.completed()) {
            chip.getStyleClass().add("done");
        }
        chip.setTooltip(new Tooltip("Drag into the grid to give it a time"));
        chip.setOnMousePressed(e -> {
            if (e.getButton() == MouseButton.PRIMARY) {
                drag = new Drag(Mode.SCHEDULE, item, null, null, e.getSceneX(), e.getSceneY());
                e.consume();
            }
        });
        chip.setOnMouseDragged(e -> {
            if (drag != null && drag.mode == Mode.SCHEDULE) {
                grid.previewSchedule(item, grid.sceneToLocal(e.getSceneX(), e.getSceneY()));
                drag.moved = true;
                e.consume();
            }
        });
        chip.setOnMouseReleased(e -> {
            if (drag != null && drag.mode == Mode.SCHEDULE) {
                grid.finishSchedule(item);
                drag = null;
                e.consume();
            }
        });
        chip.setOnMouseClicked(e -> {
            if (e.getClickCount() == 2) {
                viewModel.edit(item);
            }
        });
        chip.setContextMenu(itemMenu(item));
        return chip;
    }

    private static Region spacer() {
        Region spacer = new Region();
        spacer.setMinWidth(GUTTER);
        spacer.setPrefWidth(GUTTER);
        return spacer;
    }

    private static Node column(Node content) {
        VBox column = new VBox(content);
        column.setPadding(new Insets(Spacing.XS, Spacing.XS, Spacing.XS, Spacing.XS));
        column.setPrefWidth(0);
        HBox.setHgrow(column, Priority.ALWAYS);
        return column;
    }

    private ContextMenu itemMenu(AgendaItem item) {
        MenuItem edit = new MenuItem("Edit…");
        edit.setOnAction(e -> viewModel.edit(item));
        MenuItem complete = new MenuItem(item.completed() ? "Mark Incomplete" : "Complete");
        complete.setOnAction(e -> viewModel.toggle(item));
        MenuItem timer = new MenuItem("Start/Stop Timer");
        timer.setOnAction(e -> viewModel.toggleTimer(item));
        return new ContextMenu(edit, complete, timer);
    }

    private static String blockColor(String color) {
        return "-block-color: " + (color == null ? "#8E8E93" : color) + ";";
    }

    private static int snap(double minutes) {
        return (int) Math.round(minutes / SNAP_MINUTES) * SNAP_MINUTES;
    }

    /** The scrollable hour grid with blocks positioned in {@link #layoutChildren()}. */
    private final class Grid extends Pane {
        private final List<Region> hourLines = new ArrayList<>();
        private final List<Region> halfHourLines = new ArrayList<>();
        private final List<Label> hourLabels = new ArrayList<>();
        private final List<Region> dayLines = new ArrayList<>();
        private final Region todayColumn = decoration("today-column");
        private final Region nowLine = decoration("now-line");
        private final Region ghost = decoration("planned-block", "ghost");
        private final Placement ghostPlacement = new Placement(0, 0, 0);
        private final List<Node> blocks = new ArrayList<>();
        private int todayIndex = -1;
        private List<Day> days = List.of();

        Grid() {
            getStyleClass().add("calendar-grid");
            setPrefHeight(24 * HOUR_HEIGHT);
            setMinHeight(24 * HOUR_HEIGHT);
            for (int h = 0; h < 24; h++) {
                hourLines.add(decoration("hour-line"));
                halfHourLines.add(decoration("half-hour-line"));
                Label label = Ui.label(h == 0 ? "" : Formats.time(LocalTime.of(h, 0)), "hour-label");
                label.setMouseTransparent(true);
                hourLabels.add(label);
            }
            for (int d = 0; d < 7; d++) {
                dayLines.add(decoration("day-line"));
            }
            ghost.setVisible(false);
            setOnMouseClicked(this::onEmptyClick);
        }

        void rebuild(List<Day> newDays) {
            days = List.copyOf(newDays);
            blocks.clear();
            todayIndex = -1;
            for (int d = 0; d < days.size(); d++) {
                Day day = days.get(d);
                if (day.today()) {
                    todayIndex = d;
                }
                List<BlockLayout.Interval> intervals = day.planned().stream()
                        .map(b -> new BlockLayout.Interval(b.startMinute(), b.endMinute())).toList();
                List<BlockLayout.Slot> slots = BlockLayout.assign(intervals);
                for (int i = 0; i < day.planned().size(); i++) {
                    blocks.add(plannedNode(day.planned().get(i), d, slots.get(i)));
                }
                for (TrackedBlock tracked : day.tracked()) {
                    blocks.add(trackedNode(tracked, d));
                }
            }
            List<Node> children = new ArrayList<>();
            children.add(todayColumn);
            children.addAll(halfHourLines);
            children.addAll(hourLines);
            children.addAll(dayLines);
            children.addAll(hourLabels);
            children.addAll(blocks);
            children.add(nowLine);
            children.add(ghost);
            getChildren().setAll(children);
            requestLayout();
        }

        private Region plannedNode(PlannedBlock block, int day, BlockLayout.Slot slot) {
            AgendaItem item = block.item();
            Label title = Ui.label(item.task().title(), "block-title");
            String range = Formats.time(LocalTime.of(block.startMinute() / 60, block.startMinute() % 60))
                    + (block.estimated() ? "" : " – " + Formats.time(endTime(block.endMinute())));
            Label time = Ui.label(range, "block-time");
            Label tracked = Ui.label(block.tracked().isZero() ? "" : Formats.duration(block.tracked()) + " tracked", "block-time");
            tracked.setVisible(!block.tracked().isZero());
            VBox node = new VBox(0, title, time, tracked);
            node.getStyleClass().add("planned-block");
            if (block.estimated()) {
                node.getStyleClass().add("estimated");
            }
            if (item.completed()) {
                node.getStyleClass().add("done");
            }
            node.setStyle(blockColor(block.color()));
            Placement placement = new Placement(day, block.startMinute(), block.endMinute());
            placement.column = slot.column();
            placement.columns = slot.columns();
            node.setUserData(placement);
            Tooltip.install(node, new Tooltip(item.task().title() + "\n" + range
                    + (block.estimated() ? "\nNo planned duration; drag the bottom edge to set one" : "")));
            ContextMenu menu = itemMenu(item);
            node.setOnContextMenuRequested(e -> menu.show(node, e.getScreenX(), e.getScreenY()));
            installBlockDrag(node, item, placement, block.estimated());
            return node;
        }

        private Region trackedNode(TrackedBlock block, int day) {
            Region node = new Region();
            node.getStyleClass().add("tracked-block");
            if (block.running()) {
                node.getStyleClass().add("running");
            }
            node.setStyle(blockColor(block.color()));
            Placement placement = new Placement(day, block.startMinute(), block.endMinute());
            placement.tracked = true;
            node.setUserData(placement);
            Tooltip.install(node, new Tooltip("Tracked: " + block.title() + "\n"
                    + Formats.time(LocalTime.of(block.startMinute() / 60, block.startMinute() % 60)) + " – "
                    + (block.running() ? "now" : Formats.time(endTime(block.endMinute())))));
            return node;
        }

        private void installBlockDrag(Region node, AgendaItem item, Placement placement, boolean estimated) {
            node.setOnMouseMoved(e -> node.setCursor(e.getY() > node.getHeight() - RESIZE_ZONE ? Cursor.S_RESIZE : Cursor.DEFAULT));
            node.setOnMousePressed(e -> {
                if (e.getButton() != MouseButton.PRIMARY) {
                    return;
                }
                Mode mode = e.getY() > node.getHeight() - RESIZE_ZONE ? Mode.RESIZE : Mode.MOVE;
                drag = new Drag(mode, item, node, placement, e.getSceneX(), e.getSceneY());
                node.toFront();
                e.consume();
            });
            node.setOnMouseDragged(e -> {
                if (drag == null || drag.node != node) {
                    return;
                }
                double dx = e.getSceneX() - drag.x0;
                double dy = e.getSceneY() - drag.y0;
                if (!drag.moved && Math.hypot(dx, dy) < DRAG_THRESHOLD) {
                    return;
                }
                drag.moved = true;
                node.getStyleClass().add("dragging");
                int deltaMinutes = snap(dy / HOUR_HEIGHT * 60);
                if (drag.mode == Mode.MOVE) {
                    int length = placement.end - placement.start;
                    placement.previewDay = clamp(placement.day + (int) Math.round(dx / dayWidth()), 0, 6);
                    placement.previewStart = clamp(placement.start + deltaMinutes, 0,
                            WeekViewModel.MINUTES_PER_DAY - WeekViewModel.MIN_DURATION_MINUTES);
                    placement.previewEnd = Math.min(WeekViewModel.MINUTES_PER_DAY, placement.previewStart + length);
                } else {
                    placement.previewEnd = clamp(placement.end + deltaMinutes,
                            placement.start + WeekViewModel.MIN_DURATION_MINUTES, WeekViewModel.MINUTES_PER_DAY);
                }
                requestLayout();
                e.consume();
            });
            node.setOnMouseReleased(e -> {
                if (drag == null || drag.node != node) {
                    return;
                }
                Drag finished = drag;
                drag = null;
                node.getStyleClass().remove("dragging");
                if (finished.moved) {
                    if (finished.mode == Mode.MOVE) {
                        if (placement.previewDay != placement.day || placement.previewStart != placement.start) {
                            viewModel.reschedule(item, days.get(placement.previewDay).date(), placement.previewStart);
                        }
                    } else if (placement.previewEnd != placement.end || estimated) {
                        viewModel.resize(item, placement.previewEnd - placement.start);
                    }
                }
                e.consume();
            });
            node.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2) {
                    viewModel.edit(item);
                }
                e.consume();
            });
        }

        void previewSchedule(AgendaItem item, Point2D point) {
            boolean inside = point.getX() > GUTTER && point.getX() < getWidth() && point.getY() >= 0 && point.getY() < getHeight();
            ghost.setVisible(inside && !days.isEmpty());
            if (!ghost.isVisible()) {
                return;
            }
            int day = clamp((int) ((point.getX() - GUTTER) / dayWidth()), 0, days.size() - 1);
            int start = clamp(snap(point.getY() / HOUR_HEIGHT * 60), 0,
                    WeekViewModel.MINUTES_PER_DAY - WeekViewModel.MIN_DURATION_MINUTES);
            Duration length = item.occurrence().plannedDuration() != null ? item.occurrence().plannedDuration() : WeekViewModel.ESTIMATE;
            ghostPlacement.previewDay = day;
            ghostPlacement.previewStart = start;
            ghostPlacement.previewEnd = Math.min(WeekViewModel.MINUTES_PER_DAY, start + (int) length.toMinutes());
            requestLayout();
        }

        void finishSchedule(AgendaItem item) {
            if (ghost.isVisible()) {
                viewModel.reschedule(item, days.get(ghostPlacement.previewDay).date(), ghostPlacement.previewStart);
            }
            ghost.setVisible(false);
        }

        private void onEmptyClick(MouseEvent e) {
            if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && e.getX() > GUTTER && !days.isEmpty()) {
                int day = clamp((int) ((e.getX() - GUTTER) / dayWidth()), 0, days.size() - 1);
                int minute = clamp((int) (e.getY() / HOUR_HEIGHT * 60) / 30 * 30, 0, WeekViewModel.MINUTES_PER_DAY - 30);
                viewModel.newTaskAt(days.get(day).date(), minute);
            }
        }

        private double dayWidth() {
            return Math.max(1, (getWidth() - GUTTER) / 7);
        }

        @Override
        protected void layoutChildren() {
            double width = getWidth();
            double dayWidth = dayWidth();
            for (int h = 0; h < 24; h++) {
                double y = Math.round(h * HOUR_HEIGHT);
                hourLines.get(h).resizeRelocate(GUTTER, y, width - GUTTER, 1);
                halfHourLines.get(h).resizeRelocate(GUTTER, Math.round(y + HOUR_HEIGHT / 2), width - GUTTER, 1);
                Label label = hourLabels.get(h);
                double labelHeight = label.prefHeight(-1);
                label.resizeRelocate(0, y - labelHeight / 2, GUTTER - Spacing.S, labelHeight);
            }
            for (int d = 0; d < 7; d++) {
                dayLines.get(d).resizeRelocate(Math.round(GUTTER + d * dayWidth), 0, 1, getHeight());
            }
            todayColumn.setVisible(todayIndex >= 0);
            nowLine.setVisible(todayIndex >= 0);
            if (todayIndex >= 0) {
                todayColumn.resizeRelocate(GUTTER + todayIndex * dayWidth, 0, dayWidth, getHeight());
                double y = viewModel.nowMinute() / 60.0 * HOUR_HEIGHT;
                nowLine.resizeRelocate(GUTTER + todayIndex * dayWidth, y - 1, dayWidth, 2);
            }
            for (Node block : blocks) {
                Placement p = (Placement) block.getUserData();
                if (p.tracked) {
                    double x = GUTTER + (p.day + 1) * dayWidth - TRACK_WIDTH - 1;
                    position(block, x, p.start, p.end, TRACK_WIDTH, 3);
                } else {
                    double usable = dayWidth - TRACK_WIDTH - 6;
                    double columnWidth = usable / p.columns;
                    boolean dragging = drag != null && drag.node == block;
                    int day = dragging ? p.previewDay : p.day;
                    double x = GUTTER + day * dayWidth + 2 + (dragging ? 0 : p.column * columnWidth);
                    double w = dragging ? usable : columnWidth - 2;
                    position(block, x, dragging ? p.previewStart : p.start, dragging ? p.previewEnd : p.end, w, 18);
                    if (!dragging) {
                        p.reset();
                    }
                }
            }
            if (ghost.isVisible()) {
                position(ghost, GUTTER + ghostPlacement.previewDay * dayWidth + 2, ghostPlacement.previewStart,
                        ghostPlacement.previewEnd, dayWidth - TRACK_WIDTH - 6, 18);
            }
        }

        private void position(Node node, double x, int startMinute, int endMinute, double width, double minHeight) {
            double y = startMinute / 60.0 * HOUR_HEIGHT;
            double height = Math.max(minHeight, (endMinute - startMinute) / 60.0 * HOUR_HEIGHT - 1);
            node.resizeRelocate(Math.round(x), Math.round(y) + 1, Math.max(1, width), height);
        }
    }

    private static LocalTime endTime(int minute) {
        return minute >= WeekViewModel.MINUTES_PER_DAY ? LocalTime.MIDNIGHT : LocalTime.of(minute / 60, minute % 60);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** A purely visual element that never takes mouse events. */
    private static Region decoration(String... classes) {
        Region region = new Region();
        region.getStyleClass().addAll(classes);
        region.setMouseTransparent(true);
        return region;
    }
}
