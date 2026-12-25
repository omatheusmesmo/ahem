package dev.omatheusmesmo.ahem.application.content;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.api.CalendarFindingResponse;
import dev.omatheusmesmo.ahem.application.CalendarViolationException;
import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PageRequest;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.limits.LimitsService.Reschedule;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Cursor;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Filter;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.SearchPage;
import dev.omatheusmesmo.ahem.application.publishing.PublishingCapsConfig;
import dev.omatheusmesmo.ahem.domain.CalendarFinding;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.FindingSeverity;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.Series;

/**
 * Moves a whole series by a number of days. Every limit and calendar rule is checked against the calendar as it
 * would be at the end, and either every publication moves or none does.
 */
@ApplicationScoped
public class SeriesShiftService {

    private static final Set<PublicationStatus> MOVABLE = Set.of(PublicationStatus.DRAFT, PublicationStatus.SCHEDULED,
            PublicationStatus.APPROVED);
    private static final Duration CAP_WINDOW = Duration.ofHours(24);

    private final SeriesService series;
    private final PublicationRepository publications;
    private final CalendarService calendar;
    private final LimitsService limits;
    private final PublishingCapsConfig caps;
    private final PublicationValidator validator;
    private final Clock clock;

    SeriesShiftService(SeriesService series, PublicationRepository publications, CalendarService calendar,
            LimitsService limits, PublishingCapsConfig caps, PublicationValidator validator, Clock clock) {
        this.series = series;
        this.publications = publications;
        this.calendar = calendar;
        this.limits = limits;
        this.caps = caps;
        this.validator = validator;
        this.clock = clock;
    }

    /**
     * The plan of the shift, applied when {@code confirmationHash} is given. The caller checks the approver role
     * before it asks to keep approvals.
     */
    @Transactional
    public Shift shift(UUID ownerId, String slug, LocalDate from, int byDays, boolean keepApproved, boolean apply,
            String confirmationHash) {
        Series found = series.getBySlug(ownerId, slug);
        Instant now = clock.instant();
        List<Reschedule> moves = new ArrayList<>();
        List<Publication> skipped = new ArrayList<>();
        for (Publication publication : scheduledFrom(ownerId, slug, found.instantAt(from.atStartOfDay()))) {
            if (MOVABLE.contains(publication.status())) {
                Instant target = found.shifted(publication.scheduledAt(), byDays);
                moves.add(new Reschedule(publication, moved(publication, target, keepApproved, now)));
            } else {
                skipped.add(publication);
            }
        }
        List<CalendarFinding> broken = calendar.findingsAfter(ownerId, found, moves.stream()
                .collect(Collectors.toMap(move -> move.next().id(), move -> move.next().scheduledAt())));
        List<CalendarFindingResponse> findings = new ArrayList<>(broken.stream().map(CalendarService::response).toList());
        findings.addAll(fullDays(ownerId, moves));
        findings.addAll(fullAccounts(ownerId, found, moves));
        String hash = hashOf(moves);
        if (apply) {
            write(found, confirmationHash, hash, moves, broken, findings);
        }
        return new Shift(found, moves, skipped, findings, hash, apply);
    }

    private void write(Series found, String confirmationHash, String hash, List<Reschedule> moves,
            List<CalendarFinding> broken, List<CalendarFindingResponse> findings) {
        if (confirmationHash == null || confirmationHash.isBlank()) {
            throw new DomainException("Applying a shift needs the confirmationHash of its preview");
        }
        if (!hash.equals(confirmationHash.strip())) {
            throw ConcurrentUpdateException.changedSincePreview(found.id());
        }
        String blocking = findings.stream()
                .filter(finding -> FindingSeverity.ERROR.name().equals(finding.severity()))
                .map(CalendarFindingResponse::message)
                .collect(Collectors.joining("; "));
        if (!blocking.isEmpty()) {
            throw new CalendarViolationException("Nothing was moved. " + blocking, broken);
        }
        moves.forEach(move -> validator.requireFutureSchedule(move.next().scheduledAt()));
        moves.forEach(move -> publications.save(move.next()));
    }

