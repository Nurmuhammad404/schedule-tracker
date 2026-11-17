package app.ui;

import app.service.ServiceFixture;
import app.testing.DirectBackground;

/** Services on in-memory fakes plus a UiSupport that runs everything inline on the test thread. */
public final class UiFixture {

    public final ServiceFixture services = new ServiceFixture();
    public final DirectBackground background = new DirectBackground();
    public final ErrorReporter errors = new ErrorReporter();
    public final UiSupport ui = new UiSupport(background, Runnable::run, services.bus, errors);
}
