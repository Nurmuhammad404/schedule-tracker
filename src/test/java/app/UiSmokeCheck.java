package app;

import app.domain.CategoryDraft;
import app.domain.Recurrence;
import app.domain.Schedule;
import app.domain.Task;
import app.domain.TaskDraft;
import app.infra.AppPaths;
import app.service.settings.ThemePreference;
import app.ui.shell.Screen;
import de.jangassen.jfa.appkit.NSApplication;
import de.jangassen.jfa.appkit.NSMenu;
import de.jangassen.jfa.foundation.Foundation;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.scene.image.PixelReader;
import javafx.scene.image.WritableImage;
import javafx.stage.Stage;
import javax.imageio.ImageIO;

/**
 * Manual UI check, not a unit test: launches the real app against a throwaway data folder with
 * sample data, snapshots every screen in light and dark to PNG, prints the native menu bar, and exits.
 * Usage: scripts/ui-smoke.sh [output-dir]
 */
public final class UiSmokeCheck extends App {

    private static Path output;

    public static void main(String[] args) {
        Path data;
        try {
            output = Files.createDirectories(Path.of(args.length > 0 ? args[0] : "target/ui-smoke"));
            data = Files.createTempDirectory("schedule-tracker-smoke");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.setProperty(AppPaths.DATA_DIR_PROPERTY, data.resolve("data").toString());
        System.setProperty(AppPaths.LOG_DIR_PROPERTY, data.resolve("logs").toString());
        launch(UiSmokeCheck.class, args);
    }

    @Override
    public void init() {
        super.init();
        seed();
    }

    @Override
    public void start(Stage stage) {
        super.start(stage);
        Foundation.invoke(Foundation.invoke("NSApplication", "sharedApplication"), "activateIgnoringOtherApps:", true);

        List<Runnable> steps = new ArrayList<>();
        for (ThemePreference theme : List.of(ThemePreference.LIGHT, ThemePreference.DARK)) {
            for (Screen screen : Screen.values()) {
                steps.add(() -> {
                    theme().preferenceProperty().set(theme);
                    shell().select(screen);
                });
                steps.add(() -> snapshot(stage, theme.name().toLowerCase() + "-" + screen.name().toLowerCase()));
                if (screen == Screen.STATS || screen == Screen.SETTINGS) {
                    String name = theme.name().toLowerCase() + "-" + screen.name().toLowerCase() + "-lower";
                    steps.add(() -> ((javafx.scene.control.ScrollPane) stage.getScene().lookup(".plain-scroll")).setVvalue(1));
                    steps.add(() -> snapshot(stage, name));
                }
                if (screen == Screen.TODAY) {
                    String prefix = theme.name().toLowerCase();
                    steps.add(() -> today().quickTextProperty().set("gym every mon,wed 1.5h #health tomorrow"));
                    steps.add(() -> snapshot(stage, prefix + "-today-quickadd"));
                    steps.add(() -> {
                        today().clearQuickAdd();
                        // Dialogs block in showAndWait, which is not allowed inside an animation callback.
                        Platform.runLater(() -> today().edit(today().rows().stream()
                                .filter(r -> r instanceof app.ui.screens.today.TodayRow.Item)
                                .map(r -> ((app.ui.screens.today.TodayRow.Item) r).item())
                                .filter(i -> i.task().title().equals("Gym")).findFirst().orElseThrow()));
                    });
                    steps.add(() -> snapshotDialog(prefix + "-editor"));
                }
            }
        }
        steps.add(() -> stage.requestFocus());
        steps.add(UiSmokeCheck::printMenus);
        steps.add(this::printStatusItem);
        steps.add(() -> clickStatusItem("Quick Add\u2026"));
        steps.add(() -> {
            System.out.println("quick add panel showing: " + (quickAddPanel() != null && quickAddPanel().isShowing()));
            javafx.stage.Window.getWindows().stream()
                    .filter(w -> w instanceof Stage s && "Quick Add".equals(s.getTitle()))
                    .findFirst()
                    .ifPresent(w -> {
                        var field = (javafx.scene.control.TextField) w.getScene().lookup(".quick-add");
                        field.setText("water plants every 3 days at 8am #home");
                    });
        });
        steps.add(() -> javafx.stage.Window.getWindows().stream()
                .filter(w -> w instanceof Stage s && "Quick Add".equals(s.getTitle()))
                .findFirst()
                .ifPresent(w -> {
                    write(w.getScene().snapshot(null), "quick-add-panel");
                    w.hide();
                }));
        steps.add(() -> theme().preferenceProperty().set(ThemePreference.SYSTEM));
        steps.add(Platform::exit);

        Timeline timeline = new Timeline();
        for (int i = 0; i < steps.size(); i++) {
            Runnable step = steps.get(i);
            timeline.getKeyFrames().add(new KeyFrame(javafx.util.Duration.millis(600 + i * 350.0), e -> step.run()));
        }
        timeline.play();
    }

    private void seed() {
        AppContext ctx = context();
        LocalDate today = LocalDate.now(ctx.clock());
        var health = ctx.categories().create(new CategoryDraft("Health", "#34C759", 0));
        var work = ctx.categories().create(new CategoryDraft("Work", "#007AFF", 1));
        ctx.categories().create(new CategoryDraft("Learning", "#AF52DE", 2));
        Task gym = ctx.tasks().create(new TaskDraft(health.id(), "Gym", "", Schedule.repeating(today, LocalTime.of(7, 0),
                Recurrence.weekly(today.getDayOfWeek(), DayOfWeek.SATURDAY)), Duration.ofMinutes(90), 0));
        ctx.tasks().create(new TaskDraft(work.id(), "Write quarterly report", "", Schedule.once(today, LocalTime.of(10, 0)),
                Duration.ofHours(2), 1));
        ctx.tasks().create(new TaskDraft(null, "Call the dentist", "", Schedule.once(today), null, 2));
        ctx.tasks().create(new TaskDraft(work.id(), "Inbox zero", "", Schedule.repeating(today.minusDays(3), Recurrence.daily()),
                Duration.ofMinutes(30), 3));
        ctx.completions().toggle(gym.id(), today);
        var zone = ctx.clock().getZone();
        var start = today.atTime(7, 0).atZone(zone).toInstant();
        ctx.timeTracking().addManual(gym.id(), start, start.plus(Duration.ofMinutes(75)), "");
        LocalDate monday = today.with(java.time.temporal.TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        Task review = ctx.tasks().create(new TaskDraft(work.id(), "Design review", "", Schedule.once(monday.plusDays(2),
                LocalTime.of(13, 0)), Duration.ofMinutes(90), 4));
        ctx.tasks().create(new TaskDraft(work.id(), "1:1 with Sam", "", Schedule.once(monday.plusDays(2),
                LocalTime.of(13, 30)), Duration.ofMinutes(30), 5));
        ctx.tasks().create(new TaskDraft(health.id(), "Run", "", Schedule.repeating(monday, LocalTime.of(18, 0),
                Recurrence.weekly(DayOfWeek.TUESDAY, DayOfWeek.THURSDAY)), Duration.ofMinutes(45), 6));
        var reviewStart = monday.plusDays(2).atTime(13, 10).atZone(zone).toInstant();
        if (reviewStart.isBefore(ctx.clock().instant())) {
            ctx.timeTracking().addManual(review.id(), reviewStart, reviewStart.plus(Duration.ofMinutes(70)), "");
        }
        // Keep smoke runs out of the real Notification Center.
        ctx.settings().set(app.service.settings.AppSettings.REMINDERS_ENABLED, false);
        ctx.settings().set(app.service.settings.AppSettings.OVERLOAD_WARNINGS, false);
        ctx.categories().setWeeklyGoal(work.id(), Duration.ofHours(12));
        ctx.categories().setWeeklyGoal(health.id(), Duration.ofHours(3));
        // A few past days of history so streaks, trend and heatmap have something to show.
        Task journal = ctx.tasks().create(new TaskDraft(null, "Journal", "", Schedule.repeating(today.minusDays(40),
                Recurrence.daily()), Duration.ofMinutes(10), 7));
        for (int d = 40; d >= 1; d--) {
            if (d % 9 != 0) {
                ctx.completions().setCompleted(journal.id(), today.minusDays(d), true);
            }
        }
        for (int d = 1; d <= 6; d++) {
            var day = today.minusDays(d).atTime(9, 0).atZone(zone).toInstant();
            ctx.timeTracking().addManual(review.id(), day, day.plus(Duration.ofMinutes(60 + d * 20)), "");
        }
        ctx.timeTracking().start(gym.id());
    }

    private app.ui.screens.today.TodayViewModel today() {
        return (app.ui.screens.today.TodayViewModel) shellView().current().viewModel();
    }

    private static void snapshotDialog(String name) {
        javafx.stage.Window dialog = javafx.stage.Window.getWindows().stream()
                .filter(w -> w instanceof Stage s && s.getOwner() != null).findFirst().orElseThrow();
        write(dialog.getScene().snapshot(null), name);
        dialog.hide();
    }

    private static void snapshot(Stage stage, String name) {
        write(stage.getScene().snapshot(null), name);
    }

    private static void write(WritableImage image, String name) {
        PixelReader pixels = image.getPixelReader();
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        BufferedImage buffered = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                buffered.setRGB(x, y, pixels.getArgb(x, y));
            }
        }
        try {
            ImageIO.write(buffered, "png", output.resolve(name + ".png").toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        System.out.println("snapshot " + name);
    }

    private void printStatusItem() {
        var extra = menuBarExtra();
        if (extra == null) {
            System.out.println("status item: not installed");
            return;
        }
        System.out.println("status item title: " + extra.title());
        System.out.println("status item menu: " + String.join(" | ", nativeTitles(extra.nativeMenu())));
    }

    private void clickStatusItem(String title) {
        var menu = menuBarExtra().nativeMenu();
        List<String> titles = nativeTitles(menu);
        int index = titles.indexOf(title);
        System.out.println("clicking native item " + index + " (" + title + ")");
        Foundation.invoke(menu, "performActionForItemAtIndex:", index);
    }

    private static List<String> nativeTitles(de.jangassen.jfa.foundation.ID menu) {
        List<String> titles = new ArrayList<>();
        long count = Foundation.invoke(menu, "numberOfItems").longValue();
        for (int i = 0; i < count; i++) {
            var item = Foundation.invoke(menu, "itemAtIndex:", i);
            var title = Foundation.invoke(item, "title");
            var utf8 = Foundation.invoke(title, "UTF8String");
            String text = new com.sun.jna.Pointer(utf8.longValue()).getString(0);
            titles.add(text.isEmpty() ? "\u2014" : text);
        }
        return titles;
    }

    private static void printMenus() {
        NSMenu main = NSApplication.sharedApplication().mainMenu();
        for (int m = 0; m < main.numberOfItems(); m++) {
            var top = main.itemAtIndex(m);
            StringBuilder line = new StringBuilder("menu ").append(m == 0 ? "<app>" : top.title()).append(": ");
            NSMenu sub = top.submenu();
            for (int i = 0; sub != null && i < sub.numberOfItems(); i++) {
                var item = sub.itemAtIndex(i);
                if (item.title().isEmpty()) {
                    line.append("— ");
                    continue;
                }
                line.append(item.title());
                if (!item.keyEquivalent().isEmpty()) {
                    int mask = item.keyEquivalentModifierMask();
                    line.append(" [").append((mask & 0x20000) != 0 ? "⇧" : "").append((mask & 0x80000) != 0 ? "⌥" : "")
                            .append((mask & 0x100000) != 0 ? "⌘" : "").append(item.keyEquivalent().toUpperCase()).append(']');
                }
                line.append(" | ");
            }
            System.out.println(line);
        }
    }
}
