package app.domain;

/** A quick-add line that cannot become a task; the message is written for the user. */
public class QuickAddException extends IllegalArgumentException {

    public QuickAddException(String message) {
        super(message);
    }
}
