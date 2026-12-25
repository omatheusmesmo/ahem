package dev.omatheusmesmo.ahem.application.content;

import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.transaction.Transactional;

import dev.omatheusmesmo.ahem.application.ConcurrentUpdateException;
import dev.omatheusmesmo.ahem.application.PreconditionFailedException;
import dev.omatheusmesmo.ahem.application.ResourceNotFoundException;
import dev.omatheusmesmo.ahem.application.limits.LimitsService;
import dev.omatheusmesmo.ahem.application.network.x.XCostEstimator;
import dev.omatheusmesmo.ahem.application.port.PostRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Cursor;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.Filter;
import dev.omatheusmesmo.ahem.application.port.PublicationRepository.SearchPage;
import dev.omatheusmesmo.ahem.application.port.PublicationStepRepository;
import dev.omatheusmesmo.ahem.application.port.SeriesRepository;
import dev.omatheusmesmo.ahem.application.publishing.ApprovalConfig;
import dev.omatheusmesmo.ahem.application.publishing.PublishingCapsConfig;
import dev.omatheusmesmo.ahem.application.security.LockdownService;
import dev.omatheusmesmo.ahem.domain.DomainException;
import dev.omatheusmesmo.ahem.domain.Network;
import dev.omatheusmesmo.ahem.domain.Post;
import dev.omatheusmesmo.ahem.domain.Publication;
import dev.omatheusmesmo.ahem.domain.PublicationFormat;
import dev.omatheusmesmo.ahem.domain.PublicationItem;
import dev.omatheusmesmo.ahem.domain.PublicationStatus;
import dev.omatheusmesmo.ahem.domain.PublicationStep;
import dev.omatheusmesmo.ahem.domain.Series;

@ApplicationScoped
public class PublicationService {

    private static final int BULK_APPROVE_LIMIT = 500;

    private final PublicationRepository publications;
    private final PublicationStepRepository steps;
    private final PostRepository posts;
    private final SeriesRepository seriesRepository;
    private final PublicationValidator validator;
    private final CalendarService calendar;
    private final Clock clock;
    private final XCostEstimator xCostEstimator;

    private final LockdownService lockdown;

    private final LimitsService limits;
    private final ApprovalConfig approval;
    private final PublishingCapsConfig publishing;

    PublicationService(PublicationRepository publications, PublicationStepRepository steps, PostRepository posts,
            SeriesRepository seriesRepository, PublicationValidator validator, CalendarService calendar, Clock clock,
            XCostEstimator xCostEstimator, LockdownService lockdown, LimitsService limits, ApprovalConfig approval,
            PublishingCapsConfig publishing) {
        this.limits = limits;
        this.approval = approval;
        this.publishing = publishing;
        this.publications = publications;
        this.steps = steps;
        this.posts = posts;
        this.seriesRepository = seriesRepository;
        this.validator = validator;
        this.calendar = calendar;
        this.clock = clock;
        this.xCostEstimator = xCostEstimator;
        this.lockdown = lockdown;
    }

    @Transactional
    public PublicationDetail create(UUID ownerId, UUID postId, UUID accountId, PublicationFormat format, Instant scheduledAt,
            boolean aiGenerated, List<PublicationItem> items) {
        return create(ownerId, postId, accountId, format, scheduledAt, aiGenerated, null, items);
    }

    @Transactional
    public PublicationDetail create(UUID ownerId, UUID postId, UUID accountId, PublicationFormat format, Instant scheduledAt,
            boolean aiGenerated, Boolean madeForKids, List<PublicationItem> items) {
        validator.requireMatchingAccount(ownerId, accountId, format);
        validator.requirePostIfPresent(ownerId, postId);
        validator.requireFutureSchedule(scheduledAt);
        validator.validateContent(ownerId, accountId, format, items);

        Instant now = clock.instant();
        Publication draft = Publication.draft(UUID.randomUUID(), ownerId, postId, accountId, format, aiGenerated, items, now);
        if (madeForKids != null) {
            draft = draft.withMadeForKids(madeForKids, now);
        }
        if (scheduledAt != null) {
            draft = draft.scheduledFor(scheduledAt, now);
        }
        draft = withXEstimatedCost(draft, items, now);
        Publication saved = publications.save(draft);
        return new PublicationDetail(saved, List.of());
    }

