package dev.omatheusmesmo.ahem.cli;

import jakarta.enterprise.context.ApplicationScoped;

import io.quarkus.arc.Unremovable;
import io.quarkus.test.Mock;

/** Keeps the tests away from the browser of whoever runs them. Says on standard error what would have opened. */
@Mock
@Unremovable
@ApplicationScoped
class RecordingBrowserLauncher extends BrowserLauncher {

    static final String PREFIX = "Test browser opened: ";

    @Override
    public boolean open(String url) {
        System.err.println(PREFIX + url);
        return true;
    }
}