    private List<Publication> scheduledFrom(UUID ownerId, String slug, Instant start) {
        Filter filter = new Filter(null, null, null, slug, start, null);
        List<Publication> found = new ArrayList<>();
        Cursor cursor = null;
        do {
            SearchPage page = publications.search(ownerId, filter, cursor, PageRequest.MAX_SIZE);
            found.addAll(page.items());
            cursor = page.nextCursor();
        } while (cursor != null);
        found.sort(Comparator.comparing(Publication::scheduledAt).thenComparing(Publication::id));
        return found;
    }

    private static Publication moved(Publication current, Instant target, boolean keepApproved, Instant now) {
        boolean approved = current.status() == PublicationStatus.APPROVED;
        Publication open = approved ? current.transitionTo(PublicationStatus.SCHEDULED, now) : current;
        Publication next = open.scheduledFor(target, now);
        if (approved && keepApproved) {
            next = next.transitionTo(PublicationStatus.APPROVED, now);
        }
        return next.customizedByOwner();
    }

    private List<CalendarFindingResponse> fullDays(UUID ownerId, List<Reschedule> moves) {
        return limits.overfilledDays(ownerId, moves).stream()
                .map(day -> error("PUBLICATIONS_PER_DAY", day.date(), day.publicationIds(), day.message()))
                .toList();
    }

    /**
     * The publishing cap of an account counts the 24 hours before each publication, as the publishing engine does.
     */
    private List<CalendarFindingResponse> fullAccounts(UUID ownerId, Series found, List<Reschedule> moves) {
        if (moves.isEmpty()) {
            return List.of();
        }
        Map<UUID, Publication> after = moves.stream()
                .collect(Collectors.toMap(move -> move.next().id(), Reschedule::next));
        List<Instant> targets = after.values().stream().map(Publication::scheduledAt).sorted().toList();
        Set<UUID> accounts = after.values().stream().map(Publication::accountId)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        Map<UUID, Publication> all = new LinkedHashMap<>();
        publications.findByAccountsBetween(ownerId, accounts, targets.getFirst().minus(CAP_WINDOW),
                targets.getLast().plus(CAP_WINDOW)).forEach(publication -> all.put(publication.id(), publication));
        all.putAll(after);
        Map<UUID, List<Publication>> byAccount = all.values().stream()
                .filter(LimitsService::counts)
                .sorted(Comparator.comparing(Publication::scheduledAt))
                .collect(Collectors.groupingBy(Publication::accountId));
        Map<String, CalendarFindingResponse> findings = new LinkedHashMap<>();
        byAccount.forEach((account, ordered) -> {
            int first = 0;
            for (int last = 0; last < ordered.size(); last++) {
                Publication latest = ordered.get(last);
                Instant start = latest.scheduledAt().minus(CAP_WINDOW);
                while (!ordered.get(first).scheduledAt().isAfter(start)) {
                    first++;
                }
                List<UUID> ids = ordered.subList(first, last + 1).stream().map(Publication::id).toList();
                int cap = caps.capFor(latest.network());
                if (ids.size() > cap && ids.stream().anyMatch(after::containsKey)) {
                    LocalDate date = LocalDate.ofInstant(latest.scheduledAt(), found.timezone());
                    findings.putIfAbsent(account + " " + date, error("ACCOUNT_DAILY_CAP", date, ids,
                            "Daily publishing cap (" + cap + ") of a " + latest.network()
                                    + " account would be passed on " + date));
                }
            }
        });
        return List.copyOf(findings.values());
    }

    private static CalendarFindingResponse error(String rule, LocalDate date, List<UUID> ids, String message) {
        return new CalendarFindingResponse(rule, FindingSeverity.ERROR.name(), date, ids, message);
    }

    private static String hashOf(List<Reschedule> moves) {
        String plan = moves.stream()
                .map(move -> move.previous().id() + " " + move.previous().version() + " " + move.next().scheduledAt()
                        + " " + move.next().status())
                .collect(Collectors.joining("\n"));
        try {
            return HexFormat.of()
                    .formatHex(MessageDigest.getInstance("SHA-256").digest(plan.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("SHA-256 is required", failure);
        }
    }

    /**
     * What a shift does, or did when {@code applied}. Each move holds the publication before and after.
     */
    public record Shift(Series series, List<Reschedule> moves, List<Publication> skipped,
            List<CalendarFindingResponse> findings, String confirmationHash, boolean applied) {
    }
}