    public SearchPage search(UUID ownerId, Filter filter, Cursor cursor, int size) {
        return publications.search(ownerId, filter, cursor, size);
    }

    public PublicationDetail getDetail(UUID ownerId, UUID id) {
        return detail(ownerId, requirePublication(ownerId, id));
    }

    public List<PublicationDetail> details(UUID ownerId, List<Publication> found) {
        return found.stream().map(publication -> detail(ownerId, publication)).toList();
    }

    private PublicationDetail detail(UUID ownerId, Publication publication) {
        return new PublicationDetail(publication, steps.findByPublication(ownerId, publication.id()));
    }

    @Transactional
    public PublicationDetail update(UUID ownerId, UUID id, long expectedVersion, Instant scheduledAt, Boolean aiGenerated,
            List<PublicationItem> items) {
        return update(ownerId, id, expectedVersion, scheduledAt, aiGenerated, null, items);
    }

    @Transactional
    public PublicationDetail update(UUID ownerId, UUID id, long expectedVersion, Instant scheduledAt, Boolean aiGenerated,
            Boolean madeForKids, List<PublicationItem> items) {
        Publication current = requirePublication(ownerId, id);
        requireVersion(current, expectedVersion);
        if (current.status() != PublicationStatus.DRAFT && current.status() != PublicationStatus.SCHEDULED) {
            throw new DomainException("Publication can only be edited while DRAFT or SCHEDULED, it is "
                    + current.status());
        }
        Instant now = clock.instant();
        Publication updated = current;
        if (items != null) {
            validator.validateContent(ownerId, updated.accountId(), updated.format(), items);
            updated = updated.withItems(items, now);
        }
        if (scheduledAt != null) {
            validator.requireFutureSchedule(scheduledAt);
            updated = updated.scheduledFor(scheduledAt, now);
        }
        if (aiGenerated != null) {
            updated = updated.withAiGenerated(aiGenerated, now);
        }
        if (madeForKids != null) {
            updated = updated.withMadeForKids(madeForKids, now);
        }
        if (items != null) {
            updated = withXEstimatedCost(updated, items, now);
        } else {
            updated = withXEstimatedCost(updated, updated.items(), now);
        }
        updated = updated.customizedByOwner();
        try {
            Publication saved = saveWithinDailyLimit(current, updated);
            return new PublicationDetail(saved, steps.findByPublication(ownerId, id));
        } catch (ConcurrentUpdateException stale) {
            throw new PreconditionFailedException(stale.getMessage());
        }
    }

    @Transactional
    public PublicationDetail schedule(UUID ownerId, UUID id, Instant explicitInstant, LocalDateTime localDateTime,
            String zone) {
        Publication current = requirePublication(ownerId, id);
        Instant target = resolveScheduleInstant(current, explicitInstant, localDateTime, zone);
        validator.requireFutureSchedule(target);

        Instant now = clock.instant();
        Publication updated = current.scheduledFor(target, now);
        if (updated.status() == PublicationStatus.DRAFT) {
            updated = updated.transitionTo(PublicationStatus.SCHEDULED, now);
        }
        Publication saved = saveWithinDailyLimit(current, updated.customizedByOwner());
        return new PublicationDetail(saved, steps.findByPublication(ownerId, id));
    }

    /**
     * Schedules and approves in one transaction, so a refused approval leaves nothing scheduled. It follows the
     * same rules as {@link #schedule} and {@link #approve}. The caller checks the approver role.
     * <p>
     * An approved publication is moved the same way: the approval is taken back, then renewed at the new time. A
     * refusal leaves it approved at its old time. The guard of {@link #unapprove} does not apply, because the
     * publication is never committed without an approval.
     *
     * @param reviewedVersion the version the person was shown; without it nothing is approved
     */
    @Transactional
    public PublicationDetail scheduleAndApprove(UUID ownerId, UUID id, Instant explicitInstant,
            LocalDateTime localDateTime, String zone, boolean force, Long reviewedVersion) {
        Publication current = requirePublication(ownerId, id);
        requireReviewed(current, reviewedVersion);
        if (current.status() == PublicationStatus.APPROVED) {
            publications.save(current.transitionTo(PublicationStatus.SCHEDULED, clock.instant()));
        }
        schedule(ownerId, id, explicitInstant, localDateTime, zone);
        return approveCurrent(ownerId, id, force);
    }

