package dev.omatheusmesmo.ahem.application.notify;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * One field of a chat card, in the Slack attachment format.
 */
@JqMapped
@RegisterForReflection
public record ChatField(String title, String value, @JqName("short") boolean compact) {

    /**
     * A value that Ahem did not write, shown as a code span.
     *
     * @return the field, or {@code null} when the value is blank
     */
    public static ChatField untrusted(String title, String value) {
        String code = ChatText.code(value);
        return code == null ? null : new ChatField(title, code, true);
    }

    /** A value that Ahem wrote itself. */
    public static ChatField trusted(String title, String value) {
        return new ChatField(title, value, true);
    }
}
