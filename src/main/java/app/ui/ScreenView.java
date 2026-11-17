package app.ui;

import javafx.scene.Node;

/** A screen: its root node and the view model that drives it. */
public interface ScreenView {

    Node root();

    ViewModel viewModel();

    /** Moves keyboard focus to the screen's primary control. */
    default void focusPrimary() {
    }
}
