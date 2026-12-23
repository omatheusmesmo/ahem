package dev.omatheusmesmo.ahem.domain;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * A registered passkey as Ahem keeps it.
 *
 * @param id names the passkey in Ahem, unlike the credential id of the authenticator
 * @param label the name its owner gave it
 * @param relyingPartyId the host name it was registered on: it works on no other
 * @param transports as the browser reported them, possibly none
 * @param lastUsedAt the last accepted assertion, null before the first one
 */
public record Passkey(
        UUID id,
        PasskeyCredential credential,
        String label,
        String relyingPartyId,
        Set<PasskeyTransport> transports,
        Instant createdAt,
        Instant lastUsedAt) {

    public static final int MAX_LABEL_LENGTH = 64;

    public Passkey {
        label = checkedLabel(label);
        transports = Set.copyOf(transports);
    }

    /** The label without surrounding white space. */
    public static String checkedLabel(String label) {
        String name = label == null ? "" : label.strip();
        if (name.isEmpty() || name.length() > MAX_LABEL_LENGTH || name.chars().anyMatch(Character::isISOControl)) {
            throw new DomainException("A passkey needs a name of 1 to " + MAX_LABEL_LENGTH
                    + " characters without control characters");
        }
        return name;
    }
}
