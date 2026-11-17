package app.ui;

import app.infra.Background;
import app.service.EventBus;
import java.util.Objects;
import java.util.concurrent.Executor;

/**
 * What every view model needs to stay off the FX thread and refresh on change.
 *
 * @param fx runs on the FX thread ({@code Platform::runLater}); tests pass a direct executor
 */
public record UiSupport(Background background, Executor fx, EventBus bus, ErrorReporter errors) {

    public UiSupport {
        Objects.requireNonNull(background, "background");
        Objects.requireNonNull(fx, "fx");
        Objects.requireNonNull(bus, "bus");
        Objects.requireNonNull(errors, "errors");
    }
}