    /**
     * Approves the publication only while it is still at the version the person was shown.
     */
    @Transactional
    public PublicationDetail approve(UUID ownerId, UUID id, boolean force, Long reviewedVersion) {
        requireReviewed(requirePublication(ownerId, id), reviewedVersion);
        return approveCurrent(ownerId, id, force);
    }

    private PublicationDetail approveCurrent(UUID ownerId, UUID id, boolean force) {
        Publication current = requirePublication(ownerId, id);
        calendar.assertApprovable(current, force);
        Instant now = clock.instant();
        Publication saved = saveWithinDailyLimit(current, current.transitionTo(PublicationStatus.APPROVED, now));
        return new PublicationDetail(saved, steps.findByPublication(ownerId, id));
    }

    @Transactional
    public PublicationDetail unapprove(UUID ownerId, UUID id) {
        Publication current = requirePublication(ownerId, id);
        Instant now = clock.instant();
        if (current.unapprovalWouldSend(approval.required(), publishing.gracePeriod(), now)) {
            throw new DomainException("This publication needs no approval, so unapproving it would not stop it. "
                    + "Cancel it instead.");
        }
        Publication saved = publications.save(current.transitionTo(PublicationStatus.SCHEDULED, now));
        return new PublicationDetail(saved, steps.findByPublication(ownerId, id));
    }

    @Transactional
    public PublicationDetail cancel(UUID ownerId, UUID id) {
        Publication current = requirePublication(ownerId, id);
        Instant now = clock.instant();
        Publication saved = publications.save(current.transitionTo(PublicationStatus.CANCELLED, now));
        return new PublicationDetail(saved, steps.findByPublication(ownerId, id));
    }

    @Transactional
    public PublicationDetail retry(UUID ownerId, UUID id) {
        lockdown.requirePublishingAllowed();
        Publication current = requirePublication(ownerId, id);
        Instant now = clock.instant();
        Publication saved = saveWithinDailyLimit(current, current.retry(now));
        steps.resetFailedSteps(ownerId, id, now);
        return new PublicationDetail(saved, steps.findByPublication(ownerId, id));
    }

    @Transactional
    public PublicationDetail publishNow(UUID ownerId, UUID id, Long reviewedVersion) {
        lockdown.requirePublishingAllowed();
        Publication current = requirePublication(ownerId, id);
        requireReviewed(current, reviewedVersion);
        Instant now = clock.instant();
        Publication saved = saveWithinDailyLimit(current, current.publishNow(now));
        return new PublicationDetail(saved, steps.findByPublication(ownerId, id));
    }

    @Transactional
    public BulkApproval bulkApprove(UUID ownerId, List<UUID> ids, String seriesSlug, Instant from, Instant to,
            boolean force, Map<UUID, Long> reviewedVersions) {
        boolean hasIds = ids != null && !ids.isEmpty();
        boolean hasSeries = seriesSlug != null && !seriesSlug.isBlank();
        if (hasIds == hasSeries) {
            throw new DomainException("Provide either ids or series for bulk approval");
        }
        Instant now = clock.instant();
        List<Publication> approved = new ArrayList<>();
        if (hasIds) {
            for (UUID id : ids) {
                Publication current = requirePublication(ownerId, id);
                requireReviewed(current, reviewedVersions.get(id));
                calendar.assertApprovable(current, force);
                approved.add(saveWithinDailyLimit(current, current.transitionTo(PublicationStatus.APPROVED, now)));
            }
            return BulkApproval.of(approved, publishing.gracePeriod());
        }
        seriesRepository.findBySlug(ownerId, seriesSlug)
                .orElseThrow(() -> new ResourceNotFoundException("There is no series " + seriesSlug));
        List<Publication> candidates = publications.findScheduledForBulkApprove(ownerId, seriesSlug, from, to,
                BULK_APPROVE_LIMIT);
        candidates.forEach(candidate -> requireReviewed(candidate, reviewedVersions.get(candidate.id())));
        calendar.assertSeriesBulkApprovable(ownerId, seriesSlug,
                candidates.stream().map(Publication::id).toList(),
                force);
        for (Publication candidate : candidates) {
            approved.add(saveWithinDailyLimit(candidate, candidate.transitionTo(PublicationStatus.APPROVED, now)));
        }
        return BulkApproval.of(approved, publishing.gracePeriod());
    }

