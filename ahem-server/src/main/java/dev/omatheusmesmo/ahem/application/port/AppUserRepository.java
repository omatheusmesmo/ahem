package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.domain.AppUser;

public interface AppUserRepository {

    AppUser save(AppUser user);

    Optional<AppUser> findById(UUID id);

    /**
     * Counts one failed sign-in or step-up, atomically and in its own transaction, so that parallel failures each
     * count and the count stays when the caller rolls back. An expired lock starts a new window. The user is locked
     * until {@code lockedUntil} when the new count reaches {@code maxAttempts}. A caller that already wrote the row
     * of this user in its own transaction would wait for itself.
     *
     * @return the number of failures in the current window, this one included
     */
    int countFailedAttempt(UUID id, Instant now, int maxAttempts, Instant lockedUntil);

    /** The user, locked for writing until the transaction ends. */
    Optional<AppUser> lockForUpdate(UUID id);

    /**
     * The user, locked against being disabled until the transaction ends. Whoever issues a credential reads the
     * user this way, so that {@link #lockForUpdate} waits for it and then revokes what was issued.
     */
    Optional<AppUser> lockShared(UUID id);

    Optional<AppUser> findByUsername(String username);

    /** Whether any user already holds this name, compared without regard to case. */
    boolean isUsernameTaken(String username);

    /** The user with this e-mail address, compared without regard to case. */
    Optional<AppUser> findByEmail(String email);

    /** The oldest {@code INSTANCE_ADMIN}, which owns everything created before users existed. */
    Optional<AppUser> findBootstrapAdmin();

    List<AppUser> findPage(PageRequest page);

    /**
     * Every active {@code INSTANCE_ADMIN}, locked until the transaction ends, so that two concurrent requests
     * cannot each disable the last one.
     */
    List<AppUser> lockActiveInstanceAdmins();

    List<AppUser> findAll();

    boolean isEmpty();

    /** Whether the user turned passkey only on, so that no TOTP code of theirs is accepted. */
    boolean isPasskeyOnly(UUID id);

    /**
     * Turns passkey only on or off. {@link #save} never writes it, so a save of a user read earlier cannot turn it
     * off. Only the user themselves asks for this.
     */
    void setPasskeyOnly(UUID id, boolean passkeyOnly);

    /**
     * Ends every web session of every user, atomically in the database.
     */
    void incrementAllSessionVersions(Instant now);
}
