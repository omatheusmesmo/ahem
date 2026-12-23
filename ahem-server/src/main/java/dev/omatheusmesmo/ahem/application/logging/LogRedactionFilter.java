package dev.omatheusmesmo.ahem.application.logging;

import java.util.logging.Filter;
import java.util.logging.LogRecord;

import org.jboss.logmanager.ExtLogRecord;

import io.quarkus.logging.LoggingFilter;

/**
 * Last check before a record reaches the console: masks credentials in the message and in the exception messages,
 * which can come from libraries and are not under our control. A record without any is passed on unchanged.
 */
@LoggingFilter(name = "ahem-redaction")
public final class LogRedactionFilter implements Filter {

    @Override
    public boolean isLoggable(LogRecord record) {
        if (record instanceof ExtLogRecord extended) {
            redactMessage(extended);
        }
        if (RedactedThrowable.isNeededFor(record.getThrown())) {
            record.setThrown(RedactedThrowable.copyOf(record.getThrown()));
        }
        return true;
    }

    private static void redactMessage(ExtLogRecord record) {
        String message = record.getFormattedMessage();
        if (message == null) {
            return;
        }
        String safe = LogText.redact(message);
        if (!safe.equals(message)) {
            record.setMessage(safe, ExtLogRecord.FormatStyle.NO_FORMAT);
            record.setParameters(null);
        }
    }
}