    private Publication saveWithinDailyLimit(Publication previous, Publication next) {
        limits.requireRoomForPublication(previous, next);
        return publications.save(next);
    }

    private Publication requirePublication(UUID ownerId, UUID id) {
        return publications.findById(ownerId, id)
                .orElseThrow(() -> new ResourceNotFoundException("There is no publication " + id));
    }

    private static void requireReviewed(Publication publication, Long reviewedVersion) {
        if (reviewedVersion == null || !reviewedVersion.equals(publication.version())) {
            throw ConcurrentUpdateException.changedSinceReview(publication.id());
        }
    }

    private static void requireVersion(Publication publication, long expectedVersion) {
        if (publication.version() == null || publication.version() != expectedVersion) {
            throw new PreconditionFailedException("Publication " + publication.id() + " is at version "
                    + publication.version() + ", expected " + expectedVersion);
        }
    }

    private Instant resolveScheduleInstant(Publication publication, Instant explicitInstant,
            LocalDateTime localDateTime, String zone) {
        if (explicitInstant != null) {
            return explicitInstant;
        }
        if (localDateTime == null) {
            throw new DomainException("Provide either scheduledAt or localDateTime");
        }
        ZoneId resolvedZone = resolveZone(publication, zone);
        return localDateTime.atZone(resolvedZone).toInstant();
    }

    private ZoneId resolveZone(Publication publication, String rawZone) {
        if (rawZone != null && !rawZone.isBlank()) {
            try {
                return ZoneId.of(rawZone);
            } catch (DateTimeException invalid) {
                throw new DomainException("Invalid IANA time zone: " + rawZone);
            }
        }
        if (publication.postId() != null) {
            OptionalPostZone postZone = findSeriesZone(publication.ownerId(), publication.postId());
            if (postZone.zone() != null) {
                return postZone.zone();
            }
        }
        return ZoneOffset.UTC;
    }

    private OptionalPostZone findSeriesZone(UUID ownerId, UUID postId) {
        return posts.findById(ownerId, postId)
                .flatMap((Post post) -> seriesRepository.findById(ownerId, post.seriesId()))
                .map((Series s) -> new OptionalPostZone(s.timezone()))
                .orElse(new OptionalPostZone(null));
    }

    private record OptionalPostZone(ZoneId zone) {
    }

    private Publication withXEstimatedCost(Publication publication, List<PublicationItem> items, Instant now) {
        if (publication.network() != Network.X) {
            return publication;
        }
        return publication.withEstimatedCost(xCostEstimator.estimateThread(items), now);
    }

    /**
     * Whether the approval of this publication was an immediate one, which is what the due alert reports.
     */
    public boolean approvedImmediately(Publication publication) {
        return publication.approvedImmediately(publishing.gracePeriod());
    }

    /**
     * The result of a bulk approval. {@code due} lists the approved publications that were approved immediately.
     */
    public record BulkApproval(List<UUID> approved, List<UUID> due) {

        static BulkApproval of(List<Publication> publications, Duration gracePeriod) {
            return new BulkApproval(publications.stream().map(Publication::id).toList(),
                    publications.stream()
                            .filter(publication -> publication.approvedImmediately(gracePeriod))
                            .map(Publication::id)
                            .toList());
        }
    }

    public record PublicationDetail(Publication publication, List<PublicationStep> steps) {
    }
}
