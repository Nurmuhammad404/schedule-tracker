package app.service;

/** Delivers a user-visible notification outside the app window. Implementations must not block for long. */
@FunctionalInterface
public interface Notifier {

    void show(String title, String message);
}
