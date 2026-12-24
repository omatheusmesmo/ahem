package dev.omatheusmesmo.ahem.application.notify;

import java.util.regex.Pattern;

import io.hyperfoil.tools.jjq.mapper.JqMapped;
import io.hyperfoil.tools.jjq.mapper.JqName;
import io.quarkus.runtime.annotations.RegisterForReflection;

/**
 * One field of a chat card, in the Slack attachment format.
 */
@JqMapped
@RegisterForReflection
public record ChatField(String title, String value, @JqName("short") boolean compact) {

    private static final int MAX_LINK_LENGTH = 300;
    private static final Pattern PLAIN_LINK = Pattern.compile("https://[A-Za-z0-9._~:/?#@!$&'()*+,;=%-]+");

    /**
     * A value that Ahem did not write, shown as a code span.
     *
     * @return the field, or {@code null} when the value is blank
     */
    public static ChatField untrusted(String title, String value) {
        String code = ChatText.code(value);
        return code == null ? null : new ChatField(title, code, true);
    }

    /**
     * The address of a published post, which a chat service turns into a link. Anything but a plain {@code https}
     * address is left out, so that a network cannot slip chat markup in.
     *
     * @return the field, or {@code null} when there is no usable address
     */
    public static ChatField link(String title, String address) {
        return address != null && address.length() <= MAX_LINK_LENGTH && PLAIN_LINK.matcher(address).matches()
                ? new ChatField(title, address, false)
                : null;
    }

    /** A value that Ahem wrote itself. */
    public static ChatField trusted(String title, String value) {
        return new ChatField(title, value, true);
    }
}
