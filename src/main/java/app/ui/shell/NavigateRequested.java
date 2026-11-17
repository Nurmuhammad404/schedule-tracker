package app.ui.shell;

/** Previous/next/today from the View menu; the visible screen interprets it (a day, a week). */
public record NavigateRequested(Direction direction) {

    public enum Direction { PREVIOUS, NEXT, TODAY }
}
