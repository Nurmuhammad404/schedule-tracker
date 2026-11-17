package app.service;

/**
 * Published after a commit that changed data. Coarse on purpose: views re-query what they show
 * rather than patching state from event payloads. Subscribe to {@code DataChanged.class} for all.
 */
public sealed interface DataChanged {

    Tasks TASKS = new Tasks();
    Categories CATEGORIES = new Categories();
    Completions COMPLETIONS = new Completions();
    TimeEntries TIME_ENTRIES = new TimeEntries();

    record Tasks() implements DataChanged {
    }

    record Categories() implements DataChanged {
    }

    record Completions() implements DataChanged {
    }

    record TimeEntries() implements DataChanged {
    }
}
