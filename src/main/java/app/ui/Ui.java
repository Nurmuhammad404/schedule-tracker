package app.ui;

import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/** Small builders that keep view code declarative and on the design tokens. */
public final class Ui {

    private Ui() {
    }

    public static Label label(String text, String... styleClasses) {
        Label label = new Label(text);
        label.getStyleClass().addAll(styleClasses);
        return label;
    }

    public static VBox column(double spacing, Node... children) {
        return new VBox(spacing, children);
    }

    public static HBox row(double spacing, Node... children) {
        HBox row = new HBox(spacing, children);
        row.setAlignment(Pos.CENTER_LEFT);
        return row;
    }

    public static Region grow() {
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        VBox.setVgrow(spacer, Priority.ALWAYS);
        return spacer;
    }

    /** Standard screen layout: title block, then content filling the rest. */
    public static VBox screen(Node header, Node content) {
        VBox root = new VBox(Spacing.L, header, content);
        root.setPadding(new Insets(Spacing.XL, Spacing.XXL, Spacing.XL, Spacing.XXL));
        root.getStyleClass().add("screen");
        VBox.setVgrow(content, Priority.ALWAYS);
        return root;
    }

    /** @param subtitle may be null */
    public static VBox header(String title, Node subtitle) {
        VBox header = new VBox(Spacing.XS, label(title, "text-large-title"));
        if (subtitle != null) {
            header.getChildren().add(subtitle);
        }
        header.getStyleClass().add("screen-header");
        return header;
    }

    public static VBox emptyState(String title, String detail) {
        VBox box = new VBox(Spacing.S, label(title, "text-headline"), label(detail, "text-secondary"));
        box.setAlignment(Pos.CENTER);
        box.getStyleClass().add("empty-state");
        return box;
    }
}
