package dev.omatheusmesmo.ahem.cli.command;

import java.util.List;
import java.util.Locale;

import org.aesh.command.completer.CompleterInvocation;
import org.aesh.command.completer.OptionCompleter;

abstract class ValuesCompleter implements OptionCompleter<CompleterInvocation> {

    private final List<String> values;

    protected ValuesCompleter(List<String> values) {
        this.values = values;
    }

    @Override
    public void complete(CompleterInvocation invocation) {
        String given = invocation.getGivenCompleteValue();
        String prefix = given == null ? "" : given.toLowerCase(Locale.ROOT);
        for (String value : values) {
            if (value.toLowerCase(Locale.ROOT).startsWith(prefix)) {
                invocation.addCompleterValue(value);
            }
        }
    }

    @Override
    public List<String> candidates() {
        return values;
    }
}
