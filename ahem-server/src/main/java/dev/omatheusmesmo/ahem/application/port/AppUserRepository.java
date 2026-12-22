package dev.omatheusmesmo.ahem.application.port;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import dev.omatheusmesmo.ahem.domain.AppUser;

public interface AppUserRepository {

    AppUser save(AppUser user);

    Optional<AppUser> findById(UUID id);

    Optional<AppUser> findByUsername(String username);

    List<AppUser> findAll();

    boolean isEmpty();

    /**
     * Ends every web session of every user, atomically in the database.
     */
    void incrementAllSessionVersions(Instant now);
}
