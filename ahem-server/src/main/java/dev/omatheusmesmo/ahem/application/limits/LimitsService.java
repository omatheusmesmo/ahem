package dev.omatheusmesmo.ahem.application.limits;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;
import jakarta.transaction.Transactional.TxType;

import dev.omatheusmesmo.ahem.application.audit.AuditService;
import dev.omatheusmesmo.ahem.application.port.UserLimitRepository;
import dev.omatheusmesmo.ahem.application.tenancy.OwnerScope;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;

/**
 * Per user limits. They only ever refuse new work: nothing that is stored, connected or scheduled is removed when a
 * limit is lowered. Days are UTC days.
 */
@ApplicationScoped
public class LimitsService {

    private static final UUID NO_PUBLICATION = new UUID(0L, 0L);

    private final OwnerScope ownerScope;

    private final UserLimitRepository repository;
    private final LimitsConfig config;
    private final AuditService audit;
    private final Clock clock;

    public LimitsService(UserLimitRepository repository, LimitsConfig config, AuditService audit, Clock clock,
            OwnerScope ownerScope) {
        this.ownerScope = ownerScope;
        this.repository = repository;
        this.config = config;
        this.audit = audit;
        this.clock = clock;
        requireWithin("media-bytes", config.mediaBytes().asLongValue(), config.maxMediaBytes().asLongValue());
        requireWithin("accounts", config.accounts(), config.maxAccounts());
        requireWithin("publications-per-day", config.publicationsPerDay(), config.maxPublicationsPerDay());
    }

    public Limits limitsOf(UUID ownerId) {
        LimitOverrides set = repository.find(ownerId).orElse(LimitOverrides.NONE);
        return new Limits(
                Math.min(set.mediaBytes() == null ? config.mediaBytes().asLongValue() : set.mediaBytes(),
                        config.maxMediaBytes().asLongValue()),
                Math.min(set.accounts() == null ? config.accounts() : set.accounts(), config.maxAccounts()),
                Math.min(set.publicationsPerDay() == null ? config.publicationsPerDay() : set.publicationsPerDay(),
                        config.maxPublicationsPerDay()));
    }

    /** What the administrator set for this user, before defaults and maxima apply. */
    public LimitOverrides overridesOf(UUID ownerId) {
        return repository.find(ownerId).orElse(LimitOverrides.NONE);
    }

    @Transactional
    public Usage usageOf(UUID ownerId) {
        Instant today = startOfDay(clock.instant());
        return ownerScope.actingAs(ownerId,
                () -> new Usage(repository.mediaBytes(ownerId), repository.connectedAccounts(ownerId),
                        repository.publicationsBetween(ownerId, today, today.plusSeconds(86_400), NO_PUBLICATION)));
    }

    @Transactional
    public Limits change(UUID ownerId, LimitOverrides overrides, String actor, String actorType,
            String clientAddress) {
        requireAllowed("mediaBytes", overrides.mediaBytes(), config.maxMediaBytes().asLongValue());
        requireAllowed("accounts", overrides.accounts(), config.maxAccounts());
        requireAllowed("publicationsPerDay", overrides.publicationsPerDay(), config.maxPublicationsPerDay());
        repository.save(ownerId, overrides, clock.instant());
        audit.recordInCurrentTransaction(actor, actorType, "USER_LIMITS_CHANGED",
                ownerId + " (media bytes: " + overrides.mediaBytes() + ", accounts: " + overrides.accounts()
                        + ", publications per day: " + overrides.publicationsPerDay() + ")",
                "SUCCESS", clientAddress);
        return limitsOf(ownerId);
    }

    @Transactional(TxType.MANDATORY)
    public void requireRoomForMedia(UUID ownerId, long addedBytes) {
        lock(ownerId);
        long limit = limitsOf(ownerId).mediaBytes();
        long used = repository.mediaBytes(ownerId);
        if (addedBytes > limit - used) {
            throw new LimitExceededException(LimitExceededException.CONTENT_TOO_LARGE,
                    "This file has " + addedBytes + " bytes and your media already uses " + used + " of " + limit
                            + " bytes. Delete media you do not need, or ask the administrator for a higher limit.");
        }
    }

    @Transactional(TxType.MANDATORY)
    public void requireRoomForAccount(UUID ownerId) {
        lock(ownerId);
        requireFreeAccountSlot(ownerId);
    }

