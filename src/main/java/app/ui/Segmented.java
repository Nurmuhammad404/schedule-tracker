package app.ui;

import java.util.List;
import java.util.function.Function;
import javafx.beans.property.ObjectProperty;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.layout.HBox;

/** A macOS-style segmented control bound to a property. Exactly one segment is always selected. */
public final class Segmented<T> extends HBox {

    public Segmented(ObjectProperty<T> value, List<T> options, Function<T, String> label) {
        getStyleClass().add("segmented");
        ToggleGroup group = new ToggleGroup();
        for (int i = 0; i < options.size(); i++) {
            T option = options.get(i);
            ToggleButton button = new ToggleButton(label.apply(option));
            button.setUserData(option);
            button.setToggleGroup(group);
            if (i == 0) {
                button.getStyleClass().add("first");
            }
            if (i == options.size() - 1) {
                button.getStyleClass().add("last");
            }
            getChildren().add(button);
        }
        select(group, value.get());
        group.selectedToggleProperty().addListener((obs, old, now) -> {
            if (now == null) {
                group.selectToggle(old);
            } else {
                @SuppressWarnings("unchecked")
                T selected = (T) now.getUserData();
                value.set(selected);
            }
        });
        value.addListener((obs, old, now) -> select(group, now));
    }

    private static void select(ToggleGroup group, Object value) {
        group.getToggles().stream()
                .filter(t -> t.getUserData().equals(value))
                .findFirst()
                .ifPresent(group::selectToggle);
    }
}
