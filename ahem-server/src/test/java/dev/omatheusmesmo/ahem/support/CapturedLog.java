package dev.omatheusmesmo.ahem.support;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import org.jboss.logmanager.ExtLogRecord;

/**
 * Every log line of the application while it is open, with its context fields.
 */
public final class CapturedLog extends Handler {

    private static final Logger ROOT = Logger.getLogger("");

    private final List<Line> lines = new CopyOnWriteArrayList<>();

    private CapturedLog() {
    }

    public static CapturedLog open() {
        CapturedLog log = new CapturedLog();
        ROOT.addHandler(log);
        return log;
    }

    public List<Line> events(String event) {
        return lines.stream().filter(line -> event.equals(line.fields().get("event"))).toList();
    }

    public List<Line> events(String event, String field, Object value) {
        return events(event).stream().filter(line -> value.toString().equals(line.fields().get(field))).toList();
    }

    public String text() {
        return String.join("\n", lines.stream().map(Line::toString).toList());
    }

    @Override
    public void publish(LogRecord record) {
        if (record instanceof ExtLogRecord extended) {
            StringWriter thrown = new StringWriter();
            if (record.getThrown() != null) {
                record.getThrown().printStackTrace(new PrintWriter(thrown));
            }
            lines.add(new Line(record.getLevel().getName(), extended.getFormattedMessage(), extended.getMdcCopy(),
                    thrown.toString()));
        }
    }

    @Override
    public void flush() {
    }

    @Override
    public void close() {
        ROOT.removeHandler(this);
    }

    public record Line(String level, String message, Map<String, String> fields, String thrown) {

        public String get(String field) {
            return fields.get(field);
        }
    }
}