    /** The same check without the lock, to refuse before the user is sent to the network. */
    @Transactional
    public void requireFreeAccountSlot(UUID ownerId) {
        int limit = limitsOf(ownerId).accounts();
        if (repository.connectedAccounts(ownerId) >= limit) {
            throw new LimitExceededException(LimitExceededException.CONFLICT,
                    "You may connect " + limit + " accounts and all of them are in use. Disconnect one, or ask the"
                            + " administrator for a higher limit.");
        }
    }

    /**
     * Refuses a change that would put one more publication on a day that is full. One that already counts for that
     * day keeps its place.
     *
     * @param previous the stored publication, or null for a new one
     */
    @Transactional(TxType.MANDATORY)
    public void requireRoomForPublication(Publication previous, Publication next) {
        if (!counts(next)) {
            return;
        }
        Instant day = startOfDay(next.scheduledAt());
        if (previous != null && counts(previous) && startOfDay(previous.scheduledAt()).equals(day)) {
            return;
        }
        lock(next.ownerId());
        int limit = limitsOf(next.ownerId()).publicationsPerDay();
        if (repository.publicationsBetween(next.ownerId(), day, day.plusSeconds(86_400), next.id()) >= limit) {
            throw new LimitExceededException(LimitExceededException.CONFLICT, fullDayMessage(limit, day));
        }
    }

    /**
     * The days that a set of moves made together would overfill. Only the final state counts, and a day is refused
     * only when the moves add to it.
     */
    @Transactional(TxType.MANDATORY)
    public List<FullDay> overfilledDays(UUID ownerId, List<Reschedule> moves) {
        lock(ownerId);
        int limit = limitsOf(ownerId).publicationsPerDay();
        Map<Instant, Long> leaving = moves.stream()
                .map(Reschedule::previous)
                .filter(LimitsService::counts)
                .collect(Collectors.groupingBy(previous -> startOfDay(previous.scheduledAt()), Collectors.counting()));
        Map<Instant, List<UUID>> arriving = moves.stream()
                .map(Reschedule::next)
                .filter(LimitsService::counts)
                .collect(Collectors.groupingBy(next -> startOfDay(next.scheduledAt()), TreeMap::new,
                        Collectors.mapping(Publication::id, Collectors.toList())));
        List<FullDay> full = new ArrayList<>();
        arriving.forEach((day, ids) -> {
            long left = leaving.getOrDefault(day, 0L);
            if (ids.size() > left && repository.publicationsBetween(ownerId, day, day.plusSeconds(86_400),
                    NO_PUBLICATION) - left + ids.size() > limit) {
                full.add(new FullDay(LocalDate.ofInstant(day, ZoneOffset.UTC), ids, fullDayMessage(limit, day)));
            }
        });
        return full;
    }

    private static String fullDayMessage(int limit, Instant day) {
        return "You may schedule " + limit + " publications a day and " + LocalDate.ofInstant(day, ZoneOffset.UTC)
                + " (UTC) is full. Pick another day, cancel one, or ask the administrator for a higher limit.";
    }

    private void lock(UUID ownerId) {
        if (!repository.lockOwner(ownerId)) {
            throw new DomainException("This user is being deleted");
        }
    }

    /** Whether the publication takes a place in the day it is scheduled on. */
    public static boolean counts(Publication publication) {
        PublicationStatus status = publication.status();
        return publication.scheduledAt() != null
                && (status == PublicationStatus.SCHEDULED || status == PublicationStatus.APPROVED
                        || status == PublicationStatus.PUBLISHING || status == PublicationStatus.PUBLISHED);
    }

    /** One publication before and after it moves. */
    public record Reschedule(Publication previous, Publication next) {
    }

    public record FullDay(LocalDate date, List<UUID> publicationIds, String message) {
    }

    private static Instant startOfDay(Instant instant) {
        return LocalDate.ofInstant(instant, ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    private static void requireWithin(String key, long value, long max) {
        if (value < 0 || value > max) {
            throw new IllegalStateException("ahem.limits." + key + " must be between 0 and ahem.limits.max-" + key
                    + " (" + max + ")");
        }
    }

    private static void requireAllowed(String name, Number value, long max) {
        if (value != null && (value.longValue() < 0 || value.longValue() > max)) {
            throw new DomainException(name + " must be between 0 and " + max + " on this instance");
        }
    }
}
